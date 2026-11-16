#include "bill_app.h"
#include "bill_protocol.h"
#include "bill_display.h"
#include "st7789.h"

/* Keep the 4096-byte payload contract within the F103C8's 20 KB SRAM. */
#define RX_CAPACITY 4096U
#define RX_MASK (RX_CAPACITY - 1U)
static uint8_t rx_ring[RX_CAPACITY];
static volatile uint16_t rx_head, rx_tail;
static volatile uint8_t rx_fault;
static uint8_t rx_byte;
static UART_HandleTypeDef *pos_uart;
/* Global symbols intentionally available to ST-Link memory/debug inspection. */
BillDecoder bill_decoder;
volatile BillDebug bill_debug;

static void receive_start(void)
{
    if (HAL_UART_Receive_IT(pos_uart, &rx_byte, 1) != HAL_OK) {
        ++bill_debug.uart_errors;
        rx_fault = 1;
    }
}

void HAL_UART_RxCpltCallback(UART_HandleTypeDef *uart)
{
    if (uart != pos_uart) return;
    ++bill_debug.rx_bytes;
    if (!rx_fault) {
        uint16_t next = (uint16_t)((rx_head + 1U) & RX_MASK);
        if (next == rx_tail) {
            ++bill_debug.ring_overflows;
            rx_fault = 1;
        } else {
            rx_ring[rx_head] = rx_byte;
            __DMB();
            rx_head = next;
        }
    }
    receive_start();
}

void HAL_UART_ErrorCallback(UART_HandleTypeDef *uart)
{
    if (uart != pos_uart) return;
    ++bill_debug.uart_errors;
    rx_fault = 1;
    /* Main aborts/rearms cleanly; never draw, parse or wait in the IRQ. */
}

static void frame(void *context, uint32_t sequence, uint8_t reason, const BillScreen *screen)
{
    (void)context;
    uint8_t response[13];
    if (!reason) {
        bill_display_screen(screen);
        ST7789_WaitTransfer();
        bill_debug.last_screen_ms = HAL_GetTick();
        bill_debug.stale = 0;
        bill_debug.last_sequence = sequence;
        ++bill_debug.rendered;
    }
    size_t length = bill_response(response, sequence, reason);
    if (HAL_UART_Transmit(pos_uart, response, (uint16_t)length, 50) == HAL_OK) {
        if (reason) ++bill_debug.nack_sent;
        else ++bill_debug.ack_sent;
    } else ++bill_debug.tx_errors;
}

static void identify(void *context, const char *nonce)
{
    (void)context;
    uint8_t response[BILL_IDENTIFY_RESPONSE_LENGTH];
    const uint32_t uid[3] = { HAL_GetUIDw0(), HAL_GetUIDw1(), HAL_GetUIDw2() };
    size_t length = bill_identify_response(response, nonce, uid);
    /* Same USART2 as SCREEN/ACK; never transmit, render or wait from the IRQ. */
    if (HAL_UART_Transmit(pos_uart, response, (uint16_t)length, 50) != HAL_OK)
        ++bill_debug.tx_errors;
}

void bill_app_init(UART_HandleTypeDef *uart)
{
    pos_uart = uart;
    bill_decoder_init(&bill_decoder, frame, NULL);
    bill_decoder.identify_handler = identify;
    receive_start();
    ST7789_Init();
    bill_display_waiting();
    bill_debug.last_screen_ms = HAL_GetTick();
}

void bill_app_poll(void)
{
    if (rx_fault) {
        /* Only this very short recovery section excludes USART IRQ. */
        HAL_NVIC_DisableIRQ(USART2_IRQn);
        (void)HAL_UART_AbortReceive(pos_uart);
        __HAL_UART_CLEAR_OREFLAG(pos_uart);
        rx_tail = rx_head;
        bill_decoder_reset(&bill_decoder);
        rx_fault = 0;
        receive_start();
        HAL_NVIC_EnableIRQ(USART2_IRQn);
    }
    while (rx_tail != rx_head && !rx_fault) {
        uint8_t byte = rx_ring[rx_tail];
        __DMB();
        rx_tail = (uint16_t)((rx_tail + 1U) & RX_MASK);
        bill_decoder_feed(&bill_decoder, byte, HAL_GetTick());
    }
    uint32_t now = HAL_GetTick();
    bill_decoder_tick(&bill_decoder, now);
    if (!bill_debug.stale && (uint32_t)(now - bill_debug.last_screen_ms) >= BILL_STALE_MS) {
        bill_display_stale();
        bill_debug.stale = 1;
        ++bill_debug.stale_events;
    }
}
