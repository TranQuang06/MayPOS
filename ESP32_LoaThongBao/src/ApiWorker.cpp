#include "ApiWorker.h"
#include "NetworkResources.h"
#include <Arduino.h>
#include <ArduinoJson.h>
#include <WiFi.h>
#include <esp_http_client.h>
#include <algorithm>
#include <time.h>

extern "C" esp_err_t esp_crt_bundle_attach(void* conf);

namespace receipt {
SemaphoreHandle_t networkTls=nullptr;
char networkScratch[NetworkScratchSize];
static String encode(const char* value) {
    static const char hex[] = "0123456789ABCDEF";
    String out; out.reserve(strlen(value)*3);
    for (const unsigned char* p = reinterpret_cast<const unsigned char*>(value); *p; ++p) {
        if (isalnum(*p) || *p == '-' || *p == '_' || *p == '.' || *p == '~') out += char(*p);
        else { out += '%'; out += hex[*p >> 4]; out += hex[*p & 15]; }
    }
    return out;
}
static uint32_t retryDelay(const String& header) {
    // Retry-After accepts delta seconds or an RFC 7231 HTTP date.
    bool digits = header.length() > 0;
    for (unsigned i=0;i<header.length();++i) digits &= isdigit(header[i]);
    if (digits) {
        unsigned long seconds = strtoul(header.c_str(),nullptr,10);
        return uint32_t(std::min<unsigned long>(seconds,86400UL))*1000UL;
    }
    struct tm date{};
    if (strptime(header.c_str(),"%a, %d %b %Y %H:%M:%S GMT",&date)) {
        const int64_t seconds = civilDays(date.tm_year+1900,date.tm_mon+1,date.tm_mday)*86400 +
            date.tm_hour*3600 + date.tm_min*60 + date.tm_sec - time(nullptr);
        if (seconds > 0) return uint32_t(std::min<int64_t>(seconds,86400))*1000UL;
    }
    return 60000;
}

struct ApiResponse {
    // Raw bodies can include unprojected metadata. Fixed ceiling fails closed.
    char (&body)[NetworkScratchSize]=networkScratch;
    size_t length=0;
    bool overflow=false;
    char retryAfter[96]{};
};
static esp_err_t receiveApi(esp_http_client_event_t* event) {
    ApiResponse& response=*static_cast<ApiResponse*>(event->user_data);
    if (event->event_id==HTTP_EVENT_ON_HEADER && !strcasecmp(event->header_key,"Retry-After")) {
        if (!copy(response.retryAfter,event->header_value)) response.retryAfter[0]=0;
    }
    if (event->event_id==HTTP_EVENT_ON_DATA) {
        if (event->data_len<0 || size_t(event->data_len)>sizeof(response.body)-1-response.length) {
            response.overflow=true;
            return ESP_FAIL;
        }
        memcpy(response.body+response.length,event->data,size_t(event->data_len));
        response.length+=size_t(event->data_len);
    }
    return ESP_OK;
}
bool ApiWorker::begin() {
    networkTls=xSemaphoreCreateMutex();
    requests_ = xQueueCreate(1,sizeof(ApiRequest));
    results_ = xQueueCreate(1,sizeof(ApiBatch*));
    return networkTls && requests_ && results_ && xTaskCreatePinnedToCore(run,"sepay",10240,this,1,nullptr,0) == pdPASS;
}
bool ApiWorker::submit(const ApiRequest& request) { return requests_ && xQueueSend(requests_,&request,0) == pdTRUE; }
ApiBatch* ApiWorker::take() { ApiBatch* p = nullptr; if (results_) xQueueReceive(results_,&p,0); return p; }
void ApiWorker::run(void* value) {
    ApiWorker& self = *static_cast<ApiWorker*>(value);
    ApiRequest request;
    for (;;) {
        if (xQueueReceive(self.requests_,&request,portMAX_DELAY) != pdTRUE) continue;
        ApiBatch& b = self.batch_;
        b.ok = b.fatal = b.overflow = false; b.error = ""; b.count = 0; b.retryAfterMs = 0;
        b.kind = request.kind; b.generation = request.generation; b.cursor[0] = 0;
        if (WiFi.status() != WL_CONNECTED) b.error = "WIFI_UNAVAILABLE";
        else if (time(nullptr) < 1704067200) b.error = "CLOCK_UNTRUSTED";
        else {
            if (self.scan(request)) {
                std::sort(b.items,b.items+b.count,earlier);
                b.ok = true;
            }
        }
        memset(request.token,0,sizeof(request.token));
        ApiBatch* result = &b;
        xQueueSend(self.results_,&result,portMAX_DELAY);
        // Main cannot submit another request until it has consumed this result.
    }
}
static bool readId(JsonVariantConst value, char (&out)[IdSize]) {
    if (value.is<const char*>()) return copyDecimalId(out,value.as<const char*>());
    if (!value.is<uint64_t>() || !value.as<uint64_t>()) return false;
    snprintf(out,sizeof(out),"%llu",static_cast<unsigned long long>(value.as<uint64_t>()));
    return true;
}
static bool readMoney(JsonVariantConst value, int64_t& amount) {
    if (value.is<const char*>()) return parseWholeVnd(value.as<const char*>(),amount);
    // Never accept a floating JSON token after a lossy conversion.
    if (!value.is<int64_t>()) return false;
    amount=value.as<int64_t>();
    return amount>=0 && amount<=MaxMoney;
}
bool ApiWorker::scan(const ApiRequest& r) {
    ApiBatch& b = batch_;
    const bool baseline=r.kind==FetchKind::Baseline;
    if (!validAccountNumber(r.account)) { b.fatal=true; b.error="INVALID_ACCOUNT_NUMBER"; return false; }
    if (!baseline && !validDecimalId(r.cursor)) { b.error="API_BASELINE_REQUIRED"; return false; }
    TlsLease lease;
    if (!lease) { b.error="NETWORK_RESOURCE_UNAVAILABLE"; return false; }
    // Reused off-stack buffers; TLS and finite-MP3 decoding remain serialized.
    static ApiResponse response;
    // Zero-copy rows need <8 KB. Allocate the reusable arena once on heap:
    // the larger static arena overflowed the ESP32 linker's DRAM region.
    static DynamicJsonDocument json(8192);
    static StaticJsonDocument<512> filter;
    filter.clear();
    filter["status"]=true;
    filter["error"]=true;
    JsonObject row=filter["transactions"][0].to<JsonObject>();
    for (const char* field : {"id","account_number","transaction_date","amount_in","amount_out"}) row[field]=true;
    response.length=0; response.overflow=false; response.retryAfter[0]=0;
    String url="https://my.sepay.vn/userapi/transactions/list?account_number=";
    url+=encode(r.account);
    url+="&limit="; url+=baseline ? 1 : BatchLimit;
    // V1 list has no page. Numeric since_id is inclusive, not a pagination cursor.
    // Session callers retain their opening ID, so every scan reads the full ID window.
    // Bank timestamps can be coarse/late: do not hide new IDs with date_min/max.
    if (!baseline) { url+="&since_id="; url+=encode(r.cursor); copy(b.cursor,r.cursor); }
    esp_http_client_config_t config{};
    config.url=url.c_str();
    config.timeout_ms=10000;
    config.crt_bundle_attach=esp_crt_bundle_attach;
    config.disable_auto_redirect=true;
    config.event_handler=receiveApi;
    config.user_data=&response;
    esp_http_client_handle_t client=esp_http_client_init(&config);
    if (!client) { b.error="API_MEMORY_UNAVAILABLE"; return false; }
    const String authorization=String("Bearer ")+r.token;
    esp_http_client_set_header(client,"Authorization",authorization.c_str());
    esp_http_client_set_header(client,"Accept-Encoding","identity");
    const esp_err_t transport=esp_http_client_perform(client);
    const int code=esp_http_client_get_status_code(client);
    const bool complete=esp_http_client_is_complete_data_received(client);
    esp_http_client_cleanup(client);
    if (response.overflow) { b.overflow=true; b.error="API_RESPONSE_TOO_LARGE"; return false; }
    if (transport!=ESP_OK) {
        b.error=transport==ESP_ERR_TIMEOUT ? "API_TIMEOUT" : "API_TLS_OR_TRANSPORT_FAILED";
        return false;
    }
    if (code!=200) {
        b.fatal=code==401 || code==403;
        switch (code) {
        case 401: b.error="API_HTTP_401"; break;
        case 403: b.error="API_HTTP_403"; break;
        case 404: b.error="API_HTTP_404"; break;
        case 429: b.error="API_RATE_LIMIT"; b.retryAfterMs=retryDelay(response.retryAfter); break;
        case 500: b.error="API_HTTP_500"; break;
        case 502: b.error="API_HTTP_502"; break;
        case 503: b.error="API_HTTP_503"; break;
        default: b.error="API_HTTP_FAILED"; break;
        }
        return false;
    }
    if (!complete) { b.error="API_INCOMPLETE_RESPONSE"; return false; }
    response.body[response.length]=0;
    // IDF has already removed chunk framing. Mutable input enables zero-copy strings.
    const DeserializationError error=deserializeJson(json,response.body,response.length,DeserializationOption::Filter(filter));
    if (error) {
        b.error=error==DeserializationError::NoMemory ? "API_JSON_MEMORY_UNAVAILABLE" :
            error==DeserializationError::IncompleteInput ? "API_JSON_INCOMPLETE" : "API_JSON_INVALID";
        return false;
    }
    if (!json["status"].is<int>() || json["status"].as<int>()!=200 ||
        !json["error"].isNull() || !json["transactions"].is<JsonArray>()) {
        b.error="API_INVALID_RESPONSE"; return false;
    }
    JsonArray items=json["transactions"];
    if (baseline && items.size()>1) { b.error="API_INVALID_RESPONSE"; return false; }
    if (!baseline && saturatedWindow(items.size())) {
        b.overflow=true; b.error="API_WINDOW_OVERFLOW"; return false;
    }
    if (baseline && items.size()==0) { b.error="API_ACCOUNT_UNVERIFIED"; return false; }
    for (JsonVariant value : items) {
        if (!value.is<JsonObject>()) { b.error="API_INVALID_TRANSACTION"; return false; }
        JsonObject item=value.as<JsonObject>();
        Transaction t;
        int64_t outgoing=0;
        const char* account=item["account_number"].as<const char*>();
        if (!readId(item["id"],t.id) || !validAccountNumber(account) ||
            !copy(t.account,account) || strcmp(t.account,r.account) ||
            !parseVietnamDate(item["transaction_date"].as<const char*>(),t.epoch,t.date) ||
            !readMoney(item["amount_in"],t.amount) || !readMoney(item["amount_out"],outgoing) ||
            (t.amount>0 && outgoing>0) ||
            (!baseline && compareDecimalIds(t.id,r.cursor)<0)) {
            b.error="API_INVALID_TRANSACTION"; return false;
        }
        if (!b.cursor[0] || compareDecimalIds(t.id,b.cursor)>0) copy(b.cursor,t.id);
        // The newest-row baseline verifies the account and excludes ALL older IDs.
        // Outgoing/equal-cutoff rows consume API capacity but never create receipts.
        if (baseline || t.amount==0 || compareDecimalIds(t.id,r.cursor)<=0) continue;
        bool duplicate=false;
        for (size_t i=0;i<b.count;++i) if (!strcmp(b.items[i].id,t.id)) {
            if (b.items[i].amount!=t.amount || b.items[i].epoch!=t.epoch ||
                strcmp(b.items[i].account,t.account)) { b.error="API_TRANSACTION_CHANGED"; return false; }
            duplicate=true; break;
        }
        if (!duplicate) b.items[b.count++]=t;
    }
    return true;
}
} // namespace receipt
