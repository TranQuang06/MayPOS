#pragma once
#include <ArduinoJson.h>
#include "dock_bridge.h"

namespace dock {
inline bool text(JsonVariantConst v,const char*& out,size_t max) {
  if(!v.is<const char*>()) return false;out=v.as<const char*>();return out&&strlen(out)<=max;
}
inline bool uintValue(JsonVariantConst v,uint32_t& out) {
  if(v.is<bool>()||!v.is<uint32_t>()) return false;out=v.as<uint32_t>();return true;
}
inline bool idValue(JsonVariantConst v,Uuid& out) { const char* s=nullptr;return text(v,s,36)&&parseUuid(s,out); }
inline bool keys(JsonObjectConst o,const char* const* names,size_t count) {
  if(o.isNull()||o.size()!=count) return false;
  for(JsonPairConst p:o) { bool found=false;for(size_t i=0;i<count;++i) found|=!strcmp(p.key().c_str(),names[i]);if(!found) return false; }return true;
}
inline bool serverTime(JsonVariantConst value) {
  const char* s=nullptr;if(!text(value,s,40)) return false;size_t n=strlen(s);
  if(n<20||s[4]!='-'||s[7]!='-'||s[10]!='T'||s[13]!=':'||s[16]!=':') return false;
  for(unsigned i=0;i<19;++i) if(i!=4&&i!=7&&i!=10&&i!=13&&i!=16&&(s[i]<'0'||s[i]>'9')) return false;
  size_t p=19;if(s[p]=='.') { ++p;size_t begin=p;while(s[p]>='0'&&s[p]<='9') ++p;if(p==begin) return false; }
  return !strcmp(s+p,"Z")||!strcmp(s+p,"+00:00");
}
inline void setId(JsonObject object,const char* name,const Uuid& id) { char s[37];formatUuid(id,s);object[name]=s; }
inline bool parseFetch(JsonVariantConst root,CloudCommand& out,bool& hasCommand,uint32_t started,uint32_t now) {
  static const char* const envelope[]={"code","server_time","command"};
  JsonObjectConst o=root.as<JsonObjectConst>();const char* code=nullptr;
  if(!keys(o,envelope,3)||!text(o["code"],code,8)||!serverTime(o["server_time"])) return false;
  if(!strcmp(code,"EMPTY")) { if(!o["command"].isNull()) return false;hasCommand=false;return true; }
  if(strcmp(code,"OK")) return false;
  static const char* const fields[]={"command_id","command_order","card_id","op","remaining_ms"};
  JsonObjectConst c=o["command"].as<JsonObjectConst>();CloudCommand command;uint32_t card,remaining;const char *order=nullptr,*op=nullptr;
  if(!keys(c,fields,5)||!idValue(c["command_id"],command.id)||!text(c["command_order"],order,19)||
     !decimal(order,INT64_MAX,command.order,true)||!uintValue(c["card_id"],card)||card<1||card>2||
     !text(c["op"],op,4)||(command.op=parseOp(op))==Op::None||!uintValue(c["remaining_ms"],remaining)||remaining>10000) return false;
  command.card=uint8_t(card);command.receivedAt=now;uint32_t elapsed=uint32_t(now-started);
  command.remaining=remaining>elapsed?remaining-elapsed:0;out=command;hasCommand=true;return true;
}
inline bool parseSent(JsonVariantConst root,Receipt out[4],uint8_t& count) {
  JsonArrayConst rows=root.as<JsonArrayConst>();if(rows.isNull()||rows.size()>4) return false;
  static const char* const fields[]={"command_id"};count=0;
  for(JsonObjectConst row:rows) {
    Receipt receipt;if(!keys(row,fields,1)||!idValue(row["command_id"],receipt.id)) return false;
    for(unsigned i=0;i<count;++i) if(out[i].id==receipt.id) return false;
    receipt.result=Result::UNKNOWN;strcpy(receipt.reason,"ESP_RESTART");out[count++]=receipt;
  }return true;
}
inline void encodeReport(JsonDocument& doc,const Report& report,uint32_t now) {
  doc.clear();JsonObject p=doc.to<JsonObject>();
  p["p_status"]=nullptr;
  if(report.hasStatus&&uint32_t(now-report.statusAt)<=3000) {
    JsonArray cards=p.createNestedObject("p_status").createNestedArray("cards");
    for(unsigned i=0;i<2;++i) {
      const auto& s=report.status;uint8_t bit=uint8_t(1u<<i);JsonObject c=cards.createNestedObject();
      c["card_id"]=i+1;c["present"]=(s.present&bit)?"PRESENT":"ABSENT";c["rf_online"]=bool(s.rf&bit);
      c["alarm"]=!(s.rf&bit)?"UNKNOWN":(s.alarm&bit)?"ON":"OFF";c["servo_busy"]=s.servo==i+1;
      c["servo_calibrated"]=bool(s.calibrated&bit);c["fault"]=nullptr;
      if(strcmp(s.faults[i],"NONE")) c["fault"]=s.faults[i];
      c["picked_up_cap_id"]=nullptr;
      if(s.taken&bit) setId(c,"picked_up_cap_id",s.caps[i]);
    }
  }
  JsonArray results=p.createNestedArray("p_results");
  for(unsigned i=0;i<report.resultCount;++i) {
    const auto& r=report.results[i];JsonObject o=results.createNestedObject();setId(o,"command_id",r.id);
    o["status"]=resultName(r.result);o["reason"]=r.reason;
  }
  JsonArray returns=p.createNestedArray("p_returns");
  for(unsigned i=0;i<report.returnCount;++i) { JsonObject o=returns.createNestedObject();o["card_id"]=report.returns[i].card;setId(o,"returned_cap_id",report.returns[i].cap); }
}
// Called after connecting: TLS setup must not turn an old snapshot into fresh data.
inline size_t encodeRequest(JsonDocument& doc,char* body,size_t capacity,bool hasStatus,uint32_t statusAt,uint32_t now) {
  if(!body||!capacity||doc.overflowed()) return 0;
  if(hasStatus&&uint32_t(now-statusAt)>3000) doc["p_status"]=nullptr;
  if(doc.overflowed()||measureJson(doc)>=capacity) return 0;
  return serializeJson(doc,body,capacity);
}
inline bool parseReportAck(JsonVariantConst root,const Report& sent,ReportAck& out) {
  static const char* const envelope[]={"code","server_time","results_ack","returns_ack","rejected_results"};
  JsonObjectConst o=root.as<JsonObjectConst>();const char* code=nullptr;
  if(!keys(o,envelope,5)||!text(o["code"],code,8)||strcmp(code,"OK")||!serverTime(o["server_time"])) return false;
  JsonArrayConst results=o["results_ack"].as<JsonArrayConst>(),returns=o["returns_ack"].as<JsonArrayConst>(),rejected=o["rejected_results"].as<JsonArrayConst>();
  if(results.isNull()||returns.isNull()||rejected.isNull()||results.size()+rejected.size()>4||returns.size()>2) return false;
  ReportAck ack;
  auto known=[&](const Uuid& id) { for(unsigned i=0;i<sent.resultCount;++i) if(sent.results[i].id==id) return true;return false; };
  auto unique=[&](const Uuid& id) { for(unsigned i=0;i<ack.resultCount;++i) if(ack.results[i]==id) return false;for(unsigned i=0;i<ack.rejectedCount;++i) if(ack.rejected[i].id==id) return false;return true; };
  for(JsonVariantConst v:results) { Uuid id;if(!idValue(v,id)||!known(id)||!unique(id)) return false;ack.results[ack.resultCount++]=id; }
  static const char* const rejectedFields[]={"command_id","reason"};
  for(JsonObjectConst r:rejected) {
    RejectedReceipt item;const char* reason=nullptr;
    if(!keys(r,rejectedFields,2)||!idValue(r["command_id"],item.id)||!known(item.id)||!unique(item.id)||!text(r["reason"],reason,64)||!token(reason,64)) return false;
    strcpy(item.reason,reason);ack.rejected[ack.rejectedCount++]=item;
  }
  static const char* const returnFields[]={"card_id","returned_cap_id","code"};
  for(JsonObjectConst r:returns) {
    ReturnReceipt item;uint32_t card;const char* applied=nullptr;
    if(!keys(r,returnFields,3)||!uintValue(r["card_id"],card)||card<1||card>2||!idValue(r["returned_cap_id"],item.cap)||
       !text(r["code"],applied,8)||(strcmp(applied,"APPLIED")&&strcmp(applied,"STALE"))) return false;
    item.card=uint8_t(card);bool found=false;
    for(unsigned i=0;i<sent.returnCount;++i) found|=sent.returns[i].card==item.card&&sent.returns[i].cap==item.cap;
    for(unsigned i=0;i<ack.returnCount;++i) if(ack.returns[i].card==item.card) return false;
    if(!found) return false;ack.returns[ack.returnCount++]=item;
  }
  out=ack;return true;
}
} // namespace dock
