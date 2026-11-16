#pragma once

#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <stdio.h>
#include <initializer_list>

namespace receipt {
constexpr size_t IdSize = 65;
constexpr size_t BatchLimit = 64;
constexpr size_t EventLimit = 32;
constexpr int64_t MaxMoney = 999999999999LL;

template <size_t N> bool copy(char (&out)[N], const char* in) {
    if (!in || strlen(in) >= N) return false;
    memcpy(out, in, strlen(in) + 1);
    return true;
}

inline bool validAccountNumber(const char* value) {
    if (!value || !value[0] || strlen(value) >= IdSize) return false;
    for (const char* p=value; *p; ++p) if (*p<'0' || *p>'9') return false;
    return true; // Deliberately retain leading zeroes.
}
inline const char* significantDigits(const char* value) {
    while (value[0]=='0' && value[1]) ++value;
    return value;
}
inline bool validDecimalId(const char* value) {
    return validAccountNumber(value) && strcmp(significantDigits(value),"0");
}
inline int compareDecimalIds(const char* a, const char* b) {
    a=significantDigits(a); b=significantDigits(b);
    const size_t an=strlen(a), bn=strlen(b);
    return an!=bn ? (an<bn ? -1 : 1) : strcmp(a,b);
}
inline bool copyDecimalId(char (&out)[IdSize], const char* value) {
    return validDecimalId(value) && copy(out,significantDigits(value));
}
// V1 uses decimal strings, often with ".00". Never round through double.
inline bool parseWholeVnd(const char* value, int64_t& amount) {
    if (!value || *value<'0' || *value>'9') return false;
    int64_t whole=0;
    const char* p=value;
    for (; *p>='0' && *p<='9'; ++p) {
        const int digit=*p-'0';
        if (whole>(MaxMoney-digit)/10) return false;
        whole=whole*10+digit;
    }
    if (*p=='.') {
        ++p;
        if (!*p) return false;
        for (; *p; ++p) if (*p!='0') return false;
    }
    if (*p) return false;
    amount=whole;
    return true;
}
inline bool saturatedWindow(size_t count) { return count>=BatchLimit; }

// 4096 bytes INCLUDING LF. Overlong frames are discarded through the next LF.
class LineFramer {
public:
    enum class Result { More, Frame, Oversize };
    Result push(char c) {
        if (c == '\n') {
            if (discard_) { reset(); return Result::Oversize; }
            data_[size_] = 0;
            size_ = 0;
            return Result::Frame;
        }
        if (discard_) return Result::More;
        if (size_ == sizeof(data_) - 1) { discard_ = true; return Result::More; }
        data_[size_++] = c;
        return Result::More;
    }
    const char* data() const { return data_; }
    char* data() { return data_; }
    void reset() { size_ = 0; discard_ = false; }
    void discard() { size_ = 0; discard_ = true; }
private:
    char data_[4096]{};
    size_t size_ = 0;
    bool discard_ = false;
};

// Gregorian epoch conversion, independent of the workstation/ESP timezone.
inline int64_t civilDays(int y, unsigned m, unsigned d) {
    y -= m <= 2;
    const int era = (y >= 0 ? y : y - 399) / 400;
    const unsigned yo = unsigned(y - era * 400);
    const unsigned doy = (153 * (m > 2 ? m - 3 : m + 9) + 2) / 5 + d - 1;
    return int64_t(era) * 146097 + yo * 365 + yo / 4 - yo / 100 + doy - 719468;
}
inline bool parseIso(const char* s, int64_t& epoch) {
    if (!s || strlen(s) < 20 || s[4] != '-' || s[7] != '-' || s[10] != 'T' ||
        s[13] != ':' || s[16] != ':') return false;
    const int positions[] = {0,1,2,3,5,6,8,9,11,12,14,15,17,18};
    for (int p : positions) if (s[p] < '0' || s[p] > '9') return false;
    auto two = [s](int p) { return (s[p]-'0')*10 + s[p+1]-'0'; };
    const int year = two(0)*100 + two(2), month = two(5), day = two(8);
    const int hour = two(11), minute = two(14), second = two(17);
    static const int md[] = {31,28,31,30,31,30,31,31,30,31,30,31};
    if (year < 2020 || year > 2099 || month < 1 || month > 12 || day < 1 ||
        day > md[month-1] + (month == 2 && year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) ||
        hour > 23 || minute > 59 || second > 59) return false;
    size_t p = 19;
    if (s[p] == '.') { ++p; const size_t first = p; while (s[p] >= '0' && s[p] <= '9') ++p; if (p == first) return false; }
    int offset = 0;
    if (s[p] == 'Z' && !s[p+1]) {}
    else {
        if ((s[p] != '+' && s[p] != '-') || strlen(s+p) != 6 || s[p+3] != ':') return false;
        for (int k : {1,2,4,5}) if (s[p+k] < '0' || s[p+k] > '9') return false;
        const int h = two(int(p+1)), m = two(int(p+4));
        if (h > 14 || m > 59 || (h == 14 && m)) return false;
        offset = (h*60 + m)*60*(s[p] == '+' ? 1 : -1);
    }
    epoch = civilDays(year,unsigned(month),unsigned(day))*86400 + hour*3600 + minute*60 + second-offset;
    return true;
}

inline bool parseVietnamDate(const char* value, int64_t& epoch, char (&utc)[40]) {
    if (!value || strlen(value)!=19 || value[10]!=' ') return false;
    char local[26];
    memcpy(local,value,19); local[10]='T'; memcpy(local+19,"+07:00",7);
    if (!parseIso(local,epoch)) return false;
    // Inverse civilDays, without depending on a 32-bit time_t or local timezone.
    const int64_t days=epoch/86400;
    const int seconds=int(epoch%86400);
    const int64_t z=days+719468;
    const int era=int(z/146097);
    const unsigned doe=unsigned(z-int64_t(era)*146097);
    const unsigned yoe=(doe-doe/1460+doe/36524-doe/146096)/365;
    int year=int(yoe)+era*400;
    const unsigned doy=doe-(365*yoe+yoe/4-yoe/100);
    const unsigned mp=(5*doy+2)/153;
    const unsigned day=doy-(153*mp+2)/5+1;
    const unsigned month=mp<10 ? mp+3 : mp-9;
    year+=month<=2;
    snprintf(utc,sizeof(utc),"%04d-%02u-%02uT%02d:%02d:%02dZ",
        year,month,day,seconds/3600,seconds/60%60,seconds%60);
    return true;
}

struct Transaction {
    char id[IdSize]{};
    char account[IdSize]{};
    char date[40]{};
    int64_t epoch = 0;
    int64_t amount = 0;
};
inline bool earlier(const Transaction& a, const Transaction& b) {
    return compareDecimalIds(a.id,b.id) < 0;
}

enum class State { Idle, Opening, Waiting, Insufficient, Reserved, Closing, Lost };
inline const char* stateName(State s) {
    switch (s) {
    case State::Idle: return "IDLE"; case State::Opening: return "OPENING";
    case State::Waiting: return "WAITING"; case State::Insufficient: return "INSUFFICIENT";
    case State::Reserved: return "RESERVED"; case State::Closing: return "CLOSING";
    default: return "LOST";
    }
}
enum class Ack { None, Ignored, Insufficient, Reserved, Committed };
struct Event {
    Transaction transaction;
    char message[37]{};
    char session[IdSize]{};
    Ack ack = Ack::None;
    uint32_t sentAt = 0;
    bool emitted = false;
};

class PaymentCore {
public:
    State state = State::Idle;
    char session[IdSize]{};
    char account[IdSize]{};
    char opened[32]{};
    char baselineId[IdSize]{};
    int64_t openedEpoch = 0;
    int64_t total = 0;
    bool received = false;
    bool sufficient = false;
    Event events[EventLimit]{};
    size_t eventCount = 0;

