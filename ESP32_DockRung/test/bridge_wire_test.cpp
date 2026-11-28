#include "dock_rpc.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
using namespace dock;
namespace {
Uuid id(unsigned n) { Uuid value;value.b[0]=0x10;value.b[15]=uint8_t(n);return value; }
Frame decoded(const Frame& wire) { Frame f;assert(decodeLine(wire.bytes,wire.size,f));return f; }
Frame body(const char* value) { return decoded(encodeBody(value)); }
Frame reply(const char* kind,const Uuid& uuid,const char* tail) {
  char compact[33],line[160];formatUuid32(uuid,compact);snprintf(line,sizeof(line),"%s|%s|%s",kind,compact,tail);return body(line);
}
struct Harness {
  Frame sent[64];unsigned count=0;
  static bool send(void* context,const Frame& frame) {
    auto& h=*static_cast<Harness*>(context);assert(h.count<64);h.sent[h.count++]=frame;return true;
  }
};
CloudCommand command(unsigned n,Op op=Op::CAP,uint8_t card=1,uint32_t at=0,uint32_t remaining=10000) {
  CloudCommand c;c.id=id(n);c.order=n;c.op=op;c.card=card;c.receivedAt=at;c.remaining=remaining;return c;
}
Frame stat(uint32_t uptime,const Uuid& returned=Uuid{},const Uuid& cap1=Uuid{},const Uuid& cap2=Uuid{},uint8_t taken=0) {
  char ids[3][33],line[240];const Uuid values[]={cap1,cap2,returned};
  for(unsigned i=0;i<3;++i) { if(values[i].zero()) strcpy(ids[i],"0");else formatUuid32(values[i],ids[i]); }
  snprintf(line,sizeof(line),"STAT|%lu|1|1|0|0|1|NONE|NONE|%s|%s|%s|0|%u",
    static_cast<unsigned long>(uptime),ids[0],ids[1],ids[2],unsigned(taken));return body(line);
}
void wireEdges() {
  assert(crc16(reinterpret_cast<const uint8_t*>("123456789"),9)==0x29b1);
  Uuid uuid;assert(parseUuid("00112233-4455-6677-8899-aabbccddeeff",uuid));
  char canonical[37];formatUuid(uuid,canonical);assert(!strcmp(canonical,"00112233-4455-6677-8899-aabbccddeeff"));
  assert(!parseUuid("00112233-4455-6677-8899-AABBCCDDEEFF",uuid));
  assert(!parseUuid32("00000000000000000000000000000000",uuid));
  Frame wire=encodeCommand(id(1),INT64_MAX,2,Op::STOP),f=decoded(wire);
  assert(f.id==id(1)&&f.order==uint64_t(INT64_MAX)&&f.card==2&&f.op==Op::STOP);
  Frame broken=wire;broken.bytes[8]^=1;assert(!decodeLine(broken.bytes,broken.size,f));
  char invalid[][100]={"CMD|10000000000000000000000000000001|9223372036854775808|1|CAP",
    "CMD|10000000000000000000000000000001|0|1|CAP","CMD|10000000000000000000000000000001|01|1|CAP",
    "CMD|10000000000000000000000000000001|1|3|CAP","CMD|10000000000000000000000000000001|1|1|CAP_THE",
    "STAT|0|4|0|0|0|0|NONE|NONE|0|0|0|0|0","STAT|0|0|0|0|3|0|NONE|NONE|0|0|0|0|0",
    "STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0", // Old 13-field STAT is rejected.
    "STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0|0|0",
    "STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0|4","STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0|-1",
    "STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0|01","STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0|",
    "STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0|1","STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0|2",
    "STAT|0|0|0|0|0|0|NONE|NONE|0|0|0|0|3"};
  for(const auto& s:invalid) { Frame bad=encodeBody(s);assert(!decodeLine(bad.bytes,bad.size,f)); }
  for(unsigned mask=0;mask<=3;++mask) {
    f=stat(123,Uuid{},id(61),id(62),uint8_t(mask));
    assert(f.status.taken==mask&&f.status.caps[0]==id(61)&&f.status.caps[1]==id(62));
  }
  const char* missingCap[]={
    "STAT|0|0|0|0|0|0|NONE|NONE|10000000000000000000000000000001|0|0|0|2",
    "STAT|0|0|0|0|0|0|NONE|NONE|0|10000000000000000000000000000002|0|0|1",
    "STAT|0|0|0|0|0|0|NONE|NONE|10000000000000000000000000000001|0|0|0|3",
    "STAT|0|0|0|0|0|0|NONE|NONE|0|10000000000000000000000000000002|0|0|3"};
  for(const auto* s:missingCap) { Frame bad=encodeBody(s);assert(!decodeLine(bad.bytes,bad.size,f)); }
  Frame crlf=wire;crlf.bytes[crlf.size-1]='\r';crlf.bytes[crlf.size++]='\n';assert(decodeLine(crlf.bytes,crlf.size,f));
  Parser p;
  for(unsigned i=0;i<wire.size/2;++i) assert(p.push(wire.bytes[i],1));assert(!p.take(f,1));
  for(unsigned i=wire.size/2;i<wire.size;++i) assert(p.push(wire.bytes[i],2));assert(p.take(f,2)&&f.id==id(1));
  assert(p.push('C',3));assert(!p.take(f,103));
  for(unsigned i=0;i<wire.size;++i) p.push(wire.bytes[i],104);
  assert(!p.take(f,104)); // A timed-out suffix is never interpreted as a new line.
  for(unsigned i=0;i<wire.size;++i) p.push(wire.bytes[i],105);assert(p.take(f,105));
  for(unsigned i=0;i<256;++i) { p.push('x',110);p.take(f,110); }
  p.push('\n',111);assert(!p.take(f,111)&&p.overflowed());
  for(unsigned i=0;i<wire.size;++i) p.push(wire.bytes[i],112);assert(p.take(f,112));
  p.reset();for(unsigned i=0;i<kRingSize;++i) assert(p.push('x',120));assert(!p.push('x',120)&&p.overflowed());
  p.push('\n',121);assert(!p.take(f,121));
  for(unsigned i=0;i<wire.size;++i) p.push(wire.bytes[i],122);assert(p.take(f,122));
  char longBody[251];memset(longBody,'X',250);longBody[250]=0;assert(encodeBody(longBody).size==256);
  uint8_t oversized[257]{};assert(!decodeLine(oversized,sizeof(oversized),f));
}
void retriesExpiryAndTimeout() {
  Harness h;Bridge b(Harness::send,&h);auto c=command(1);assert(b.offer(c,0));b.tick(0);
  b.tick(299);assert(h.count==1);b.tick(300);b.tick(600);assert(h.count==3);
  assert(!memcmp(h.sent[0].bytes,h.sent[2].bytes,h.sent[0].size));
  auto renewed=c;renewed.remaining=10000;renewed.receivedAt=800;assert(b.offer(renewed,800));
  b.tick(900);assert(h.count==3&&b.view(900).report.results[0].result==Result::UNKNOWN);
  b.tick(2000);assert(h.count==3);
  Harness h2;Bridge b2(Harness::send,&h2);c=command(2,Op::CAP,1,0,100);b2.offer(c,0);b2.tick(100);
  assert(h2.count==0&&b2.view(100).report.results[0].result==Result::FAILED);
  Harness h3;Bridge b3(Harness::send,&h3);c=command(3,Op::CAP,1,0,200);b3.offer(c,0);b3.tick(0);b3.tick(300);
  assert(h3.count==1&&b3.view(300).report.results[0].result==Result::UNKNOWN);
  Harness h4;Bridge b4(Harness::send,&h4);c=command(4);b4.offer(c,0);b4.tick(0);b4.receive(reply("ACK",c.id,"ACCEPTED"),1);
  b4.tick(29999);assert(b4.view(29999).report.resultCount==0);b4.tick(30000);
  assert(!strcmp(b4.view(30000).report.results[0].reason,"RESULT_TIMEOUT"));
  b4.receive(reply("RES",c.id,"DONE|NONE"),30001);assert(b4.view(30001).report.results[0].result==Result::UNKNOWN);
}
void stopIndependentAndBounded() {
  Harness h;Bridge b(Harness::send,&h);
  auto cap=command(1);b.offer(cap,0);b.tick(0);b.receive(reply("ACK",cap.id,"ACCEPTED"),1);
  auto call=command(2,Op::CALL,2);b.offer(call,2);b.tick(2);
  auto stop=command(3,Op::STOP,2);b.offer(stop,3);b.tick(3);
  assert(decoded(h.sent[h.count-1]).op==Op::STOP);
  b.tick(302);unsigned calls=0;for(unsigned i=0;i<h.count;++i) calls+=decoded(h.sent[i]).op==Op::CALL;assert(calls==1);
  assert(b.view(302).report.resultCount==0); // CAP result remains pending; STOP was not blocked.
  Harness h2;Bridge b2(Harness::send,&h2);b2.offer(command(1,Op::CALL),0);b2.offer(command(2,Op::STOP),0);b2.tick(0);
  assert(h2.count==1&&decoded(h2.sent[0]).op==Op::STOP);
  assert(!strcmp(b2.view(0).report.results[0].reason,"SUPERSEDED"));
  Harness h3;Bridge b3(Harness::send,&h3);
  for(unsigned i=1;i<=kCommandSlots;++i) assert(b3.offer(command(i),0));
  assert(b3.view(0).freeSlots==0&&!b3.offer(command(20),0));
}
void statusReturnsAndPartialAcks() {
  Harness h;Bridge b(Harness::send,&h);assert(!b.view(0).report.hasStatus);
  b.receive(stat(1000,id(50)),10);assert(b.view(3010).report.hasStatus&&!b.view(3011).report.hasStatus);
  assert(b.view(3011).report.returnCount==1&&h.count==0);
  NetEvent e;e.kind=EventKind::Reported;e.ack.returnCount=1;e.ack.returns[0].card=1;e.ack.returns[0].cap=id(50);
  b.network(e,3012);b.receive(stat(1100,id(50)),3013);assert(b.view(3013).report.returnCount==0&&h.count==0);
  b.receive(stat(1200,id(51)),3014);assert(b.view(3014).report.returns[0].cap==id(51));
  b.receive(stat(1300),3015);assert(b.view(3015).report.returns[0].cap==id(51));
  auto c=command(1,Op::CAP,1,4000);b.offer(c,4000);b.tick(4000);b.receive(reply("ACK",c.id,"DUPLICATE"),4001);
  b.receive(stat(20),4002);assert(!strcmp(b.view(4002).report.results[0].reason,"MCU_RESET"));
  auto c2=command(2,Op::CALL,2,4003);b.offer(c2,4003);b.tick(4003);b.receive(reply("RES",c2.id,"DONE|NONE"),4004);
  assert(b.view(4004).report.resultCount==2);
  e=NetEvent{};e.kind=EventKind::Reported;e.ack.resultCount=1;e.ack.results[0]=c.id;b.network(e,4005);
  assert(b.view(4005).report.resultCount==1&&b.view(4005).report.results[0].id==c2.id);
  e.ack.resultCount=0;e.ack.rejectedCount=1;e.ack.rejected[0].id=c2.id;strcpy(e.ack.rejected[0].reason,"FINAL_MISMATCH");b.network(e,4006);
  assert(b.view(4006).report.resultCount==0&&b.view(4006).freeSlots==kCommandSlots);
  b.receive(reply("RES",c.id,"DONE|NONE"),4007);assert(b.view(4007).report.resultCount==0);
}
void pickupReports() {
  Harness h;Bridge b(Harness::send,&h);StaticJsonDocument<8192> doc;
  auto cap=command(61);assert(b.offer(cap,0));b.tick(0);
  b.receive(reply("RES",cap.id,"DONE|NONE"),1000);
  for(unsigned mask=0;mask<=3;++mask) {
    uint32_t now=40000+mask*4000;
    b.receive(stat(now,id(50),id(61),id(62),uint8_t(mask)),now);
    Report sent=b.view(now).report;
    assert(sent.hasStatus&&sent.status.taken==mask&&sent.results[0].result==Result::DONE&&h.count==1);
    encodeReport(doc,sent,now+3000);
    assert(doc.size()==3&&doc["p_status"]["cards"].size()==2);
    for(unsigned i=0;i<2;++i) {
      JsonObjectConst card=doc["p_status"]["cards"][i];
      assert(card.size()==8&&card.containsKey("picked_up_cap_id")&&card["card_id"].as<unsigned>()==i+1);
      if(mask&(1u<<i)) {
        const char* picked=card["picked_up_cap_id"];Uuid parsed;
        assert(parseUuid(picked,parsed)&&parsed==id(61+i));
        char canonical[37];formatUuid(id(61+i),canonical);assert(!strcmp(picked,canonical));
      } else assert(card["picked_up_cap_id"].isNull());
    }
    encodeReport(doc,sent,now+3001);
    assert(doc["p_status"].isNull()&&doc["p_results"].size()==1&&doc["p_returns"].size()==1);
    assert(!b.view(now+3001).report.hasStatus&&h.count==1);
  }
  // A new CAP with no observed removal must not inherit an earlier pickup UUID.
  b.receive(stat(60000,Uuid{},id(63),id(64)),60000);
  encodeReport(doc,b.view(60000).report,60000);
  for(unsigned i=0;i<2;++i) assert(doc["p_status"]["cards"][i]["picked_up_cap_id"].isNull());
  assert(h.count==1); // Status reporting never generates a UART pickup/return ACK.
}
void rpcContracts() {
  StaticJsonDocument<8192> doc;CloudCommand c;bool has=false;
  const char* fetch="{\"code\":\"OK\",\"server_time\":\"2026-11-19T00:00:00+00:00\",\"command\":{\"command_id\":\"10000000-0000-0000-0000-000000000001\",\"command_order\":\"9223372036854775807\",\"card_id\":1,\"op\":\"CAP\",\"remaining_ms\":10000}}";
  assert(!deserializeJson(doc,fetch));assert(parseFetch(doc.as<JsonVariantConst>(),c,has,100,600)&&has&&c.remaining==9500&&c.order==uint64_t(INT64_MAX));
  doc["command"]["command_order"]=9007199254740993ULL;assert(!parseFetch(doc.as<JsonVariantConst>(),c,has,0,0));
  doc["command"]["command_order"]="9223372036854775808";assert(!parseFetch(doc.as<JsonVariantConst>(),c,has,0,0));
  doc["command"]["command_order"]="1";doc["command"]["op"]="CAP_THE";assert(!parseFetch(doc.as<JsonVariantConst>(),c,has,0,0));
  assert(!deserializeJson(doc,fetch));assert(parseFetch(doc.as<JsonVariantConst>(),c,has,0,11000)&&c.remaining==0);
  doc["command"]["remaining_ms"]=true;assert(!parseFetch(doc.as<JsonVariantConst>(),c,has,0,0));
  assert(!deserializeJson(doc,"{\"code\":\"EMPTY\",\"server_time\":\"2026-11-19T00:00:00Z\",\"command\":null}"));
  assert(parseFetch(doc.as<JsonVariantConst>(),c,has,0,0)&&!has);
  Report sent;sent.resultCount=2;sent.results[0].id=id(1);sent.results[1].id=id(2);
  sent.results[0].result=Result::UNKNOWN;strcpy(sent.results[0].reason,"MCU_RESET");
  sent.returnCount=1;sent.returns[0].card=1;sent.returns[0].cap=id(50);
  sent.hasStatus=true;sent.statusAt=0;sent.status=stat(10).status;
  encodeReport(doc,sent,3000);assert(doc.size()==3&&!doc.containsKey("p_request")&&doc["p_status"]["cards"].size()==2);
  assert(!strcmp(doc["p_status"]["cards"][1]["alarm"].as<const char*>(),"UNKNOWN"));
  assert(doc["p_status"]["cards"][0]["fault"].isNull());
  for(unsigned i=0;i<2;++i) assert(doc["p_status"]["cards"][i].containsKey("picked_up_cap_id")&&doc["p_status"]["cards"][i]["picked_up_cap_id"].isNull());
  encodeReport(doc,sent,3001);assert(doc["p_status"].isNull()&&doc["p_results"].size()==2&&doc["p_returns"].size()==1);
  const char* ack="{\"code\":\"OK\",\"server_time\":\"2026-11-19T00:00:00Z\",\"results_ack\":[\"10000000-0000-0000-0000-000000000001\"],\"returns_ack\":[{\"card_id\":1,\"returned_cap_id\":\"10000000-0000-0000-0000-000000000032\",\"code\":\"STALE\"}],\"rejected_results\":[{\"command_id\":\"10000000-0000-0000-0000-000000000002\",\"reason\":\"FINAL_MISMATCH\"}]}";
  assert(!deserializeJson(doc,ack));ReportAck parsed;assert(parseReportAck(doc.as<JsonVariantConst>(),sent,parsed));
  assert(parsed.resultCount==1&&parsed.rejectedCount==1&&parsed.returnCount==1);
  doc["results_ack"][0]="10000000-0000-0000-0000-000000000002";assert(!parseReportAck(doc.as<JsonVariantConst>(),sent,parsed));
  assert(!deserializeJson(doc,ack));doc["returns_ack"][0]["returned_cap_id"]="10000000-0000-0000-0000-000000000033";assert(!parseReportAck(doc.as<JsonVariantConst>(),sent,parsed));
  assert(!deserializeJson(doc,"{\"code\":\"OK\",\"server_time\":\"2026-11-19T00:00:00Z\",\"results_ack\":[],\"returns_ack\":[],\"rejected_results\":[]}"));
  assert(parseReportAck(doc.as<JsonVariantConst>(),sent,parsed)&&parsed.resultCount==0);
  assert(!deserializeJson(doc,"[{\"command_id\":\"10000000-0000-0000-0000-000000000001\"}]"));
  Receipt restarted[4];uint8_t count;assert(parseSent(doc.as<JsonVariantConst>(),restarted,count)&&count==1);
  assert(restarted[0].result==Result::UNKNOWN&&!strcmp(restarted[0].reason,"ESP_RESTART"));
  doc[0]["status"]="SENT";assert(!parseSent(doc.as<JsonVariantConst>(),restarted,count));
}
void delayedRequestFreshness() {
  StaticJsonDocument<8192> doc,parsed;char body[2048];
  Report sent;sent.hasStatus=true;sent.statusAt=100;sent.status=stat(100).status;
  sent.resultCount=1;sent.results[0].id=id(7);sent.results[0].result=Result::DONE;strcpy(sent.results[0].reason,"NONE");
  sent.returnCount=1;sent.returns[0].card=1;sent.returns[0].cap=id(50);
  encodeReport(doc,sent,100);
  assert(encodeRequest(doc,body,sizeof(body),true,100,12100));
  assert(!deserializeJson(parsed,static_cast<const char*>(body)));
  assert(parsed["p_status"].isNull());
  Uuid receipt,returned;
  assert(parseUuid(parsed["p_results"][0]["command_id"],receipt)&&receipt==id(7));
  assert(!strcmp(parsed["p_results"][0]["status"].as<const char*>(),"DONE"));
  assert(parseUuid(parsed["p_returns"][0]["returned_cap_id"],returned)&&returned==id(50));
  encodeReport(doc,sent,100);assert(encodeRequest(doc,body,sizeof(body),true,100,3100));
  assert(!deserializeJson(parsed,static_cast<const char*>(body)));assert(!parsed["p_status"].isNull());
  assert(encodeRequest(doc,body,sizeof(body),true,100,3101));
  assert(!deserializeJson(parsed,static_cast<const char*>(body)));assert(parsed["p_status"].isNull());
  sent.statusAt=UINT32_MAX-100;encodeReport(doc,sent,sent.statusAt);
  assert(encodeRequest(doc,body,sizeof(body),true,sent.statusAt,2900));
  assert(!deserializeJson(parsed,static_cast<const char*>(body)));assert(parsed["p_status"].isNull());
  encodeReport(doc,sent,sent.statusAt);assert(!encodeRequest(doc,body,16,true,sent.statusAt,sent.statusAt));
}
}
int main() {
  wireEdges();retriesExpiryAndTimeout();stopIndependentAndBounded();statusReturnsAndPartialAcks();pickupReports();rpcContracts();delayedRequestFreshness();
  puts("ESP ASCII2 bridge/RPC consumer edges: PASS");return 0;
}
