#include "dock_bridge.h"

namespace dock {
void Bridge::finish(Slot& s,Result result,const char* reason) {
  if(s.final) return;
  s.final=true;s.receipt.id=s.command.id;s.receipt.result=result;
  strncpy(s.receipt.reason,reason,sizeof(s.receipt.reason)-1);++revision_;
}
bool Bridge::offer(const CloudCommand& c,uint32_t now) {
  if(c.id.zero()||!c.order||c.order>uint64_t(INT64_MAX)||c.card<1||c.card>2||c.op==Op::None||c.remaining>10000) return false;
  for(auto& s:slots_) if(s.used&&s.command.id==c.id) {
    // Never renew an existing deadline or restart an exhausted retry budget.
    acceptedCommand_=c.id;return s.command.order==c.order&&s.command.card==c.card&&s.command.op==c.op;
  }
  Slot* slot=nullptr;
  for(auto& s:slots_) if(!s.used) { slot=&s;break; }
  if(!slot) return false;
  *slot=Slot{};slot->used=true;slot->command=c;
  slot->frame=encodeCommand(c.id,c.order,c.card,c.op);acceptedCommand_=c.id;++revision_;
  if(c.op==Op::STOP) {
    for(auto& s:slots_) if(s.used&&!s.final&&s.command.card==c.card&&s.command.op==Op::CALL&&s.command.order<c.order) {
      s.cancelRetry=true;
      if(!s.tries) finish(s,Result::FAILED,"SUPERSEDED");
    }
  }
  if(uint32_t(now-c.receivedAt)>=c.remaining) finish(*slot,Result::FAILED,"EXPIRED");
  return true;
}
void Bridge::network(const NetEvent& event,uint32_t now) {
  if(event.kind==EventKind::Fetched) { offer(event.command,now);return; }
  const auto& ack=event.ack;
  for(auto& s:slots_) if(s.used&&s.final) {
    bool retired=false;
    for(unsigned i=0;i<ack.resultCount;++i) retired|=s.command.id==ack.results[i];
    for(unsigned i=0;i<ack.rejectedCount;++i) retired|=s.command.id==ack.rejected[i].id;
    if(retired) { s=Slot{};++revision_; }
  }
  for(unsigned i=0;i<ack.returnCount;++i) {
    const auto& r=ack.returns[i];
    if(r.card>=1&&r.card<=2) {
      acknowledgedReturns_[r.card-1]=r.cap;
      if(pendingReturns_[r.card-1]==r.cap) pendingReturns_[r.card-1]=Uuid{};
    }
  }
  ++revision_;
}
void Bridge::receive(const Frame& frame,uint32_t now) {
  if(frame.kind==Kind::Status) {
    if(haveStatus_&&frame.status.uptime<status_.uptime&&uint32_t(frame.status.uptime-status_.uptime)>INT32_MAX) {
      for(auto& s:slots_) if(s.used&&!s.final&&s.tries) finish(s,Result::UNKNOWN,"MCU_RESET");
    }
    status_=frame.status;statusAt_=now;haveStatus_=true;++revision_;
    for(unsigned i=0;i<2;++i) if(!status_.returned[i].zero()&&status_.returned[i]!=acknowledgedReturns_[i]) pendingReturns_[i]=status_.returned[i];
    return;
  }
  for(auto& s:slots_) if(s.used&&!s.final&&s.tries&&s.command.id==frame.id) {
    if(uint32_t(now-s.started)>=kResultTimeoutMs) { finish(s,Result::UNKNOWN,"RESULT_TIMEOUT");return; }
    if(frame.kind==Kind::Ack) {
      // REJECTED has a final RES with its specific reason; do not invent one.
      s.acked=true;
    } else if(frame.kind==Kind::Result) finish(s,frame.result,frame.reason);
    return;
  }
}
void Bridge::fault(uint32_t) {
  haveStatus_=false;
  for(auto& s:slots_) if(s.used&&!s.final&&s.tries) finish(s,Result::UNKNOWN,"UART_TIMEOUT");
  ++revision_;
}
void Bridge::tick(uint32_t now) {
  for(unsigned priority=0;priority<2;++priority) {
    for(auto& s:slots_) {
      if(!s.used||s.final||(s.command.op==Op::STOP)!=(priority==0)) continue;
      if(s.tries&&uint32_t(now-s.started)>=kResultTimeoutMs) { finish(s,Result::UNKNOWN,"RESULT_TIMEOUT");continue; }
      if(s.acked||s.cancelRetry) continue;
      if(s.tries&&uint32_t(now-s.last)<300) continue;
      if(uint32_t(now-s.command.receivedAt)>=s.command.remaining) {
        finish(s,s.tries?Result::UNKNOWN:Result::FAILED,"EXPIRED");continue;
      }
      if(s.tries==3) { finish(s,Result::UNKNOWN,"UART_TIMEOUT");continue; }
      if(!s.tries) s.started=now;
      ++s.tries;s.last=now;
      if(!send_(context_,s.frame)) finish(s,Result::UNKNOWN,"UART_TIMEOUT");
    }
  }
}
View Bridge::view(uint32_t now) const {
  View v;v.revision=revision_;v.acceptedCommand=acceptedCommand_;auto& r=v.report;
  r.hasStatus=haveStatus_&&uint32_t(now-statusAt_)<=3000;r.statusAt=statusAt_;
  if(r.hasStatus) r.status=status_;
  for(const auto& s:slots_) {
    if(s.used) --v.freeSlots;
    if(s.used&&s.final&&r.resultCount<4) r.results[r.resultCount++]=s.receipt;
  }
  // Return edges remain reportable after UART silence; only status freshness expires.
  for(unsigned i=0;i<2;++i) if(!pendingReturns_[i].zero()) {
    auto& item=r.returns[r.returnCount++];item.card=uint8_t(i+1);item.cap=pendingReturns_[i];
  }
  return v;
}
} // namespace dock
