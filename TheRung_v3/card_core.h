/* STM8/Cosmic and native consumers share RF4. No heap or interrupts. */
#ifndef CARD_CORE_H
#define CARD_CORE_H
#ifdef CARD_HOST
#include <stdint.h>
typedef uint8_t u8;
typedef uint16_t u16;
typedef uint32_t u32;
#else
typedef unsigned char u8;
typedef unsigned int u16;
typedef unsigned long u32;
#endif
#ifndef CARD_ID
#define CARD_ID 2
#endif
#if CARD_ID != 1 && CARD_ID != 2
#error CARD_ID must be 1 or 2
#endif
#define FRAME_SIZE 32
#define OP_STATUS 0
#define OP_CALL 1
#define OP_STOP 2
#define R_OK 0
#define R_STARTED 1
#define R_RUNNING 2
#define R_STOPPED 3
#define R_STALE 4
#define R_BUTTON 5
#define R_ARGUMENT 6
#define R_RADIO 7
typedef struct {
    u32 now;
    u32 sequence;
    u16 alarm_age;
    u16 phase;
    u16 link_age;
    u16 release_age;
    u8 last_op;
    u8 last_result;
    u8 alarm;
    u8 output;
    u8 button;
    u8 linked;
    u8 seen_link;
} Card;
static u16 get16(const u8 *p)
{
    return (u16)((u16)p[0] | ((u16)p[1] << 8));
}
static u32 get32(const u8 *p)
{
    return (u32)get16(p) | ((u32)get16(p + 2) << 16);
}
static void put16(u8 *p, u16 n)
{
    p[0] = (u8)n; p[1] = (u8)(n >> 8);
}
static void put32(u8 *p, u32 n)
{
    put16(p, (u16)n); put16(p + 2, (u16)(n >> 16));
}
static void card_stop(Card *c)
{
    c->alarm = 0; c->output = 0;
}
static void card_init(Card *c)
{
    u16 i;
    u8 *p;
    p = (u8 *)c;
    for (i = 0; i < sizeof(Card); ++i) p[i] = 0;
}
/* All bounded HAL waits service this clock and PD4. LOW wins immediately. */
static void card_tick(Card *c, u16 elapsed, u8 low)
{
    c->now += elapsed;
    if (low != 0) {
        c->release_age = 0;
        card_stop(c);
    } else if (c->button != 0) c->release_age = 0;
    else if (c->release_age < 20) {
        if (elapsed >= (u16)(20 - c->release_age)) c->release_age = 20;
        else c->release_age += elapsed;
    }
    c->button = low;
    if (c->linked != 0) {
        if (elapsed >= (u16)(3000 - c->link_age)) {
            c->link_age = 3000; c->linked = 0;
        } else c->link_age += elapsed;
    }
    if (c->alarm != 0) {
        if (elapsed >= (u16)(30000 - c->alarm_age)) {
            c->alarm_age = 30000; card_stop(c);
        } else {
            c->alarm_age += elapsed;
            c->phase = (u16)(c->alarm_age % 400);
            c->output = (u8)(c->phase < 200);
        }
    }
}
/* Foreign/old-version frames are silent; own malformed fields get BAD_REQUEST. */
static u8 frame_valid(const u8 *p)
{
    return (u8)(p[0] == 0x42 && p[1] == 0x5a && p[2] == 4 &&
        p[3] == 1 && p[4] == CARD_ID);
}
static u8 card_command(Card *c, const u8 *p)
{
    u8 i;
    u8 op;
    u8 result;
    u32 seq;
    if (frame_valid(p) == 0) return R_ARGUMENT;
    op = p[5]; seq = get32(p + 6);
    if (op > OP_STOP || (op == OP_STATUS ? seq != 0 : seq == 0) ||
        get16(p + 10) != (op == OP_CALL ? 30000 : 0)) return R_ARGUMENT;
    for (i = 12; i < FRAME_SIZE; ++i) if (p[i] != 0) return R_ARGUMENT;
    c->link_age = 0; c->linked = 1; c->seen_link = 1;
    if (op == OP_STATUS) return R_OK;
    if (seq < c->sequence) return R_STALE;
    if (seq == c->sequence)
        return op == c->last_op ? c->last_result : R_ARGUMENT;
    if (op == OP_STOP) {
        card_stop(c); result = R_STOPPED;
    } else if (c->button != 0 || c->release_age < 20) result = R_BUTTON;
    else if (c->alarm != 0) result = R_RUNNING;
    else {
        c->alarm_age = 0; c->phase = 0; c->alarm = 1; c->output = 1;
        result = R_STARTED;
    }
    /* Rejected BUTTON_HELD is processed too: releasing cannot replay CALL. */
    c->sequence = seq; c->last_op = op; c->last_result = result;
    return result;
}
static void card_reply(const Card *c, const u8 *request, u8 result, u8 fault, u8 *p)
{
    u8 i;
    for (i = 0; i < FRAME_SIZE; ++i) p[i] = 0;
    p[0] = 0x42; p[1] = 0x5a; p[2] = 4; p[3] = 2;
    p[4] = CARD_ID; p[5] = request[5]; put32(p + 6, get32(request + 6));
    p[10] = fault != 0 ? R_RADIO : result;
    p[11] = c->alarm; p[12] = c->button; p[13] = fault;
    put32(p + 14, c->sequence);
    put32(p + 18, c->alarm != 0 ? (u32)(30000 - c->alarm_age) : 0);
    put32(p + 22, c->now);
}
#endif
