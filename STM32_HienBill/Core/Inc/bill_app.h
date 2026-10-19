#ifndef BILL_APP_H
#define BILL_APP_H
#include "main.h"
typedef struct {
    volatile uint32_t rx_bytes, uart_errors, ring_overflows;
    volatile uint32_t ack_sent, nack_sent, tx_errors, rendered, stale_events;
    volatile uint32_t last_screen_ms, stale, last_sequence;
} BillDebug;
extern volatile BillDebug bill_debug;
void bill_app_init(UART_HandleTypeDef *uart);
void bill_app_poll(void);
#endif
