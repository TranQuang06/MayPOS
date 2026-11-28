#include <Arduino.h>
#include <HTTPClient.h>
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <esp_system.h>
#include <esp_heap_caps.h>
#include <mbedtls/base64.h>
#include <time.h>
#include "dock_rpc.h"
#include "dock_network.h"
#include "dock_roots.h"
#include "dock_diagnostics.h"

#if !__has_include("config_local.h")
#error "Create include/config_local.h from config.example.h; production credentials have no fallback."
#else
#include "config_local.h"
#endif
#if !defined(WIFI_SSID) || !defined(WIFI_PASSWORD) || !defined(SUPABASE_URL) || !defined(SUPABASE_PUBLISHABLE_KEY) || !defined(DOCK_DEVICE_EMAIL) || !defined(DOCK_DEVICE_PASSWORD) || !defined(DOCK_ID)
#error "config_local.h must define WIFI_SSID, WIFI_PASSWORD, SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, DOCK_DEVICE_EMAIL, DOCK_DEVICE_PASSWORD, DOCK_ID."
#endif

namespace dock {
namespace {
constexpr bool equalText(const char* a,const char* b) { return *a==*b&&(!*a||equalText(a+1,b+1)); }
constexpr bool prefix(const char* s,const char* p) { return !*p||(*s==*p&&prefix(s+1,p+1)); }
static_assert(sizeof(WIFI_SSID)>1&&sizeof(WIFI_SSID)<=33,"Invalid WIFI_SSID length");
static_assert(sizeof(WIFI_PASSWORD)>1&&sizeof(WIFI_PASSWORD)<=65,"Invalid WIFI_PASSWORD length");
static_assert(sizeof(SUPABASE_URL)>9&&sizeof(SUPABASE_URL)<=256&&prefix(SUPABASE_URL,"https://"),"SUPABASE_URL must be an HTTPS origin");
static_assert(SUPABASE_URL[sizeof(SUPABASE_URL)-2]!='/',"SUPABASE_URL must not end with slash");
static_assert(sizeof(SUPABASE_PUBLISHABLE_KEY)>1&&sizeof(SUPABASE_PUBLISHABLE_KEY)<=2048,"Invalid public API key length");
static_assert(!prefix(SUPABASE_PUBLISHABLE_KEY,"sb_secret_"),"Secret/service_role keys are forbidden");
static_assert(sizeof(DOCK_DEVICE_EMAIL)>1&&sizeof(DOCK_DEVICE_EMAIL)<=255,"Invalid device email length");
static_assert(sizeof(DOCK_DEVICE_PASSWORD)>1&&sizeof(DOCK_DEVICE_PASSWORD)<=255,"Invalid device password length");
static_assert(equalText(DOCK_ID,"DOCK_01"),"Only approved fixed DOCK_01 is supported");
constexpr size_t kBodyMax=8192;
// Expose SDK connect so freshness is checked after TLS, before sending the body.
class DockHttp : public HTTPClient {
 public:
  bool prepare() { return connect(); }
  void finish(bool complete) {
    if(!complete) setReuse(false);
    end();setReuse(true);
  }
};
class BodySink : public Stream {
 public:
  BodySink(char* storage,size_t capacity):storage_(storage),capacity_(capacity) {}
  size_t write(uint8_t byte) override { return write(&byte,1); }
  size_t write(const uint8_t* bytes,size_t size) override {
    if(size>capacity_-length_) { overflow_=true;return 0; }
    memcpy(storage_+length_,bytes,size);length_+=size;return size;
  }
  int available() override { return 0; }int read() override { return -1; }
  int peek() override { return -1; }void flush() override {}
  size_t length() const { return length_; }bool overflowed() const { return overflow_; }
 private:
  char* storage_;size_t capacity_,length_=0;bool overflow_=false;
};
bool publicKeyOnly() {
  const char* key=SUPABASE_PUBLISHABLE_KEY;
  if(prefix(key,"sb_publishable_")) return strlen(key)>15;
  const char* begin=strchr(key,'.');if(!begin) return false;
  const char* end=strchr(++begin,'.');if(!end||strchr(end+1,'.')) return false;
  size_t size=size_t(end-begin);if(!size||size>1020) return false;
  char encoded[1025];memcpy(encoded,begin,size);
  for(size_t i=0;i<size;++i) { if(encoded[i]=='-') encoded[i]='+';else if(encoded[i]=='_') encoded[i]='/'; }
  while(size%4) encoded[size++]='=';encoded[size]=0;
  uint8_t decoded[1025];size_t length=0;
  if(mbedtls_base64_decode(decoded,sizeof(decoded)-1,&length,reinterpret_cast<const uint8_t*>(encoded),size)) return false;
  decoded[length]=0;StaticJsonDocument<1024> claims;
  if(deserializeJson(claims,decoded,length)||claims.overflowed()) return false;
  const char* role=nullptr;return text(claims["role"],role,32)&&!strcmp(role,"anon");
}
class Worker {
 public:
  explicit Worker(Channels& channels):channels_(channels) {}
  void run();
 private:
  Channels& channels_;View view_;Report restart_;
  WiFiClientSecure tls_;DockHttp http_; // TLS outlives the HTTP client.
  // One bounded JSON arena allocated once; credentials/tokens stay private RAM.
  DynamicJsonDocument document_{16384};
  char requestBody_[kBodyMax+1]{},responseBody_[kBodyMax+1]{};
  char access_[4097]{},refresh_[2049]{};uint32_t expiry_=0;
  uint32_t backoff_=1000,retryAfter_=0,lastWifiAttempt_=0,requestStatusAt_=0;
  bool authDenied_=false,haveWifiAttempt_=false,clockStarted_=false,bootstrapped_=false,requestHasStatus_=false;
  bool event(NetEvent& event);
  void refreshView() { xQueuePeek(channels_.views,&view_,0); }
  int request(const char* path,bool bearer,bool get=false);
  bool authorized(const char* path,bool get=false);
  bool auth(bool refreshing);
  bool fetch();bool report(const Report& sent,ReportAck& ack);bool bootstrap();
  void pauseFailure();
};
bool Worker::event(NetEvent& value) {
  // Claimed commands are never discarded when the UART consumer is busy.
  while(xQueueSend(channels_.events,&value,pdMS_TO_TICKS(100))!=pdTRUE) vTaskDelay(pdMS_TO_TICKS(5));
  return true;
}
int Worker::request(const char* path,bool bearer,bool get) {
  retryAfter_=0;
  if(document_.overflowed()) return -2;
  auto& tls=tls_;auto& http=http_;
  char url[512];int n=snprintf(url,sizeof(url),"%s%s",SUPABASE_URL,path);
  if(n<0||size_t(n)>=sizeof(url)||!http.begin(tls,url)) return -1;
  const char* headers[]={"Retry-After"};http.collectHeaders(headers,1);
  http.addHeader("apikey",SUPABASE_PUBLISHABLE_KEY);http.addHeader("Content-Type","application/json");
  if(bearer) { String authorization("Bearer ");authorization+=access_;http.addHeader("Authorization",authorization); }
  uint32_t started=millis();bool reused=http.connected();char diagnostic[256];
  if(!bearer) {
    snprintf(diagnostic,sizeof(diagnostic),"[dock.tls] begin op=AUTH handshake_s=15 epoch=%lld heap=%u largest=%u stack_min=%u",
      static_cast<long long>(time(nullptr)),unsigned(ESP.getFreeHeap()),
      unsigned(heap_caps_get_largest_free_block(MALLOC_CAP_8BIT)),unsigned(uxTaskGetStackHighWaterMark(nullptr)));
    Serial.println(diagnostic);
  }
  auto transportFailure=[&](int status,const char* phase) {
    char error[96]{};int tlsError=tls.lastError(error,sizeof(error));
    snprintf(diagnostic,sizeof(diagnostic),"[dock.http] transport=%d phase=%s op=%s elapsed_ms=%lu tls=%d detail=%s heap=%u largest=%u stack_min=%u",
      status,phase,bearer?(get?"READ":"RPC"):"AUTH",static_cast<unsigned long>(millis()-started),
      tlsError,tlsError?error:"NONE",unsigned(ESP.getFreeHeap()),
      unsigned(heap_caps_get_largest_free_block(MALLOC_CAP_8BIT)),unsigned(uxTaskGetStackHighWaterMark(nullptr)));
    Serial.println(diagnostic);http.finish(false);return status;
  };
  if(!http.prepare()) return transportFailure(HTTPC_ERROR_CONNECTION_REFUSED,"CONNECT");
  if(!reused) {
    snprintf(diagnostic,sizeof(diagnostic),"[dock.tls] connected elapsed_ms=%lu handshake_s=15",
      static_cast<unsigned long>(millis()-started));
    Serial.println(diagnostic);
  }
  // Auth scratch cannot overwrite the serialized RPC preserved for a 401 retry.
  char* body=bearer?requestBody_:responseBody_;
  size_t length=encodeRequest(document_,body,sizeof(requestBody_),bearer&&requestHasStatus_,requestStatusAt_,millis());
  if(!length) { http.finish(false);return -2; }
  document_.clear();
  int status=get?http.GET():http.POST(reinterpret_cast<uint8_t*>(body),length);
  String retry=http.header("Retry-After");
  if(retry.length()) {
    char* end=nullptr;unsigned long seconds=strtoul(retry.c_str(),&end,10);
    if(end&&!*end) retryAfter_=uint32_t(seconds>86400?86400:seconds)*1000;
    else {
      struct tm date{};char* tail=strptime(retry.c_str(),"%a, %d %b %Y %H:%M:%S GMT",&date);
      if(tail&&!*tail) { time_t delta=mktime(&date)-time(nullptr);if(delta>0) retryAfter_=uint32_t(delta>86400?86400:delta)*1000; }
    }
  }
  if(status<=0) return transportFailure(status,"HTTP");
  if(http.getSize()>int(kBodyMax)) { http.finish(false);Serial.println("[dock.http] response_too_large");return -2; }
  BodySink sink(responseBody_,kBodyMax);int copied=http.writeToStream(&sink);
  bool complete=!sink.overflowed()&&copied>=0&&size_t(copied)==sink.length();
  http.finish(complete);
  if(!complete) return -2;
  responseBody_[sink.length()]=0;
  if(status>=200&&status<300) {
    if(!sink.length()||deserializeJson(document_,responseBody_,sink.length(),DeserializationOption::NestingLimit(12))||document_.overflowed()) {
      Serial.println("[dock.http] invalid_json");return -2;
    }
  } else {
    const char* code=nullptr;const char* message=nullptr;
    if(!deserializeJson(document_,responseBody_,sink.length(),DeserializationOption::NestingLimit(12))&&!document_.overflowed()) {
      code=document_["code"].as<const char*>();message=document_["message"].as<const char*>();
    }
    Serial.printf("[dock.http] status=%d code=%s error=%s\n",status,diagnosticSqlCode(code),diagnosticDockError(message));
  }
  return status;
}
bool Worker::auth(bool refreshing) {
  document_.clear();JsonObject p=document_.to<JsonObject>();
  if(refreshing) p["refresh_token"]=refresh_;
  else { p["email"]=DOCK_DEVICE_EMAIL;p["password"]=DOCK_DEVICE_PASSWORD; }
  int status=request(refreshing?"/auth/v1/token?grant_type=refresh_token":"/auth/v1/token?grant_type=password",false);
  if(status==400||status==401||status==403) {
    authDenied_=true;memset(access_,0,sizeof(access_));memset(refresh_,0,sizeof(refresh_));return false;
  }
  if(status!=200) return false;
  const char *access=nullptr,*refresh=nullptr,*type=nullptr;uint32_t seconds;
  if(!text(document_["access_token"],access,sizeof(access_)-1)||!*access||
     !text(document_["refresh_token"],refresh,sizeof(refresh_)-1)||!*refresh||
     !text(document_["token_type"],type,16)||strcmp(type,"bearer")||
     !uintValue(document_["expires_in"],seconds)||seconds<120||seconds>86400) return false;
  memcpy(access_,access,strlen(access)+1);memcpy(refresh_,refresh,strlen(refresh)+1);
  expiry_=millis()+seconds*1000;Serial.println("[dock.auth] ready");return true;
}
bool Worker::authorized(const char* path,bool get) {
  int status=request(path,true,get);
  if(status==401) {
    // The RPC remains in requestBody_ while Auth uses responseBody_ as scratch.
    if(!refresh_[0]||!auth(true)) return false;
    // Read-only parsing copies strings into the arena before reserialization.
    document_.clear();if(deserializeJson(document_,static_cast<const char*>(requestBody_))||document_.overflowed()) return false;
    if(requestHasStatus_&&uint32_t(millis()-requestStatusAt_)>3000) document_["p_status"]=nullptr;
    status=request(path,true,get);
  }
  if(status==401||status==403) authDenied_=true;
  return status==200;
}
bool Worker::fetch() {
  refreshView();if(!view_.freeSlots) return true;
  requestHasStatus_=false;
  document_.clear();document_.to<JsonObject>();uint32_t started=millis();
  if(!authorized("/rest/v1/rpc/rpc_dock_simple_fetch")) return false;
  NetEvent e;bool hasCommand=false;
  if(!parseFetch(document_.as<JsonVariantConst>(),e.command,hasCommand,started,millis())) {
    Serial.println("[dock.protocol] fetch invalid_schema");return false;
  }
  if(!hasCommand) return true;
  event(e);
  // Do not use an old free-slot snapshot for the next claim.
  do { vTaskDelay(pdMS_TO_TICKS(5));refreshView(); } while(view_.acceptedCommand!=e.command.id);
  return true;
}
bool Worker::report(const Report& sent,ReportAck& ack) {
  requestHasStatus_=sent.hasStatus;requestStatusAt_=sent.statusAt;
  encodeReport(document_,sent,millis());
  if(!authorized("/rest/v1/rpc/rpc_dock_simple_report")) return false;
  if(!parseReportAck(document_.as<JsonVariantConst>(),sent,ack)) {
    Serial.println("[dock.protocol] report invalid_ack");return false;
  }
  for(unsigned i=0;i<ack.rejectedCount;++i) Serial.printf("[dock.report] rejected=%s\n",ack.rejected[i].reason);
  return true;
}
bool Worker::bootstrap() {
  if(!restart_.resultCount) {
    requestHasStatus_=false;
    document_.clear();document_.to<JsonObject>();
    if(!authorized("/rest/v1/dock_commands_simple?select=command_id&dock_id=eq." DOCK_ID "&status=eq.SENT&order=command_order.asc&limit=4",true)) return false;
    if(!parseSent(document_.as<JsonVariantConst>(),restart_.results,restart_.resultCount)) {
      Serial.println("[dock.protocol] startup invalid_sent");return false;
    }
    if(!restart_.resultCount) { bootstrapped_=true;return true; }
  }
  refreshView();restart_.hasStatus=view_.report.hasStatus;restart_.status=view_.report.status;restart_.statusAt=view_.report.statusAt;
  ReportAck ack;if(!report(restart_,ack)) return false;
  unsigned kept=0;
  for(unsigned i=0;i<restart_.resultCount;++i) {
    bool retired=false;const auto& r=restart_.results[i];
    for(unsigned j=0;j<ack.resultCount;++j) retired|=r.id==ack.results[j];
    for(unsigned j=0;j<ack.rejectedCount;++j) retired|=r.id==ack.rejected[j].id;
    if(!retired) restart_.results[kept++]=r;
  }
  restart_.resultCount=uint8_t(kept);return true;
}
void Worker::pauseFailure() {
  uint32_t wait=backoff_;if(retryAfter_>wait) wait=retryAfter_;
  vTaskDelay(pdMS_TO_TICKS(wait));backoff_=backoff_>=16000?30000:backoff_*2;
}
void Worker::run() {
  authDenied_=!publicKeyOnly();
#ifdef SUPABASE_TLS_ROOT_CA
  tls_.setCACert(SUPABASE_TLS_ROOT_CA);
#else
  tls_.setCACert(kTlsRoots);
#endif
  tls_.setHandshakeTimeout(15);tls_.setTimeout(5);
  http_.setConnectTimeout(5000);http_.setTimeout(5000);http_.setReuse(true);
  http_.setFollowRedirects(HTTPC_DISABLE_FOLLOW_REDIRECTS);
  WiFi.persistent(false);WiFi.mode(WIFI_STA);WiFi.setAutoReconnect(false);
  int loggedWifi=-1;bool loggedClock=false;
  Serial.printf("[dock.network] core=%d priority=%u stack_min=%u\n",xPortGetCoreID(),
    unsigned(uxTaskPriorityGet(nullptr)),unsigned(uxTaskGetStackHighWaterMark(nullptr)));
  for(;;) {
    refreshView();int wifi=WiFi.status();
    if(wifi!=loggedWifi) { Serial.printf("[dock.wifi] status=%d\n",wifi);loggedWifi=wifi; }
    if(wifi!=WL_CONNECTED) {
      http_.finish(false);
      uint32_t now=millis();
      if(!haveWifiAttempt_||uint32_t(now-lastWifiAttempt_)>=30000) { haveWifiAttempt_=true;lastWifiAttempt_=now;WiFi.begin(WIFI_SSID,WIFI_PASSWORD); }
      vTaskDelay(pdMS_TO_TICKS(500));continue;
    }
    if(!clockStarted_) { configTime(0,0,"time.google.com","pool.ntp.org");clockStarted_=true; }
    if(time(nullptr)<1704067200) { vTaskDelay(pdMS_TO_TICKS(500));continue; }
    if(!loggedClock) { Serial.println("[dock.clock] ready");loggedClock=true; }
    if(authDenied_) { vTaskDelay(pdMS_TO_TICKS(1000));continue; }
    if(!access_[0]||int32_t(expiry_-millis())<60000) if(!auth(refresh_[0]!=0)) { pauseFailure();continue; }
    bool ok;
    if(!bootstrapped_) ok=bootstrap();
    else {
      refreshView();Report sent=view_.report;ReportAck ack;ok=report(sent,ack);
      if(ok) {
        NetEvent e;e.kind=EventKind::Reported;e.ack=ack;event(e);
        // STOP can be fetched while a CAP is still waiting for its result.
        ok=fetch();
      }
    }
    if(ok) { backoff_=1000;vTaskDelay(pdMS_TO_TICKS(1000)); } else pauseFailure();
  }
}
} // namespace
void networkTask(void* argument) {
  static Worker worker(*static_cast<Channels*>(argument));worker.run();
}
} // namespace dock
