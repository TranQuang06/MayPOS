#pragma once
#include "dock_wire.h"

namespace dock {
constexpr uint32_t kResultTimeoutMs=30000;
constexpr unsigned kCommandSlots=8;
struct CloudCommand {
  Uuid id;uint64_t order=0;uint32_t remaining=0,receivedAt=0;
  uint8_t card=0;Op op=Op::None;
};
struct Receipt { Uuid id;Result result=Result::None;char reason[33]{}; };
struct ReturnReceipt { Uuid cap;uint8_t card=0; };
struct Report {
  Receipt results[4];ReturnReceipt returns[2];
  uint8_t resultCount=0,returnCount=0;
  Status status;uint32_t statusAt=0;bool hasStatus=false;
};
struct RejectedReceipt { Uuid id;char reason[65]{}; };
struct ReportAck {
  Uuid results[4];ReturnReceipt returns[2];RejectedReceipt rejected[4];
  uint8_t resultCount=0,returnCount=0,rejectedCount=0;
};
struct View { Report report;Uuid acceptedCommand;uint8_t freeSlots=kCommandSlots;uint32_t revision=0; };
enum class EventKind : uint8_t { Fetched,Reported };
struct NetEvent { EventKind kind=EventKind::Fetched;CloudCommand command;ReportAck ack; };
using SendFrame=bool (*)(void*,const Frame&);
// UART worker owns all mutable state. Network worker passes bounded copies.
class Bridge {
 public:
  Bridge(SendFrame send,void* context):send_(send),context_(context) {}
  bool offer(const CloudCommand& command,uint32_t now);
  void network(const NetEvent& event,uint32_t now);
  void receive(const Frame& frame,uint32_t now);
  void tick(uint32_t now);
  void fault(uint32_t now);
  View view(uint32_t now) const;
 private:
  struct Slot {
    CloudCommand command;Frame frame;Receipt receipt;
    uint32_t started=0,last=0;uint8_t tries=0;
    bool used=false,final=false,acked=false,cancelRetry=false;
  };
  SendFrame send_;void* context_;Slot slots_[kCommandSlots];
  Status status_;uint32_t statusAt_=0,revision_=0;bool haveStatus_=false;
  Uuid acknowledgedReturns_[2];
  Uuid acceptedCommand_;
  Uuid pendingReturns_[2];
  void finish(Slot& slot,Result result,const char* reason);
};
} // namespace dock
