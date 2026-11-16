#include "PaymentCore.h"
#include "DeviceIdentity.h"
#include <assert.h>
#include <stdio.h>
#include <string>
using namespace receipt;

static Transaction transaction(const char* id, int64_t amount, const char* date, const char* bank="000123") {
    Transaction t; assert(copy(t.id,id)); assert(copy(t.account,bank)); assert(copy(t.date,date));
    t.amount=amount; assert(parseIso(date,t.epoch)); return t;
}
int main() {
    const char probe[]="POS_IDENTIFY 0123456789abcdef0123456789abcdef";
    assert(discoveryNonce(probe,sizeof(probe)-1));
    for (size_t length=0;length<sizeof(probe)-1;++length) assert(!discoveryNonce(probe,length));
    for (const char* invalid : {
            "POS_IDENTIFY 0123456789abcdef0123456789abcdeF",
            "POS_IDENTIFY 0123456789abcdef0123456789abcdef ",
            "POS_IDENTIFY 0123456789abcdef0123456789abcdef\r",
            "POS_IDENTIFY 0123456789abcdef0123456789abcdef extra",
            "POS_IDENTIFY  0123456789abcdef0123456789abcdef"}) {
        assert(!discoveryNonce(invalid,strlen(invalid)));
    }
    char hiddenSuffix[sizeof(probe)+2];
    memcpy(hiddenSuffix,probe,sizeof(probe)); hiddenSuffix[sizeof(probe)]='x';
    assert(!discoveryNonce(hiddenSuffix,sizeof(probe)+1));
    char embedded[sizeof(probe)]; memcpy(embedded,probe,sizeof(probe)); embedded[20]=0;
    assert(!discoveryNonce(embedded,sizeof(embedded)-1));
    uint8_t mac[6]={0x00,0x1a,0xb2,0x03,0xfe,0xff}; char deviceId[13];
    deviceMacId(mac,deviceId); assert(!strcmp(deviceId,"001AB203FEFF"));

    LineFramer lines;
    assert(lines.push('x')==LineFramer::Result::More);
    assert(lines.push('\n')==LineFramer::Result::Frame);
    assert(!strcmp(lines.data(),"x"));
    for (unsigned i=0;i<4095;++i) assert(lines.push('a')==LineFramer::Result::More);
    assert(lines.push('\n')==LineFramer::Result::Frame);
    for (unsigned i=0;i<5000;++i) assert(lines.push('a')==LineFramer::Result::More);
    assert(lines.push('\n')==LineFramer::Result::Oversize);
    assert(lines.push('{')==LineFramer::Result::More);
    assert(lines.push('}')==LineFramer::Result::More);
    assert(lines.push('\n')==LineFramer::Result::Frame);
    assert(!strcmp(lines.data(),"{}"));

    int64_t utc=0, vn=0;
    assert(parseIso("2026-11-04T10:00:00Z",utc));
    assert(parseIso("2026-11-04T17:00:00+07:00",vn) && vn==utc);
    assert(!parseIso("2026-11-04 17:00:00",vn));
    assert(!parseIso("2026-02-29T10:00:00Z",vn));
    assert(!parseIso("2026-11-04T24:00:00Z",vn));
    assert(!parseIso("2026-11-04T10:00:00+14:01",vn));
    assert(parseIso("2024-02-29T10:00:00.250Z",vn));

    assert(validAccountNumber("000123") && !validAccountNumber("bank-a"));
    assert(!validAccountNumber("") && !validAccountNumber("12 3"));
    assert(validDecimalId("0009") && !validDecimalId("0") && !validDecimalId("-1"));
    char normalizedId[IdSize];
    assert(copyDecimalId(normalizedId,"0009") && !strcmp(normalizedId,"9"));
    assert(compareDecimalIds("9","10")<0);
    assert(compareDecimalIds("0010","10")==0);
    assert(compareDecimalIds("18446744073709551616","9999999999999999999")>0);
    int64_t money=-1;
    assert(parseWholeVnd("100000.00",money) && money==100000);
    assert(parseWholeVnd("000000.000",money) && money==0);
    assert(parseWholeVnd("999999999999.00",money) && money==MaxMoney);
    for (const char* invalid : {"1000000000000","999999999999.01","1.5","-1","1e3","1.",".00","1.00x",""}) {
        money=77; assert(!parseWholeVnd(invalid,money) && money==77);
    }
    char normalizedDate[40];
    assert(parseVietnamDate("2026-11-04 17:00:00",vn,normalizedDate) && vn==utc);
    assert(!strcmp(normalizedDate,"2026-11-04T10:00:00Z"));
    assert(parseVietnamDate("2024-03-01 00:00:00",vn,normalizedDate));
    assert(!strcmp(normalizedDate,"2024-02-29T17:00:00Z"));
    assert(parseVietnamDate("2026-01-01 00:00:00",vn,normalizedDate));
    assert(!strcmp(normalizedDate,"2025-12-31T17:00:00Z"));
    assert(!parseVietnamDate("2026-02-29 10:00:00",vn,normalizedDate));
    assert(!parseVietnamDate("2026-11-04T17:00:00",vn,normalizedDate));
    assert(!saturatedWindow(BatchLimit-1) && saturatedWindow(BatchLimit));
    assert(earlier(transaction("9",1,"2026-11-04T10:00:20Z"),
                   transaction("10",1,"2026-11-04T10:00:00Z")));

    PaymentCore p;
    assert(p.begin("session-a","000123",100000));
    Transaction baseline=transaction("102",200000,"2026-11-04T10:00:01Z");
    assert(p.baseline(baseline.id));
    p.ready(utc+1,"2026-11-04T10:00:01Z");
    assert(!p.eligible(baseline));
    assert(!p.eligible(transaction("101",200000,"2026-11-04T10:00:00Z")));
    assert(!p.eligible(transaction("999",200000,"2026-11-04T10:00:02Z","000999")));
    // A newer timestamp can never rematch an ID predating the opening baseline.
    assert(!p.eligible(transaction("99",200000,"2026-11-04T10:00:02Z")));
    PaymentCore coarse;
    assert(coarse.begin("coarse-date","000123",100000) && coarse.baseline("102"));
    coarse.ready(utc+15,"2026-11-04T10:00:15Z");
    auto rounded=transaction("107",200000,"2026-11-04T10:00:00Z");
    Event* accepted=coarse.add(rounded,"rounded-bank-date");
    assert(accepted && !strcmp(accepted->session,"coarse-date") && coarse.sufficient);
    auto small=transaction("103",60000,"2026-11-04T10:00:02Z");
    Event* e=p.add(small,"event-small"); assert(e && p.received && !p.sufficient);
    assert(p.state==State::Insufficient && !p.closeIfEmpty());
    assert(p.acknowledge("event-small",small.id,"session-a",Ack::Insufficient));
    auto small2=transaction("104",60000,"2026-11-04T10:00:03Z");
    assert(p.add(small2,"event-small-2") && !p.sufficient); // no summing
    assert(!p.acknowledge("event-small",small.id,"session-a",Ack::Reserved));
    auto enough=transaction("105",100001,"2026-11-04T10:00:04Z");
    assert(p.add(enough,"event-enough") && p.sufficient);
    const size_t count=p.eventCount;
    assert(p.add(enough,"different-message-id") && p.eventCount==count);
    assert(!p.acknowledge("event-enough",enough.id,"session-a",Ack::Committed));
    assert(p.acknowledge("event-enough",enough.id,"session-a",Ack::Reserved));
    assert(p.state==State::Reserved && !p.closeIfEmpty());
    assert(!p.acknowledge("event-enough",enough.id,"session-a",Ack::Ignored));
    auto extra=transaction("106",150000,"2026-11-04T10:00:05Z");
    assert(p.add(extra,"event-extra"));
    assert(!p.acknowledge("event-extra",extra.id,"session-a",Ack::Reserved));
    assert(p.acknowledge("event-enough",enough.id,"session-a",Ack::Committed));
    assert(!p.active());
    assert(p.acknowledge("event-enough",enough.id,"session-a",Ack::Committed));
    assert(p.begin("session-b","000123",120000)); assert(p.baseline("107"));
    p.ready(utc+10,"2026-11-04T10:00:10Z");
    assert(p.acknowledge("event-enough",enough.id,"session-a",Ack::Committed));
    assert(p.state==State::Waiting && !strcmp(p.session,"session-b"));
    assert(p.closeIfEmpty());

    PaymentCore race;
    assert(race.begin("close-race","000123",100000)); assert(race.baseline("102")); race.ready(utc,"2026-11-04T10:00:00Z");
    race.state=State::Closing;
    assert(race.add(small,"race-event"));
    assert(!race.closeIfEmpty() && race.state==State::Insufficient);
    race.lose(); assert(!race.closeIfEmpty() && race.state==State::Lost);
    // A close is refused for new IDs even when bank time predates the UI wait.
    PaymentCore closingWindow;
    assert(closingWindow.begin("closing-window","000123",100000));
    assert(closingWindow.baseline("102"));
    closingWindow.ready(utc+15,"2026-11-04T10:00:15Z");
    closingWindow.state=State::Closing;
    assert(closingWindow.add(rounded,"new-id-during-close"));
    assert(!closingWindow.closeIfEmpty() && closingWindow.sufficient);

    assert(!race.eligible(enough));

    PaymentCore bounded;
    assert(bounded.begin("bounded","000123",100000)); assert(bounded.baseline("1")); bounded.ready(utc,"2026-11-04T10:00:00Z");
    for (size_t i=0;i<EventLimit;++i) {
        const std::string id=std::to_string(i+2);
        assert(bounded.add(transaction(id.c_str(),1,"2026-11-04T10:00:01Z"),id.c_str()));
    }
    assert(!bounded.add(enough,"overflow-event") && bounded.state==State::Lost);
    puts("PaymentCore smoke passed: framing/exact-v1-money/numeric-ids/Vietnam-date/baseline/coarse-date/no-sum/reserve/idempotent-commit/close-race/overflow");
}
