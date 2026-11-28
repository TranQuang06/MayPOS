#ifndef CARD_HAL_H
#define CARD_HAL_H
/* STM8S103F3P6, Cosmic +mods0. HSI 16 MHz, no enabled interrupts.
 * CARD_ID=1 or 2 selects a separately addressed card; see doc/07.
 */
#include <iostm8s103.h>
#include "card_core.h"

#define CE 0x04
#define LOAD 0x08
#define STOP 0x10
#define CSN 0x10
#define CONFIG 0x00
#define STATUS 0x07
#define FIFO_STATUS 0x17
#define RX_PAYLOAD 0x61
#define TX_PAYLOAD 0xa0
#define FLUSH_TX 0xe1
#define FLUSH_RX 0xe2

static Card card;
static u8 rx[FRAME_SIZE];
static u8 tx[FRAME_SIZE];
static u16 timer_previous;
static u16 timer_fraction;
static u16 led_last_ms;
static u8 led_previous[3] = {255,255,255};
static u32 radio_checked_at;
static const u8 address[5] = {0x45,0x55,0x67,0x30,CARD_ID};
volatile u8 radio_fault;
volatile u16 received_packets;
volatile u16 rejected_packets;
volatile u16 tx_failures;
/* Assembly accesses these symbols; GRB wire order. */
volatile u8 ws_grb[3];

static u16 timer_read(void)
{
    u8 high;
    high = (u8)TIM2_CNTRH; /* High read latches low byte. */
    return (u16)(((u16)high << 8) | (u8)TIM2_CNTRL);
}

static void service(void)
{
    u16 now;
    u16 elapsed;
    u16 ms;
    now = timer_read();
    elapsed = (u16)(now - timer_previous);
    timer_previous = now;
    /* 125 kHz, 8 us/tick. Every wait services this far more often than
     * the 524.288 ms timer wrap. Keep the fractional part without overflow. */
    ms = (u16)(elapsed / 125);
    timer_fraction += (u16)(elapsed % 125);
    if (timer_fraction >= 125) { timer_fraction -= 125; ++ms; }
    card_tick(&card, ms, (u8)((PD_IDR & STOP) == 0));
    if (card.output != 0) PD_ODR |= LOAD;
    else PD_ODR &= (u8)~LOAD;
}

static void wait_ticks(u16 ticks)
{
    u16 start;
    start = timer_read();
    do { service(); } while ((u16)(timer_read() - start) < ticks);
}

/* The CPU clock and peripheral bus remain at 16 MHz. Each bit path is
 * unrolled and balanced (20 instruction cycles, +/- branch boundary).
 * At 16 MHz: nominal T0H 312.5 ns, T1H 750 ns. No interrupt may be enabled
 * during this routine. Verify PC3 on the actual board/LED revision.
 */
#define STR_(x) #x
#define STR(x) STR_(x)
#define WS_BIT(n) \
    _asm("sll a"); \
    _asm("jrc ws_one_" STR(n)); \
    _asm("bset 20490,#3"); \
    _asm("nop\n nop\n nop\n nop"); \
    _asm("bres 20490,#3"); \
    _asm("nop\n nop\n nop\n nop\n nop\n nop\n nop\n nop\n nop\n nop"); \
    _asm("jra ws_end_" STR(n)); \
    _asm("ws_one_" STR(n) ":"); \
    _asm("bset 20490,#3"); \
    _asm("nop\n nop\n nop\n nop\n nop\n nop\n nop\n nop\n nop\n nop\n nop"); \
    _asm("bres 20490,#3"); \
    _asm("nop\n nop\n nop\n nop"); \
    _asm("ws_end_" STR(n) ":")

static void ws_send(void)
{
    _asm("ld a,_ws_grb");
    WS_BIT(0); WS_BIT(1); WS_BIT(2); WS_BIT(3);
    WS_BIT(4); WS_BIT(5); WS_BIT(6); WS_BIT(7);
    _asm("ld a,_ws_grb+1");
    WS_BIT(8); WS_BIT(9); WS_BIT(10); WS_BIT(11);
    WS_BIT(12); WS_BIT(13); WS_BIT(14); WS_BIT(15);
    _asm("ld a,_ws_grb+2");
    WS_BIT(16); WS_BIT(17); WS_BIT(18); WS_BIT(19);
    WS_BIT(20); WS_BIT(21); WS_BIT(22); WS_BIT(23);
}

