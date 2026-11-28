#pragma once
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

namespace dock {
constexpr size_t kFrameMax=256, kRingSize=512;
enum class Op : uint8_t { None, CAP, CALL, STOP };
enum class Result : uint8_t { None, DONE, FAILED, UNKNOWN };
enum class Kind : uint8_t { None, Command, Ack, Result, Status };
enum class Ack : uint8_t { None, ACCEPTED, DUPLICATE, REJECTED };
struct Uuid {
  uint8_t b[16]{};
  bool operator==(const Uuid& rhs) const { return !memcmp(b,rhs.b,16); }
  bool operator!=(const Uuid& rhs) const { return !(*this==rhs); }
  bool zero() const { static const Uuid z{};return *this==z; }
};
inline int hex(char c) { return c>='0'&&c<='9'?c-'0':c>='a'&&c<='f'?c-'a'+10:-1; }
inline bool parseUuid32(const char* s,Uuid& out,bool nullable=false) {
  if(!s) return false;
  if(nullable&&!strcmp(s,"0")) { out=Uuid{};return true; }
  if(strlen(s)!=32) return false;
  Uuid id;
  for(unsigned i=0;i<16;++i) {
    int a=hex(s[2*i]),b=hex(s[2*i+1]);if(a<0||b<0) return false;
    id.b[i]=uint8_t(a*16+b);
  }
  if(id.zero()) return false;out=id;return true;
}
inline bool parseUuid(const char* s,Uuid& out) {
  if(!s||strlen(s)!=36) return false;
  char compact[33];unsigned n=0;
  for(unsigned i=0;i<36;++i) {
    if(i==8||i==13||i==18||i==23) { if(s[i]!='-') return false; }
    else compact[n++]=s[i];
  }
  compact[n]=0;return parseUuid32(compact,out);
}
inline void formatUuid32(const Uuid& id,char out[33]) {
  static const char h[]="0123456789abcdef";
  for(unsigned i=0;i<16;++i) { out[2*i]=h[id.b[i]>>4];out[2*i+1]=h[id.b[i]&15]; }out[32]=0;
}
inline void formatUuid(const Uuid& id,char out[37]) {
  char compact[33];formatUuid32(id,compact);unsigned n=0;
  for(unsigned i=0;i<32;++i) { if(i==8||i==12||i==16||i==20) out[n++]='-';out[n++]=compact[i]; }out[n]=0;
}
inline bool decimal(const char* s,uint64_t max,uint64_t& out,bool positive=false) {
  if(!s||!*s||(s[0]=='0'&&s[1])) return false;
  uint64_t n=0;
  for(;*s;++s) {
    if(*s<'0'||*s>'9'||uint64_t(*s-'0')>max||n>(max-uint64_t(*s-'0'))/10) return false;
    n=n*10+uint64_t(*s-'0');
  }
  if(positive&&!n) return false;out=n;return true;
}
inline bool token(const char* s,size_t max=32) {
  if(!s||!*s||strlen(s)>max) return false;
  for(;*s;++s) if(!((*s>='A'&&*s<='Z')||(*s>='0'&&*s<='9')||*s=='_')) return false;
  return true;
}
inline const char* opName(Op op) { return op==Op::CAP?"CAP":op==Op::CALL?"CALL":op==Op::STOP?"STOP":""; }
inline Op parseOp(const char* s) { return !strcmp(s,"CAP")?Op::CAP:!strcmp(s,"CALL")?Op::CALL:!strcmp(s,"STOP")?Op::STOP:Op::None; }
inline const char* resultName(Result r) { return r==Result::DONE?"DONE":r==Result::FAILED?"FAILED":r==Result::UNKNOWN?"UNKNOWN":""; }
inline uint16_t crc16(const uint8_t* p,size_t length) {
  uint16_t crc=0xffff;
  while(length--) { crc^=uint16_t(*p++)<<8;for(unsigned i=0;i<8;++i) crc=uint16_t((crc<<1)^((crc&0x8000)?0x1021:0)); }return crc;
}
struct Status {
  uint32_t uptime=0;uint8_t present=0,rf=0,alarm=0,servo=0,calibrated=0,taken=0;
  char faults[2][33]{};Uuid caps[2],returned[2];
};
struct Frame {
  uint8_t bytes[kFrameMax]{};uint16_t size=0;
  Kind kind=Kind::None;Uuid id;uint64_t order=0;uint8_t card=0;
  Op op=Op::None;Ack ack=Ack::None;Result result=Result::None;
  char reason[33]{};Status status;
};
inline Frame encodeBody(const char* body) {
  Frame f;if(!body) return f;size_t n=strlen(body);
  if(!n||n+6>kFrameMax) return f;
  memcpy(f.bytes,body,n);
  char tail[7];snprintf(tail,sizeof(tail),"|%04X\n",unsigned(crc16(f.bytes,n)));
  memcpy(f.bytes+n,tail,6);f.size=uint16_t(n+6);return f;
}
inline Frame encodeCommand(const Uuid& id,uint64_t order,uint8_t card,Op op) {
  if(id.zero()||!order||order>uint64_t(INT64_MAX)||card<1||card>2||op==Op::None) return Frame{};
  char uuid[33],body[96];formatUuid32(id,uuid);
  snprintf(body,sizeof(body),"CMD|%s|%llu|%u|%s",uuid,static_cast<unsigned long long>(order),unsigned(card),opName(op));
  return encodeBody(body);
}
inline bool decodeLine(const uint8_t* bytes,size_t size,Frame& out) {
  if(!size||size>kFrameMax||bytes[size-1]!='\n') return false;
  size_t end=size-1;if(end&&bytes[end-1]=='\r') --end;
  if(end<6||bytes[end-5]!='|') return false;
  unsigned crc=0;
  for(size_t i=end-4;i<end;++i) {
    char c=char(bytes[i]);int x=c>='0'&&c<='9'?c-'0':c>='A'&&c<='F'?c-'A'+10:-1;
    if(x<0) return false;crc=crc*16+unsigned(x);
  }
  size_t bodySize=end-5;if(crc16(bytes,bodySize)!=crc) return false;
  char body[kFrameMax];memcpy(body,bytes,bodySize);body[bodySize]=0;
  char* fields[14];unsigned count=1;fields[0]=body;
  for(size_t i=0;i<bodySize;++i) {
    if(body[i]=='|') { if(count==14) return false;body[i]=0;fields[count++]=body+i+1; }
    else if(bytes[i]<33||bytes[i]>126) return false;
  }
  Frame f;uint64_t n;
  if(!strcmp(fields[0],"CMD")&&count==5) {
    f.kind=Kind::Command;
    if(!parseUuid32(fields[1],f.id)||!decimal(fields[2],INT64_MAX,f.order,true)||
       !decimal(fields[3],2,n,true)||(f.op=parseOp(fields[4]))==Op::None) return false;
    f.card=uint8_t(n);
  } else if(!strcmp(fields[0],"ACK")&&count==3) {
    f.kind=Kind::Ack;if(!parseUuid32(fields[1],f.id)) return false;
    f.ack=!strcmp(fields[2],"ACCEPTED")?Ack::ACCEPTED:!strcmp(fields[2],"DUPLICATE")?Ack::DUPLICATE:!strcmp(fields[2],"REJECTED")?Ack::REJECTED:Ack::None;
    if(f.ack==Ack::None) return false;
  } else if(!strcmp(fields[0],"RES")&&count==4) {
    f.kind=Kind::Result;if(!parseUuid32(fields[1],f.id)||!token(fields[3])) return false;
    f.result=!strcmp(fields[2],"DONE")?Result::DONE:!strcmp(fields[2],"FAILED")?Result::FAILED:!strcmp(fields[2],"UNKNOWN")?Result::UNKNOWN:Result::None;
    if(f.result==Result::None) return false;strcpy(f.reason,fields[3]);
  } else if(!strcmp(fields[0],"STAT")&&count==14) {
    f.kind=Kind::Status;
    if(!decimal(fields[1],UINT32_MAX,n)) return false;f.status.uptime=uint32_t(n);
    uint8_t* masks[]={&f.status.present,&f.status.rf,&f.status.alarm,&f.status.servo,&f.status.calibrated};
    for(unsigned i=0;i<5;++i) { if(!decimal(fields[2+i],i==3?2:3,n)) return false;*masks[i]=uint8_t(n); }
    if(!decimal(fields[13],3,n)) return false;f.status.taken=uint8_t(n);
    for(unsigned i=0;i<2;++i) {
      if(!token(fields[7+i])) return false;strcpy(f.status.faults[i],fields[7+i]);
      if(!parseUuid32(fields[9+i],f.status.caps[i],true)||!parseUuid32(fields[11+i],f.status.returned[i],true)) return false;
      if((f.status.taken&(1u<<i))&&f.status.caps[i].zero()) return false;
    }
  } else return false;
  memcpy(f.bytes,bytes,size);f.size=uint16_t(size);out=f;return true;
}
// Bounded RX ring; a cut/oversized/timed-out line is discarded through LF.
class Parser {
 public:
  bool push(uint8_t b,uint32_t now) {
    if(count_==kRingSize) { overflow_=true;reset();dropping_=true;return false; }
    ring_[(head_+count_)%kRingSize]=b;times_[(head_+count_)%kRingSize]=now;++count_;return true;
  }
  bool take(Frame& out,uint32_t now) {
    while(count_) {
      uint8_t b=ring_[head_];uint32_t at=times_[head_];head_=(head_+1)%kRingSize;--count_;
      if(length_&&uint32_t(at-started_)>=100) { length_=0;dropping_=true;bad_=true; }
      if(dropping_) { if(b=='\n') dropping_=false;continue; }
      if(!length_) started_=at;
      line_[length_++]=b;
      if(b=='\n') { size_t n=length_;length_=0;if(decodeLine(line_,n,out)) return true;bad_=true; }
      else if(length_==kFrameMax) { length_=0;dropping_=true;overflow_=true; }
    }
    if(length_&&uint32_t(now-started_)>=100) { length_=0;dropping_=true;bad_=true; }
    return false;
  }
  bool overflowed() { bool v=overflow_;overflow_=false;return v; }
  bool malformed() { bool v=bad_;bad_=false;return v; }
  void reset() { head_=count_=length_=0;dropping_=false; }
 private:
  uint8_t ring_[kRingSize]{},line_[kFrameMax]{};uint32_t times_[kRingSize]{},started_=0;
  size_t head_=0,count_=0,length_=0;bool dropping_=false,overflow_=false,bad_=false;
};
} // namespace dock
