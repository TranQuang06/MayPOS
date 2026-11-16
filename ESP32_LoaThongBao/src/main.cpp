#include <Arduino.h>
#include <ArduinoJson.h>
#include <Preferences.h>
#include <WiFi.h>
#include <esp_sntp.h>
#include <mbedtls/sha256.h>
#include <time.h>
#include <algorithm>
#include <esp_system.h>
#include <esp_log.h>
#include "ApiWorker.h"
#include "AudioWorker.h"
#include "PaymentCore.h"

#include "DeviceIdentity.h"
using namespace receipt;
namespace {
PaymentCore payment;
ApiWorker api;
AudioWorker audio;
Preferences config;
LineFramer framer;
// Zero-copy strings point into LineFramer until this command is fully handled.
StaticJsonDocument<2048> incoming;
String ssid, password, token, bank;
char bootId[37]{}, ownerBoot[37]{}, cursor[IdSize]{};
const char* fault = "";
bool desynced = false, apiReady = false, baselineReady = false, inFlight = false, apiFatal = false, storageReady = false, workerReady = false;
bool statusDirty = false;
uint32_t generation = 1, nextPoll = 0, backoff = 6000, lastWiFiAttempt = 0;
int64_t readyAt = 0, closeAt = 0;
std::atomic<bool> clockSynced{false}, uartReceiveFault{false};
int64_t lastWall = 0;
uint32_t lastWallMillis = 0;

struct Command {
    bool used = false, pending = false, pinsOpen = false;
    char id[37]{}, peer[37]{};
    uint8_t hash[32]{};
    char response[512]{};
    char session[IdSize]{};
    uint32_t age = 0;
};
Command commands[12];
uint32_t commandAge = 0;
struct RetiredSession { char session[IdSize]{}; char message[37]{}; char transaction[IdSize]{}; };
RetiredSession retiredSessions[16];
unsigned retiredNext = 0;
void retire(const char* sid, const char* message = "", const char* transaction = "") {
    if (sid[0]) {
        RetiredSession& previous=retiredSessions[retiredNext]; previous=RetiredSession{};
        copy(previous.session,sid); copy(previous.message,message); copy(previous.transaction,transaction);
        retiredNext=(retiredNext+1)%16;
    }
}
bool retired(const char* sid) {
    for (const auto& previous : retiredSessions) if (!strcmp(previous.session,sid)) return true;
    return false;
}
Command* opening = nullptr;
Command* closing = nullptr;
Command* syncing = nullptr;

// UART TX is non-blocking: do not let host flow/stalls block polling results.
constexpr unsigned TxLimit=4, TxEventLimit=TxLimit-2;
struct Frame { char bytes[640]; size_t length = 0, position = 0; };
Frame outgoing[TxLimit];
unsigned txRead = 0, txWrite = 0, txCount = 0;
// Optional discovery has its own bounded slot: it cannot consume payment slots.
char identityReply[128]{}, deviceId[13]{};
size_t identityLength=0, identityPosition=0, receivedLineLength=0;
struct Seen { char id[IdSize]{}; };
constexpr size_t SeenLimit=64;
Seen seen[SeenLimit];
size_t seenCount = 0;

void uuid(char (&out)[37]) {
    uint8_t bytes[16]; esp_fill_random(bytes,sizeof(bytes));
    bytes[6] = (bytes[6]&15)|0x40; bytes[8] = (bytes[8]&63)|0x80;
    snprintf(out,sizeof(out),"%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x",
        bytes[0],bytes[1],bytes[2],bytes[3],bytes[4],bytes[5],bytes[6],bytes[7],bytes[8],bytes[9],bytes[10],bytes[11],bytes[12],bytes[13],bytes[14],bytes[15]);
}
bool validUuid(const char* value) {
    if (!value || strlen(value) != 36) return false;
    for (size_t i=0;i<36;++i) {
        if (i==8 || i==13 || i==18 || i==23) { if (value[i]!='-') return false; }
        else if (!isxdigit(static_cast<unsigned char>(value[i]))) return false;
    }
    return true;
}
void iso(int64_t epoch, char (&out)[32]) {
    const time_t t = time_t(epoch); struct tm utc; gmtime_r(&t,&utc);
    strftime(out,sizeof(out),"%Y-%m-%dT%H:%M:%SZ",&utc);
}
void lose(const char* reason) {
    fault = reason; desynced = true; apiReady = false; statusDirty = true; payment.lose();
}
void envelope(JsonDocument& doc, const char* type, const char* reply = nullptr) {
    char id[37]; uuid(id); doc["v"] = 2; doc["type"] = type; doc["message_id"] = id; doc["boot_id"] = bootId;
    if (reply && reply[0]) doc["reply_to"] = reply;
}
bool queueBytes(const char* bytes) {
    const size_t length = strlen(bytes);
    if (txCount == TxLimit || length+1 >= sizeof(Frame::bytes)) { lose("UART_TX_OVERFLOW"); return false; }
    Frame& f = outgoing[txWrite]; memcpy(f.bytes,bytes,length); f.bytes[length]='\n'; f.length=length+1; f.position=0;
    txWrite=(txWrite+1)%TxLimit; ++txCount; return true;
}
bool send(JsonDocument& doc, Command* command = nullptr) {
    char bytes[640];
    if (measureJson(doc) >= sizeof(bytes)) { lose("UART_RESPONSE_OVERFLOW"); return false; }
    serializeJson(doc,bytes,sizeof(bytes));
    if (command) {
        if (strlen(bytes) >= sizeof(command->response)) { lose("COMMAND_RESPONSE_OVERFLOW"); return false; }
        copy(command->response,bytes);
    }
    return queueBytes(bytes);
}
void drainTx() {
    // Finish any already-started line before another owner writes to UART.
    if (identityLength && (identityPosition || !txCount)) {
        const size_t count=std::min(size_t(Serial.availableForWrite()),identityLength-identityPosition);
        if (count) identityPosition+=Serial.write(
            reinterpret_cast<const uint8_t*>(identityReply)+identityPosition,count);
        if (identityPosition==identityLength) { identityLength=0; identityPosition=0; }
        return;
    }
    if (!txCount) return;
    Frame& f = outgoing[txRead];
    const size_t writable = Serial.availableForWrite();
    if (!writable) return;
    const size_t count = std::min(writable,f.length-f.position);
    f.position += Serial.write(reinterpret_cast<const uint8_t*>(f.bytes)+f.position,count);
    if (f.position == f.length) { txRead=(txRead+1)%TxLimit; --txCount; }
}
void error(const char* reply, const char* code, Command* command = nullptr) {
    StaticJsonDocument<512> out; envelope(out,"ERROR",reply); out["code"] = code; out["error"] = code;
    if (command) command->pending = false;
    send(out,command);
}
void result(Command& command, bool ok, const char* code, bool pending = false) {
    StaticJsonDocument<512> out; envelope(out,"RESULT",command.id); out["ok"] = ok; out["code"] = code;
    command.pending = pending; send(out,&command);
}
void status(const char* reply) {
    StaticJsonDocument<768> out; envelope(out,"STATUS",reply);
    out["wifi"] = WiFi.status() == WL_CONNECTED;
    out["api_ready"] = apiReady && baselineReady && validAccountNumber(bank.c_str()) && !desynced && !apiFatal && clockSynced && WiFi.status() == WL_CONNECTED;
    out["audio_ready"] = audio.ready() && WiFi.status() == WL_CONNECTED;
    if (payment.session[0]) out["session_id"] = payment.session; else out["session_id"] = nullptr;
    if (payment.opened[0]) out["opened_at"] = payment.opened; else out["opened_at"] = nullptr;
    out["account_number"] = bank;
    out["session_state"] = stateName(payment.state);
    out["audio_test_state"] = audio.testState();
    out["error"] = fault[0] ? fault : audio.error();
    send(out);
}
Command* identify(JsonDocument& doc) {
    const char* id = doc["message_id"], *peer = doc["boot_id"];
    // Hash the full decoded command, never retain provisioning secrets in dedup.
    class HashWriter : public Print {
    public:
        mbedtls_sha256_context context;
        HashWriter() { mbedtls_sha256_init(&context); mbedtls_sha256_starts_ret(&context,0); }
        ~HashWriter() { mbedtls_sha256_free(&context); }
        size_t write(uint8_t byte) override { return write(&byte,1); }
        size_t write(const uint8_t* bytes, size_t size) override {
            mbedtls_sha256_update_ret(&context,bytes,size); return size;
        }
    } hash;
    serializeJson(doc,hash);
    uint8_t digest[32]; mbedtls_sha256_finish_ret(&hash.context,digest);
    for (Command& c : commands) if (c.used && !strcmp(c.id,id)) {
        if (strcmp(c.peer,peer) || memcmp(c.hash,digest,sizeof(digest))) error(id,"COMMAND_PAYLOAD_CONFLICT");
        else if (c.response[0]) queueBytes(c.response);
        return nullptr;
    }
    Command* slot = nullptr;
    for (Command& c : commands) {
        if (!c.used) { slot=&c; break; }
        if (c.pending || (c.pinsOpen && payment.active() && !strcmp(c.session,payment.session))) continue;
        if (!slot || c.age<slot->age) slot=&c;
    }
    if (slot) {
        *slot=Command{}; slot->used=true; slot->age=++commandAge;
        copy(slot->id,id); copy(slot->peer,peer); memcpy(slot->hash,digest,sizeof(digest));
        const char* sid=doc["session_id"] | "";
        copy(slot->session,sid);
        slot->pinsOpen=doc["type"]=="OPEN_WAIT";
        return slot;
    }
    lose("COMMAND_CACHE_OVERFLOW"); error(id,"COMMAND_CACHE_OVERFLOW"); return nullptr;
}
void sendEvent(Event& e) {
    StaticJsonDocument<768> out;
    out["v"]=2; out["type"]="TRANSACTION"; out["message_id"]=e.message; out["boot_id"]=bootId;
    if (e.session[0]) out["session_id"]=e.session; else out["session_id"]=nullptr;
    out["transaction_id"]=e.transaction.id; out["account_number"]=e.transaction.account;
    out["transaction_date"]=e.transaction.date; out["amount_in"]=e.transaction.amount; out["transfer_type"]="in";
    if (send(out)) { e.sentAt=millis(); e.emitted=true; }
}
void retryEvents(bool force = false) {
    if (desynced) return;
    for (size_t i=0;i<payment.eventCount && txCount<TxEventLimit;++i) {
        Event& e=payment.events[i];
        if ((force || e.ack==Ack::None || !e.emitted) && (!e.emitted || force || millis()-e.sentAt>=3000)) sendEvent(e);
    }
}
bool allSessionEventsEmitted() {
    for (size_t i=0;i<payment.eventCount;++i)
        if (!strcmp(payment.events[i].session,payment.session) && !payment.events[i].emitted) return false;
    return true;
}
bool seenBefore(const Transaction& t) {
    for (size_t i=0;i<seenCount;++i) if (!strcmp(seen[i].id,t.id)) return true;
    return false;
}
bool processBatch(ApiBatch& batch, bool baseline) {
    if (baseline) {
        // Startup/opening latest-ID baseline excludes all historical money, not
        // just the returned row. No baseline event or historical speech.
        if (payment.state==State::Opening && !payment.baseline(batch.cursor)) { lose("API_BASELINE_REQUIRED"); return false; }
        seenCount=0;
        baselineReady=true;
        return true;
    }
    size_t unseen=0;
    for (size_t i=0;i<batch.count;++i) if (!seenBefore(batch.items[i])) ++unseen;
    if (seenCount+unseen>SeenLimit || payment.eventCount+unseen>EventLimit) { lose("EVENT_WINDOW_OVERFLOW"); return false; }
    for (size_t i=0;i<batch.count;++i) {
        const Transaction& t=batch.items[i];
        if (seenBefore(t)) continue;
        char message[37]; uuid(message);
        if (!payment.add(t,message)) { lose("EVENT_WINDOW_OVERFLOW"); return false; }
        copy(seen[seenCount++].id,t.id);
        // V1 bank time may be rounded to a minute. New numeric IDs after the
        // opening baseline determine eligibility; time is audit data, not a gate.
        audio.enqueue(t);
    }
    return true;
}
void completeClose() {
    if (!closing || !closeAt || !allSessionEventsEmitted() || txCount>=TxEventLimit) return;
    char sid[IdSize]; copy(sid,payment.session);
    const char* received=payment.sufficient ? "SUFFICIENT" : payment.received ? "INSUFFICIENT" : "NONE";
    if (payment.state==State::Lost) return;
    payment.closeIfEmpty();
    StaticJsonDocument<512> out; envelope(out,"WAIT_CLOSED",closing->id); out["session_id"]=sid;
    char timestamp[32]; iso(closeAt,timestamp); out["closed_at"]=timestamp; out["received_state"]=received;
    closing->pending=false; send(out,closing); closing=nullptr; closeAt=0;
    if (!payment.active()) { retire(sid); ownerBoot[0]=0; ++generation; seenCount=0; }
}
bool closeReconciled = false;
bool syncReconciled = false;
void handleBatch(ApiBatch& batch) {
    inFlight=false;
    if (batch.generation!=generation || desynced) return;
    if (!batch.ok) {
        apiReady=false; fault=batch.error; apiFatal=batch.fatal;
        if (batch.overflow) lose(batch.error);
        nextPoll=millis()+std::max(backoff,batch.retryAfterMs);
        backoff=std::min<uint32_t>(backoff==24000 ? 60000 : backoff*2,60000);
        if (batch.fatal && opening && payment.state==State::Opening && !payment.openedEpoch) {
            // Definitive rejection before READY: no payment window ever opened.
            // Retire this ID; provisioning may now correct the rejected token.
            retire(payment.session);
            payment.closeIfEmpty();
            error(opening->id,batch.error,opening);
            opening=nullptr; readyAt=0; ownerBoot[0]=0; ++generation;
        }
        // Keep OPEN/CLOSE uncertain. Same command ID will reconcile after recovery.
        return;
    }
    apiReady=true; apiFatal=false; backoff=6000; nextPoll=millis()+6000;
    if (!desynced) fault="";
    copy(cursor,batch.cursor);
    payment.pruneOutside();
    if (!payment.active()) seenCount=0; // Idle's advancing numeric cutoff is the dedup boundary.
    if (!processBatch(batch,batch.kind==FetchKind::Baseline)) return;
    if (batch.kind==FetchKind::Baseline && opening && payment.state==State::Opening) readyAt=time(nullptr)+1;
    if (batch.kind==FetchKind::Sync && syncing) {
        // Full window consumed before auto resumes; all stable event IDs re-emit.
        for (size_t i=0;i<payment.eventCount;++i)
            if (!strcmp(payment.events[i].session,payment.session)) payment.events[i].emitted=false;
        syncReconciled=true;
    }
    if (batch.kind==FetchKind::Close && closing) { closeReconciled=true; retryEvents(); }
}
void acknowledge(JsonDocument& doc) {
    const bool wasActive=payment.active();
    char previousSession[IdSize]; copy(previousSession,payment.session);
    const char* message=doc["reply_to"] | "", *id=doc["transaction_id"] | "", *sid=doc["session_id"] | "";
    const char* value=doc["result"] | "";
    Ack ack=Ack::None;
    if (!strcmp(value,"IGNORED")) ack=Ack::Ignored;
    else if (!strcmp(value,"INSUFFICIENT")) ack=Ack::Insufficient;
    else if (!strcmp(value,"RESERVED")) ack=Ack::Reserved;
    else if (!strcmp(value,"COMMITTED")) ack=Ack::Committed;
    if (ack==Ack::Committed)
        for (const auto& previous : retiredSessions)
            if (!strcmp(previous.session,sid) && !strcmp(previous.message,message) &&
                !strcmp(previous.transaction,id) && previous.message[0]) return;
    if (ack==Ack::None || !payment.acknowledge(message,id,sid,ack)) { error(doc["message_id"],"ACK_MISMATCH"); return; }
    if (ack==Ack::Committed && wasActive && !payment.active()) {
        retire(previousSession,message,id); ownerBoot[0]=0; ++generation; seenCount=0;
        if (syncing) { error(syncing->id,"SESSION_COMMITTED",syncing); syncing=nullptr; syncReconciled=false; }
        if (closing) { error(closing->id,"SESSION_COMMITTED",closing); closing=nullptr; closeAt=0; closeReconciled=false; }
    }
}
void configure(JsonDocument& doc, Command& command, bool wifi) {
    if (payment.active()) { result(command,false,"SESSION_ACTIVE"); return; }
    if (!doc["save"].is<bool>() || !doc["save"].as<bool>() || !storageReady) { result(command,false,"CONFIG_NOT_SAVED"); return; }
    if (wifi) {
        const char* name=doc["ssid"].as<const char*>(), *secret=doc["password"].as<const char*>();
        if (!name || !name[0] || strlen(name)>32 || !secret || strlen(secret)>64) { result(command,false,"INVALID_WIFI_CONFIG"); return; }
        // Single NVS blob makes provisioning atomic across power loss.
        StaticJsonDocument<256> stored; stored["ssid"]=name; stored["password"]=secret;
        String json; serializeJson(stored,json);
        if (!config.putString("wifi",json)) { result(command,false,"NVS_WRITE_FAILED"); return; }
        ssid=name; password=secret; WiFi.disconnect(); WiFi.begin(ssid.c_str(),password.c_str());
    } else {
        const char* credential=doc["token"].as<const char*>(), *account=doc["account_number"].as<const char*>();
        if (!credential || !credential[0] || strlen(credential)>1024) { result(command,false,"INVALID_SEPAY_CONFIG"); return; }
        if (!validAccountNumber(account)) { result(command,false,"INVALID_ACCOUNT_NUMBER"); return; }
        for (const unsigned char* p=reinterpret_cast<const unsigned char*>(credential);*p;++p)
            if (*p<=32 || *p>=127) { result(command,false,"INVALID_SEPAY_CONFIG"); return; }
        StaticJsonDocument<1536> stored; stored["token"]=credential; stored["account_number"]=account;
        String json; serializeJson(stored,json);
        if (!config.putString("sepay",json)) { result(command,false,"NVS_WRITE_FAILED"); return; }
        token=credential; bank=account; seenCount=0; cursor[0]=0; baselineReady=false;
        if (!strcmp(fault,"INVALID_ACCOUNT_NUMBER") || !strcmp(fault,"SEPAY_RECONFIGURE_REQUIRED")) fault="";
        statusDirty=true;
    }
    ++generation; apiReady=false; apiFatal=false; nextPoll=millis(); result(command,true,"SAVED");
}
void command(char* line, size_t length) {
    if (!length) return; // A probe may prefix LF to discard boot fragments.
    if (discoveryNonce(line,length)) {
        if (!identityLength && deviceId[0]) {
            identityLength=snprintf(identityReply,sizeof(identityReply),
                "POS_DEVICE 1 %.*s ESP32_SPEAKER %s 2\n",32,line+13,deviceId);
            identityPosition=0;
        }
        return; // Never inspect or mutate boot/session/command ownership.
    }
    // Malformed discovery is not a JSON command and must not flood error TX.
    if (length>=12 && !memcmp(line,"POS_IDENTIFY",12)) return;
    JsonDocument& doc=incoming;
    if (deserializeJson(doc,line) || !doc.is<JsonObject>()) { error(nullptr,"INVALID_JSON"); return; }
    const char* id=doc["message_id"].as<const char*>(), *peer=doc["boot_id"].as<const char*>(), *type=doc["type"].as<const char*>();
    if (!validUuid(id) || !validUuid(peer) || !type || !doc["v"].is<int>() || doc["v"].as<int>()!=2) { error(nullptr,"INVALID_ENVELOPE"); return; }
    if (payment.active() && ownerBoot[0] && strcmp(ownerBoot,peer)) {
        lose("POS_RESTART_SESSION_LOST");
        if (!strcmp(type,"HELLO") || !strcmp(type,"STATUS")) status(id);
        else error(id,"POS_RESTART_SESSION_LOST");
        return;
    }
    if (!strcmp(type,"HELLO") || !strcmp(type,"STATUS")) { status(id); return; }
    if (!strcmp(type,"EVENT_ACK")) { acknowledge(doc); return; }
    if (strcmp(type,"CONFIG_WIFI") && strcmp(type,"CONFIG_SEPAY") && strcmp(type,"TEST_AUDIO") && strcmp(type,"OPEN_WAIT") && strcmp(type,"SYNC_WAIT") && strcmp(type,"CLOSE_WAIT")) { error(id,"UNKNOWN_TYPE"); return; }
    Command* c=identify(doc); if (!c) return;
    if (!strcmp(type,"CONFIG_WIFI") || !strcmp(type,"CONFIG_SEPAY")) { configure(doc,*c,!strcmp(type,"CONFIG_WIFI")); return; }
    if (!strcmp(type,"TEST_AUDIO")) {
        if (payment.active()) { result(*c,false,"SESSION_ACTIVE"); return; }
        if (!doc["amount"].is<int64_t>() || doc["amount"].as<int64_t>()<0 || doc["amount"].as<int64_t>()>MaxMoney) {
            result(*c,false,"INVALID_AMOUNT"); return;
        }
        const bool accepted=audio.test(doc["amount"].as<int64_t>());
        result(*c,accepted,accepted ? "QUEUED" : "AUDIO_BUSY");
        statusDirty=true;
        return;
    }
    const char* sid=doc["session_id"].as<const char*>();
    if (!validUuid(sid)) { result(*c,false,"INVALID_SESSION"); return; }
    if (!strcmp(type,"OPEN_WAIT")) {
        if (retired(sid)) { result(*c,false,"SESSION_RETIRED"); return; }
        if (payment.active()) { result(*c,false,"SESSION_ACTIVE"); return; }
        if (desynced || !workerReady) { result(*c,false,"RECONCILIATION_REQUIRED"); return; }
        if (!doc["total"].is<int64_t>() || doc["total"].as<int64_t>()<=0 || doc["total"].as<int64_t>()>MaxMoney) { result(*c,false,"INVALID_TOTAL"); return; }
        if (!validAccountNumber(bank.c_str())) { result(*c,false,"INVALID_ACCOUNT_NUMBER"); return; }
        if (!clockSynced || WiFi.status()!=WL_CONNECTED || token.isEmpty() || !baselineReady || !apiReady || apiFatal) { result(*c,false,"NOT_READY"); return; }
        payment.pruneOutside();
        if (!payment.begin(sid,bank.c_str(),doc["total"].as<int64_t>())) { result(*c,false,"OPEN_REJECTED"); return; }
        copy(ownerBoot,peer); opening=c; readyAt=0; ++generation; nextPoll=millis();
        result(*c,true,"PENDING",true); return;
    }
    if (!payment.active() || strcmp(payment.session,sid)) { result(*c,false,"SESSION_MISMATCH"); return; }
    if (payment.state==State::Lost) { result(*c,false,"RECONCILIATION_REQUIRED"); return; }
    if (!strcmp(type,"SYNC_WAIT")) {
        const char* opened=doc["opened_at"].as<const char*>(); int64_t parsed=0;
        if (!opened || !parseIso(opened,parsed) || parsed!=payment.openedEpoch || !payment.openedEpoch || syncing) { result(*c,false,"SYNC_MISMATCH"); return; }
        syncing=c; nextPoll=millis(); result(*c,true,"PENDING",true); return;
    }
    const char* reason=doc["reason"] | "";
    if (strcmp(reason,"CANCEL") && strcmp(reason,"CHANGE_METHOD")) { result(*c,false,"INVALID_CLOSE_REASON"); return; }
    if (closing) { result(*c,false,"CLOSE_PENDING"); return; }
    if (!payment.openedEpoch || payment.state==State::Opening) { result(*c,false,"OPEN_PENDING"); return; }
    closing=c; closeAt=time(nullptr)+1; closeReconciled=false;
    if (payment.state!=State::Reserved) payment.state=State::Closing;
    result(*c,true,"PENDING",true); nextPoll=millis();
}
void syncClock(struct timeval*) { clockSynced=true; }
void schedule() {
    if (bank.length() && !validAccountNumber(bank.c_str())) {
        apiReady=false;
        if (strcmp(fault,"INVALID_ACCOUNT_NUMBER")) { fault="INVALID_ACCOUNT_NUMBER"; statusDirty=true; }
        return;
    }
    const int64_t now=time(nullptr);
    if (!clockSynced || now<1704067200) { apiReady=false; return; }
    if (lastWall && payment.active()) {
        const int64_t expected=lastWall+(millis()-lastWallMillis)/1000;
        if (now<lastWall || llabs(now-expected)>2) lose("CLOCK_CHANGED_DURING_SESSION");
    }
    lastWall=now; lastWallMillis=millis();
    if (opening && readyAt && now>=readyAt && !desynced) {
        char opened[32]; iso(readyAt,opened); payment.ready(readyAt,opened);
        StaticJsonDocument<512> out; envelope(out,"WAIT_READY",opening->id); out["session_id"]=payment.session;
        out["opened_at"]=opened; out["account_number"]=bank;
        opening->pending=false; send(out,opening); opening=nullptr; readyAt=0; nextPoll=millis();
    }
    if (syncing && syncReconciled) {
        retryEvents();
        if (allSessionEventsEmitted() && txCount<TxEventLimit) {
            result(*syncing,true,"SYNCED"); syncing=nullptr; syncReconciled=false;
        }
    }
    if (closing && closeReconciled) { retryEvents(); completeClose(); }
    if (inFlight || !workerReady || token.isEmpty() || bank.isEmpty() || apiFatal || desynced ||
        WiFi.status()!=WL_CONNECTED || int32_t(millis()-nextPoll)<0) return;
    if ((opening && readyAt) || (closing && (now<=closeAt || closeReconciled))) return;
    ApiRequest request;
    request.generation=generation;
    request.kind=(opening || !baselineReady) ? FetchKind::Baseline : closing ? FetchKind::Close : syncing ? FetchKind::Sync : FetchKind::Poll;
    copy(request.token,token.c_str()); copy(request.account,bank.c_str());
    // One inclusive ID-window request. Never advance the session cutoff:
    // SYNC/CLOSE must read back every post-opening ID, including late bank dates.
    if (request.kind!=FetchKind::Baseline) copy(request.cursor,payment.active() ? payment.baselineId : cursor);
    if (api.submit(request)) inFlight=true;
    else lose("API_REQUEST_QUEUE_OVERFLOW");
    memset(request.token,0,sizeof(request.token));
}
}