static void led_service(void)
{
    u8 r;
    u8 g;
    u8 b;
    u8 on;
    /* Engineering priority: radio fault > alarm > lost > waiting > idle.
     * Alarm's blue follows the shared load even when the link is lost. */
    r = 0; g = 0; b = 0;
    if (radio_fault != 0) {
        on = (u8)((card.now % 200) < 100);
        if (on != 0) { r = 255; b = 255; }
    } else if (card.alarm != 0) {
        if (card.output != 0) b = 255;
    } else if (card.linked == 0) {
        on = (u8)((card.now % 1000) < 500);
        if (on != 0) {
            r = 255;
            if (card.seen_link == 0) g = 255;
        }
    } else g = 255;
    if (r == led_previous[0] && g == led_previous[1] &&
        b == led_previous[2]) return;
    /* >=1ms low between frames satisfies >=280us reset revisions too.
     * No busy latch wait; the timer continues during the ~30us frame. */
    if ((u16)(card.now - led_last_ms) < 1) return;
    service();
    ws_grb[0] = g; ws_grb[1] = r; ws_grb[2] = b;
    ws_send();
    service();
    led_last_ms = card.now;
    led_previous[0] = r; led_previous[1] = g; led_previous[2] = b;
}

static void fault(u8 reason)
{
    if (radio_fault == 0) radio_fault = reason;
    PD_ODR &= (u8)~CE;
    PC_ODR |= CSN;
    /* Radio failure does not reset the independent alarm deadline. */
    service();
}

static u8 spi_wait(u8 mask, u8 expected)
{
    u16 start;
    start = timer_read();
    do {
        service();
        if (((u8)SPI_SR & mask) == expected) return 1;
    } while ((u16)(timer_read() - start) < 125); /* 1ms */
    fault(1);
    return 0;
}

static u8 spi(u8 value)
{
    if (radio_fault != 0 || spi_wait(2,2) == 0) return 0;
    SPI_DR = value;
    if (spi_wait(1,1) == 0) return 0;
    value = (u8)SPI_DR;
    if (spi_wait(0x80,0) == 0) return 0;
    service();
    return value;
}

static u8 begin(u8 command)
{
    u8 status;
    if (radio_fault != 0) return 0;
    PC_ODR &= (u8)~CSN;
    status = spi(command);
    if ((status & 0x80) != 0) fault(2);
    return status;
}

static void command(u8 value)
{
    begin(value);
    PC_ODR |= CSN;
}

static void write_reg(u8 reg, u8 value)
{
    begin((u8)(0x20 | reg)); spi(value); PC_ODR |= CSN;
}

static u8 read_reg(u8 reg)
{
    u8 value;
    begin(reg); value = spi(0xff); PC_ODR |= CSN;
    return value;
}

static void write_address(u8 reg)
{
    u8 i;
    begin((u8)(0x20 | reg));
    for (i = 0; i < 5; ++i) spi(address[i]);
    PC_ODR |= CSN;
}

static void check_reg(u8 reg, u8 expected)
{
    if (read_reg(reg) != expected) fault(3);
}

static void radio_init(void)
{
    u8 i;
    PD_ODR &= (u8)~CE;
    PC_ODR |= CSN;
    radio_fault = 0;
    /* Reinitialize only the radio/SPI, never card receipts or alarm timing. */
    SPI_CR1 = 0; SPI_CR2 = 3; SPI_ICR = 0;
    i = (u8)SPI_DR; i = (u8)SPI_SR;
    SPI_CR1 = 0x5c;
    wait_ticks(12500); /* 100ms POR; STOP/timebase serviced. */
    write_reg(CONFIG,0x0c);
    write_reg(1,1);    /* auto ACK pipe 0 */
    write_reg(2,1);    /* pipe 0 only */
    write_reg(3,3);    /* 5 byte address */
    write_reg(4,0x23); /* 750us auto-retry delay, 3 retries */
    write_reg(5,76);
    write_reg(6,0x06); /* 1Mbps, 0dBm */
    write_reg(0x1c,0); write_reg(0x1d,0);
    write_reg(0x11,FRAME_SIZE);
    write_address(0x0a); write_address(0x10);
    command(FLUSH_TX); command(FLUSH_RX); write_reg(STATUS,0x70);
    check_reg(CONFIG,0x0c); check_reg(1,1); check_reg(2,1);
    check_reg(3,3); check_reg(4,0x23); check_reg(5,76);
    check_reg(6,0x06); check_reg(0x1c,0); check_reg(0x1d,0);
    check_reg(0x11,FRAME_SIZE);
    begin(0x0a);
    for (i = 0; i < 5; ++i) if (spi(0xff) != address[i]) fault(3);
    PC_ODR |= CSN;
    begin(0x10);
    for (i = 0; i < 5; ++i) if (spi(0xff) != address[i]) fault(3);
    PC_ODR |= CSN;
    write_reg(CONFIG,0x0f);
    wait_ticks(625); /* power up >=1.5ms */
    check_reg(CONFIG,0x0f);
    if (radio_fault == 0) {
        PD_ODR |= CE;
        wait_ticks(20); /* RX settling >=130us */
    }
    radio_checked_at = card.now;
}

