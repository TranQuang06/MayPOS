#ifndef DOCK_CORE_H
#define DOCK_CORE_H
#include <stdint.h>
#include <stdbool.h>
#define DOCK_UART_MAX 256u
#define DOCK_RECEIPTS 16u
#define DOCK_NONE 255u
enum { P_UNKNOWN, P_PRESENT, P_ABSENT };
enum { S_IDLE, S_HOLD, S_RETRACT, S_SETTLE };
enum { A_UNKNOWN, A_STOPPED, A_RUNNING };
enum { L_UNKNOWN, L_UP, L_DOWN };
enum { OP_CAP=1, OP_CALL, OP_STOP, OP_HOME };
enum { RES_DONE, RES_FAILED, RES_UNKNOWN };
enum { WHY_NONE, WHY_NO_CARD, WHY_BUSY, WHY_NOT_CALIBRATED,
       WHY_RF_TIMEOUT, WHY_RF_STALE, WHY_RF_FAULT, WHY_BUTTON,
       WHY_UART_TIMEOUT, WHY_EXPIRED, WHY_BAD_FRAME,
       WHY_SUPERSEDED, WHY_MCU_RESET, WHY_COUNTER_EXHAUSTED, WHY_HOME_DONE };
typedef struct {
    bool calibrated;
    uint16_t rest_us, push_us;
    uint32_t hold_ms, retract_ms, settle_ms;
} DockServoConfig;
typedef struct {
    bool (*send)(void *, const uint8_t *, uint16_t); /* complete ASCII2 line */
    bool (*radio_start)(void *, uint8_t, const uint8_t *);
    int (*radio_poll)(void *, uint8_t *); /* 0 waiting, 1 reply, -1 hardware fault */
    void (*servo)(void *, uint8_t, uint16_t); /* pulse=0 disables channel */
    void (*led)(void *, uint8_t, bool);
    void (*buzzer)(void *, bool);
    void *context;
} DockIo;
typedef struct {
    char id[33];
    uint64_t order;
    uint8_t card, op, result, reason;
    bool used, final, pinned, reported;
} DockReceipt;
typedef struct { bool raw, stable, known; uint32_t changed; } DockInput;
typedef struct {
    DockInput sensor, button;
    uint64_t last_order, stop_order;
    uint32_t counter, watermark, rf_clock, rf_seen, polled, servo_started;
    uint8_t present, alarm, link, fault, servo;
    uint8_t work, active, cap_receipt;
    bool rf_known, taken, internal_stop;
    char cap[33], returned[33];
} DockCard;
typedef struct {
    DockIo io;
    DockServoConfig calibration[2];
    DockCard cards[2];
    DockReceipt receipts[DOCK_RECEIPTS];
    uint32_t now, boot_at, last_stat, rf_started, buzz_at;
    uint8_t receipt_next, servo_card, rf_card, rf_work, rf_attempts, poll_next;
    uint8_t home_mask, home_receipt, home_failure;
    uint8_t rf_request[32], buzz_edges;
    bool rf_busy, stat_dirty, transport_fault, buzz_on;
} Dock;
uint16_t dock_get16(const uint8_t *);
uint32_t dock_get32(const uint8_t *);
void dock_put16(uint8_t *, uint16_t);
void dock_put32(uint8_t *, uint32_t);
uint16_t dock_crc(const uint8_t *, uint16_t);
uint16_t dock_frame(const char *body, uint8_t out[DOCK_UART_MAX]);
const char *dock_reason(uint8_t);
void dock_init(Dock *, const DockIo *, const DockServoConfig *, uint32_t);
void dock_command(Dock *, const char *uuid32, uint64_t order, uint8_t card, uint8_t op);
void dock_bad_command(Dock *, const char *uuid32);
void dock_tick(Dock *, uint32_t, const bool sensor_low[2], const bool button_low[2]);
void dock_transport_fault(Dock *);
typedef struct {
    uint8_t data[DOCK_UART_MAX];
    uint16_t used;
    uint32_t started;
    bool dropping;
} DockParser;
void dock_parse(DockParser *, Dock *, uint8_t, uint32_t);
void dock_parse_timeout(DockParser *, uint32_t);
#endif