void setup() {
    esp_log_level_set("*",ESP_LOG_NONE);
    Serial.setRxBufferSize(8192); Serial.begin(115200,SERIAL_8N1); Serial.setDebugOutput(false);
    Serial.onReceiveError([](hardwareSerial_error_t value) {
        if (value==UART_BUFFER_FULL_ERROR || value==UART_FIFO_OVF_ERROR ||
            value==UART_FRAME_ERROR || value==UART_PARITY_ERROR) uartReceiveFault=true;
    });
    uuid(bootId);
    uint8_t baseMac[6];
    if (esp_efuse_mac_get_default(baseMac)==ESP_OK) deviceMacId(baseMac,deviceId);
    storageReady=config.begin("receipt-config",false);
    if (storageReady) {
        StaticJsonDocument<1536> saved;
        if (!deserializeJson(saved,config.getString("wifi","{}"))) { ssid=saved["ssid"] | ""; password=saved["password"] | ""; }
        saved.clear();
        if (!deserializeJson(saved,config.getString("sepay","{}"))) {
            // V2's old UUID field is intentionally not loaded or migrated.
            // Require explicit User API token + digit-string account provisioning.
            const char* account=saved["account_number"].as<const char*>();
            const char* credential=saved["token"].as<const char*>();
            if (validAccountNumber(account) && credential && credential[0]) { token=credential; bank=account; }
            else if (saved.size()) fault="SEPAY_RECONFIGURE_REQUIRED";
        }
    } else fault="NVS_INIT_FAILED";
    WiFi.persistent(false); WiFi.mode(WIFI_STA); WiFi.setAutoReconnect(true);
    if (ssid.length()) WiFi.begin(ssid.c_str(),password.c_str());
    sntp_set_time_sync_notification_cb(syncClock);
    configTime(0,0,"time.google.com","pool.ntp.org","time.cloudflare.com");
    workerReady=api.begin(); if (!workerReady) lose("API_WORKER_INIT_FAILED");
    audio.begin();
}
void loop() {
    drainTx();
    if (uartReceiveFault.exchange(false)) { lose("UART_RX_DESYNCHRONIZED"); framer.discard(); }
    // Bound each pass so an endless host stream cannot starve result processing.
    for (unsigned n=0;n<512 && Serial.available();++n) {
        const char byte=char(Serial.read());
        if (byte!='\n' && receivedLineLength<4096) ++receivedLineLength;
        const auto parsed=framer.push(byte);
        if (parsed==LineFramer::Result::Frame) command(framer.data(),receivedLineLength);
        else if (parsed==LineFramer::Result::Oversize) error(nullptr,"FRAME_TOO_LARGE");
        if (byte=='\n') receivedLineLength=0;
    }
    if (ApiBatch* batch=api.take()) handleBatch(*batch);
    if (WiFi.status()!=WL_CONNECTED) {
        apiReady=false;
        if (opening) readyAt=0;
        if (ssid.length() && millis()-lastWiFiAttempt>15000) { lastWiFiAttempt=millis(); WiFi.reconnect(); }
    }
    if (statusDirty && txCount<TxEventLimit) { statusDirty=false; status(nullptr); }
    schedule(); retryEvents(); drainTx(); delay(1);
}