static void radio_reply(void)
{
    u8 i;
    u8 status;
    u8 sent;
    u16 start;
    if (radio_fault != 0) return;
    /* Finish PRX auto-ACK before turning around to PTX. Dock must turn
     * around to PRX after TX_DS; the application reply is not ACK payload. */
    wait_ticks(75); /* 600us */
    PD_ODR &= (u8)~CE;
    write_reg(CONFIG,0x0e);
    write_reg(STATUS,0x30); command(FLUSH_TX);
    begin(TX_PAYLOAD);
    for (i = 0; i < FRAME_SIZE; ++i) spi(tx[i]);
    PC_ODR |= CSN;
    sent = 0;
    if (radio_fault == 0) {
        PD_ODR |= CE; wait_ticks(2); PD_ODR &= (u8)~CE;
        start = timer_read();
        do {
            service();
            status = begin(0xff); PC_ODR |= CSN;
            if ((status & 0x20) != 0) { sent = 1; break; }
            if ((status & 0x10) != 0 || radio_fault != 0) break;
        } while ((u16)(timer_read() - start) < 1250); /* 10ms */
    }
    if (sent == 0) ++tx_failures;
    command(FLUSH_TX); write_reg(STATUS,0x30);
    write_reg(CONFIG,0x0f);
    if (radio_fault == 0) { PD_ODR |= CE; wait_ticks(20); }
}

static void radio_poll(void)
{
    u8 fifo;
    u8 i;
    u8 result;
    fifo = read_reg(FIFO_STATUS);
    if (radio_fault != 0) return;
    if ((fifo & 0x8c) != 0 || (fifo & 0x10) == 0) {
        fault(2); return;
    }
    if ((fifo & 1) != 0) return;
    begin(RX_PAYLOAD);
    for (i = 0; i < FRAME_SIZE; ++i) rx[i] = spi(0xff);
    PC_ODR |= CSN;
    write_reg(STATUS,0x40);
    if (radio_fault != 0) return;
    ++received_packets;
    if (frame_valid(rx) == 0) { ++rejected_packets; return; }
    service();
    result = card_command(&card,rx);
    service();
    card_reply(&card,rx,result,radio_fault,tx);
    radio_reply();
}

static void radio_service(void)
{
    if ((u32)(card.now - radio_checked_at) >= 1000UL) {
        radio_checked_at = card.now;
        if (radio_fault != 0) radio_init();
        else {
            /* A radio-only brownout can leave FIFO_STATUS looking healthy. */
            check_reg(CONFIG,0x0f);
            check_reg(6,0x06);
            check_reg(5,76);
        }
    }
    if (radio_fault == 0) radio_poll();
}

static void board_init(void)
{
    _asm("sim");
    PD_ODR &= (u8)~(LOAD | CE);
    PD_DDR = (char)((PD_DDR & (u8)~STOP) | LOAD | CE);
    PD_CR1 |= LOAD | CE | STOP;
    PD_CR2 &= (u8)~(LOAD | CE | STOP);
    PC_ODR = (char)((PC_ODR & (u8)~0x68) | CSN);
    PC_DDR = (char)((PC_DDR & (u8)~0x80) | 0x78);
    PC_CR1 = (char)((PC_CR1 & (u8)~0x80) | 0x78);
    PC_CR2 = (char)((PC_CR2 & (u8)~0x90) | 0x68);
    CLK_CKDIVR = 0;
    CLK_PCKENR1 |= 0x22; /* TIM2 and SPI; no timer output pins. */
    TIM2_CR1 = 0; TIM2_IER = 0;
    TIM2_PSCR = 7; /* 16MHz/128 =125kHz; 16bit wrap=524.288ms. */
    TIM2_ARRH = 0xff; TIM2_ARRL = 0xff;
    TIM2_EGR = 1; TIM2_SR1 = 0;
    TIM2_CNTRH = 0; TIM2_CNTRL = 0; TIM2_CR1 = 1;
    SPI_CR1 = 0; SPI_CR2 = 3; SPI_ICR = 0;
    SPI_CR1 = 0x5c; /* SPI master mode0, MSB first, 1MHz. */
    service();
}
#endif