    bool active() const { return state != State::Idle; }
    bool begin(const char* id, const char* bank, int64_t amount) {
        if (active() || amount <= 0 || amount > MaxMoney || !copy(session,id) || !copy(account,bank)) return false;
        total = amount; received = sufficient = false; openedEpoch = 0; opened[0] = 0;
        state = State::Opening; baselineId[0]=0;
        // Old events keep their original session identity until ACK. Never reassign them.
        return true;
    }
    bool baseline(const char* cutoff) {
        if (!copyDecimalId(baselineId,cutoff)) { lose(); return false; }
        return true;
    }
    void ready(int64_t epoch, const char* iso) {
        openedEpoch = epoch; copy(opened,iso); state = State::Waiting;
    }
    bool eligible(const Transaction& t) const {
        if (!active() || state == State::Opening || state == State::Lost || !openedEpoch ||
            strcmp(t.account,account) || !validDecimalId(t.id) || !baselineId[0] ||
            compareDecimalIds(t.id,baselineId)<=0 || t.amount <= 0 || t.amount > MaxMoney) return false;
        return true;
    }
    Event* find(const char* id, const char* bank) {
        for (size_t i=0;i<eventCount;++i)
            if (!strcmp(id,events[i].transaction.id) && !strcmp(bank,events[i].transaction.account)) return &events[i];
        return nullptr;
    }
    Event* add(const Transaction& t, const char* message) {
        if (Event* e = find(t.id,t.account)) return e;
        if (eventCount == EventLimit) { lose(); return nullptr; }
        Event& e = events[eventCount++];
        e = Event{}; e.transaction = t; copy(e.message,message);
        if (eligible(t)) {
            copy(e.session,session); received = true; sufficient |= t.amount >= total;
            if (state != State::Reserved && state != State::Closing) state = sufficient ? State::Waiting : State::Insufficient;
        }
        return &e;
    }
    bool acknowledge(const char* message, const char* id, const char* sid, Ack ack) {
        for (size_t i=0;i<eventCount;++i) {
            Event& e = events[i];
            if (strcmp(e.message,message) || strcmp(e.transaction.id,id) || strcmp(e.session,sid)) continue;
            // An ACK cannot unreserve or commit an unrelated/insufficient transaction.
            if (ack == Ack::Reserved || ack == Ack::Committed) {
                if (ack == Ack::Committed && e.ack == Ack::Committed) return true;
                for (size_t j=0;j<eventCount;++j)
                    if (j != i && events[j].ack == Ack::Reserved && !strcmp(events[j].session,sid)) return false;
                if (!sid[0] || strcmp(session,sid) || e.transaction.amount < total) return false;
                if (ack == Ack::Committed && e.ack != Ack::Reserved && e.ack != Ack::Committed) return false;
                if (state == State::Lost) return false;
                state = ack == Ack::Committed ? State::Idle : State::Reserved;
                if (ack == Ack::Committed) { session[0]=0; opened[0]=0; openedEpoch=0; }
            } else if (e.ack == Ack::Reserved || e.ack == Ack::Committed) return false;
            e.ack = ack;
            return true;
        }
        return false;
    }
    bool closeIfEmpty() {
        if (!active() || state == State::Lost) return false;
        if (received) { if (state != State::Reserved) state = sufficient ? State::Waiting : State::Insufficient; return false; }
        state = State::Idle; session[0]=0; opened[0]=0; openedEpoch=0;
        return true;
    }
    void lose() { if (active()) state = State::Lost; }
    // Only outside-session acknowledged events may be evicted. Session dedup is retained.
    void pruneOutside() {
        for (size_t i=0;i<eventCount;) {
            if (events[i].ack != Ack::None && (!events[i].session[0] || strcmp(events[i].session,session))) {
                for (size_t j=i+1;j<eventCount;++j) events[j-1]=events[j];
                --eventCount;
            } else ++i;
        }
    }
};
} // namespace receipt
