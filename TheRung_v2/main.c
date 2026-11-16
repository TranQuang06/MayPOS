/* STM8S103F3P6 / Cosmic +mods0. Polling only; SWIM remains free. */
#include <iostm8s103.h>

typedef unsigned char u8;
typedef unsigned int u16; /* Cosmic STM8: 16 bits. */

#define LINK_LED_PIN     0x20 /* PB5 onboard LED, true open-drain */
#define LINK_LED_ACTIVE_LOW 1 /* Set to 0 for an active-high LED. */
#define NRF_CE_PIN       0x04 /* PD2 */
#define BUZZER_PIN       0x08 /* PD3, active high */
#define STOP_PIN         0x10 /* PD4, pull-up input, switch to GND */
#define NRF_CSN_PIN      0x10 /* PC4 */
#define NRF_CHANNEL      76
#define PAYLOAD_SIZE     32
#define RELEASE_US       20000
#define SPI_WAIT_LIMIT   2000
#define LINK_TIMEOUT_MS  2000
#define ALARM_PULSE_MS   200
#define ALARM_GAP_MS     200
#define ALARM_PAUSE_MS   800
#define LINK_WAITING     0
#define LINK_CONNECTED   1
#define LINK_LOST        2
#define LINK_RADIO_FAULT 3

#define NRF_CONFIG       0x00
#define NRF_EN_AA        0x01
#define NRF_EN_RXADDR    0x02
#define NRF_SETUP_AW     0x03
#define NRF_SETUP_RETR   0x04
#define NRF_RF_CH        0x05
#define NRF_RF_SETUP     0x06
#define NRF_STATUS       0x07
#define NRF_RX_ADDR_P0   0x0A
#define NRF_TX_ADDR      0x10
#define NRF_RX_PW_P0     0x11
#define NRF_FIFO_STATUS  0x17
#define NRF_DYNPD        0x1C
#define NRF_FEATURE      0x1D
#define NRF_W_REGISTER   0x20
#define NRF_R_RX_PAYLOAD 0x61
#define NRF_FLUSH_TX     0xE1
#define NRF_FLUSH_RX     0xE2
#define NRF_NOP          0xFF

#define FAULT_NONE       0
#define FAULT_SPI        1
#define FAULT_CONFIG     2
#define FAULT_STATUS     3

/* Debugger watches; counters wrap at 65535. last_command=0xFF before RX. */
volatile u8 nrf_ready = 0;
volatile u8 last_nrf_status = 0;
volatile u16 rx_count = 0;
volatile u16 invalid_packet_count = 0;
volatile u16 valid_packet_count = 0;
volatile u8 alarm_on = 0;
/* alarm_on enables the pattern; buzzer_active mirrors the PD3 level. */
volatile u8 buzzer_active = 0;
volatile u16 local_stop_count = 0;
volatile u8 last_command = 0xFF;
volatile u8 nrf_fault = FAULT_NONE;
volatile u8 link_state = LINK_WAITING;
/* Saturates at the timeout; zeroed only by a valid application packet. */
volatile u16 link_age_ms = 0;

static const u8 rx_address[5] = {0x45, 0x55, 0x67, 0x10, 0x21};
static u8 rx_payload[PAYLOAD_SIZE];
static u8 timer_previous = 0;
static u8 stop_was_low = 0;
static u16 release_us = 0;
static u16 timer_sub_ms = 0;
static u16 led_phase_ms = 0;
static u8 alarm_phase = 0; /* 0/2/4: ON; 1/3: short gap; 5: long pause. */
static u16 alarm_phase_ms = 0;
static u16 alarm_sub_ms = 0;

static void alarm_stop(void)
{
    PD_ODR &= (u8)~BUZZER_PIN;
    buzzer_active = 0;
    alarm_on = 0;
    alarm_phase = 0;
    alarm_phase_ms = 0;
    alarm_sub_ms = 0;
}

static void alarm_start(void)
{
    /* Repeated ON commands must not restart an already running pattern. */
    if (alarm_on == 0) {
        alarm_phase = 0;
        alarm_phase_ms = 0;
        alarm_sub_ms = 0;
        alarm_on = 1;
        buzzer_active = 1;
        PD_ODR |= BUZZER_PIN;
    }
}

static void alarm_time_service(u8 elapsed)
{
    u16 duration;
    if (alarm_on == 0) {
        return;
    }
    alarm_sub_ms += elapsed;
    if (alarm_sub_ms < 1000) {
        return;
    }
    alarm_sub_ms -= 1000;
    ++alarm_phase_ms;
    if (alarm_phase == 5) {
        duration = ALARM_PAUSE_MS;
    } else if ((alarm_phase & 1) != 0) {
        duration = ALARM_GAP_MS;
    } else {
        duration = ALARM_PULSE_MS;
    }
    if (alarm_phase_ms >= duration) {
        alarm_phase_ms = 0;
        ++alarm_phase;
        if (alarm_phase == 6) {
            alarm_phase = 0;
        }
        buzzer_active = (u8)((alarm_phase & 1) == 0);
        if (buzzer_active != 0) {
            PD_ODR |= BUZZER_PIN;
        } else {
            PD_ODR &= (u8)~BUZZER_PIN;
        }
    }
}

static void link_led_write(u8 on)
{
    if (on != 0) {
#if LINK_LED_ACTIVE_LOW
        PB_ODR &= (u8)~LINK_LED_PIN;
#else
        PB_ODR |= LINK_LED_PIN;
#endif
    } else {
#if LINK_LED_ACTIVE_LOW
        PB_ODR |= LINK_LED_PIN;
#else
        PB_ODR &= (u8)~LINK_LED_PIN;
#endif
    }
}

static void link_led_update(void)
{
    u8 on;
    if (link_state == LINK_CONNECTED) {
        on = 1;
    } else if (link_state == LINK_WAITING) {
        on = (u8)(led_phase_ms < 500);
    } else if (link_state == LINK_LOST) {
        on = (u8)(led_phase_ms < 125 ||
                  (led_phase_ms >= 250 && led_phase_ms < 375) ||
                  (led_phase_ms >= 500 && led_phase_ms < 625) ||
                  (led_phase_ms >= 750 && led_phase_ms < 875));
    } else {
        on = (u8)(led_phase_ms < 80 ||
                  (led_phase_ms >= 160 && led_phase_ms < 240));
    }
    link_led_write(on);
}

/* Retain fractional milliseconds across every sample, including TIM4 wrap.
 * elapsed <=255, so one subtraction suffices; no division or 32-bit math.
 */
static void link_time_service(u8 elapsed)
{
    u8 changed;
    u8 old_state;
    old_state = link_state;
    changed = 0;
    timer_sub_ms += elapsed;
    if (timer_sub_ms >= 1000) {
        timer_sub_ms -= 1000;
        if (link_age_ms < LINK_TIMEOUT_MS) {
            ++link_age_ms;
        }
        ++led_phase_ms;
        if (led_phase_ms >= 1000) {
            led_phase_ms = 0;
        }
        changed = 1;
    }
    if (nrf_fault != FAULT_NONE) {
        link_state = LINK_RADIO_FAULT;
    } else if (link_age_ms >= LINK_TIMEOUT_MS) {
        link_state = LINK_LOST;
    }
    if (link_state != old_state) {
        led_phase_ms = 0;
        changed = 1;
    }
    if (changed != 0) {
        link_led_update();
    }
}

/* Called between SPI bytes, in every wait, and before/after commands.
 * TIM4 is free-running at 1 MHz. Calls remain less than 256 us apart;
 * unsigned subtraction accounts for its wrap without resetting the timer.
 * Any sampled LOW stops immediately; only 20 ms continuous HIGH rearms ON.
 */
static void local_stop_service(void)
{
    u8 now;
    u8 elapsed;
    now = (u8)TIM4_CNTR;
    elapsed = (u8)(now - timer_previous);
    timer_previous = now;
    if ((PD_IDR & STOP_PIN) == 0) {
        alarm_stop();
        release_us = 0;
        if (stop_was_low == 0) {
            ++local_stop_count;
        }
        stop_was_low = 1;
    } else {
        if (stop_was_low != 0) {
            stop_was_low = 0;
            release_us = 0;
        } else if (release_us < RELEASE_US) {
            release_us += elapsed;
            if (release_us > RELEASE_US) {
                release_us = RELEASE_US;
            }
        }
    }
    alarm_time_service(elapsed);
    link_time_service(elapsed);
}

static void board_init(void)
{
    /* Latch OFF before enabling PB5; true open-drain, low-speed.
     * LED/resistor to VDD supplies the external pull-up load.
     */
    link_led_write(0);
    PB_DDR |= LINK_LED_PIN;
    PB_CR1 &= (u8)~LINK_LED_PIN;
    PB_CR2 &= (u8)~LINK_LED_PIN;

    /* Set LOW before enabling the buzzer output, including during setup. */
    PD_ODR &= (u8)~(BUZZER_PIN | NRF_CE_PIN);
    PD_DDR = (char)((PD_DDR & (u8)~STOP_PIN) | BUZZER_PIN | NRF_CE_PIN);
    PD_CR1 |= BUZZER_PIN | NRF_CE_PIN | STOP_PIN;
    PD_CR2 &= (u8)~(BUZZER_PIN | NRF_CE_PIN | STOP_PIN);

    /* Reset already runs HSI; no unbounded oscillator-start wait needed. */
    CLK_CKDIVR = 0x00;
    CLK_PCKENR1 |= 0x12; /* SPI and TIM4 clocks. */
    PC_ODR = (char)((PC_ODR & (u8)~0x60) | NRF_CSN_PIN);
    PC_DDR = (char)((PC_DDR & (u8)~0x80) | 0x70);
    PC_CR1 = (char)((PC_CR1 & (u8)~0x80) | 0x70);
    PC_CR2 = (char)((PC_CR2 & (u8)~0x90) | 0x60);

    SPI_CR1 = 0x00;
    SPI_CR2 = 0x03; /* Software NSS, internal NSS high. */
    SPI_ICR = 0x00;
    SPI_CR1 = 0x5C; /* Master, mode 0, MSB first, 1 MHz. */

    TIM4_CR1 = 0x00;
    TIM4_IER = 0x00;
    TIM4_PSCR = 4; /* 16 MHz / 16 = 1 MHz. */
    TIM4_ARR = 255;
    TIM4_EGR = 0x01;
    TIM4_SR = 0x00;
    TIM4_CNTR = 0;
    TIM4_CR1 = 0x01;
    local_stop_service();
    link_led_update();
}

/* 1..250 us, retaining the free-running timer for release qualification. */
static void delay_us(u8 us)
{
    u8 previous;
    u8 now;
    u16 elapsed;
    previous = (u8)TIM4_CNTR;
    elapsed = 0;
    while (elapsed < us) {
        local_stop_service();
        now = (u8)TIM4_CNTR;
        elapsed += (u8)(now - previous);
        previous = now;
    }
}

static void delay_ms(u16 ms)
{
    while (ms != 0) {
        delay_us(250);
        delay_us(250);
        delay_us(250);
        delay_us(250);
        --ms;
    }
}

static void radio_fault(u8 fault)
{
    if (nrf_fault == FAULT_NONE) {
        nrf_fault = fault;
    }
    nrf_ready = 0;
    PD_ODR &= (u8)~NRF_CE_PIN;
    PC_ODR |= NRF_CSN_PIN;
    local_stop_service();
}

static u8 spi_wait(u8 mask, u8 expected)
{
    u16 remaining;
    remaining = SPI_WAIT_LIMIT;
    while (remaining != 0) {
        local_stop_service();
        if ((SPI_SR & mask) == expected) {
            return 1;
        }
        --remaining;
    }
    radio_fault(FAULT_SPI);
    return 0;
}

static u8 spi_transfer(u8 value)
{
    local_stop_service();
    if (nrf_fault != FAULT_NONE || spi_wait(0x02, 0x02) == 0) {
        return 0;
    }
    SPI_DR = value;
    if (spi_wait(0x01, 0x01) == 0) {
        return 0;
    }
    value = (u8)SPI_DR;
    if (spi_wait(0x80, 0x00) == 0) {
        return 0;
    }
    local_stop_service();
    return value;
}

static void nrf_begin(u8 command)
{
    if (nrf_fault != FAULT_NONE) {
        return;
    }
    PC_ODR &= (u8)~NRF_CSN_PIN;
    last_nrf_status = spi_transfer(command);
    /* Reserved STATUS bit 7 also detects a disconnected/pulled-up MISO. */
    if (nrf_fault == FAULT_NONE && (last_nrf_status & 0x80) != 0) {
        radio_fault(FAULT_STATUS);
    }
}

static void nrf_command(u8 command)
{
    nrf_begin(command);
    PC_ODR |= NRF_CSN_PIN;
}

static void nrf_write_register(u8 reg, u8 value)
{
    nrf_begin((u8)(NRF_W_REGISTER | reg));
    spi_transfer(value);
    PC_ODR |= NRF_CSN_PIN;
}

static u8 nrf_read_register(u8 reg)
{
    u8 value;
    nrf_begin(reg);
    value = spi_transfer(NRF_NOP);
    PC_ODR |= NRF_CSN_PIN;
    return value;
}

static u8 nrf_init_rx(void)
{
    u8 i;
    delay_ms(100); /* Module supply/POR settling; STOP remains serviced. */
    nrf_write_register(NRF_CONFIG, 0x0C);
    nrf_write_register(NRF_EN_AA, 0x01); /* Auto-ACK on pipe 0. */
    nrf_write_register(NRF_EN_RXADDR, 0x01); /* Pipe 0 only. */
    nrf_write_register(NRF_SETUP_AW, 0x03);
    nrf_write_register(NRF_SETUP_RETR, 0x13);
    nrf_write_register(NRF_RF_CH, NRF_CHANNEL);
    nrf_write_register(NRF_RF_SETUP, 0x06);
    nrf_write_register(NRF_DYNPD, 0x00);
    nrf_write_register(NRF_FEATURE, 0x00);
    nrf_write_register(NRF_RX_PW_P0, PAYLOAD_SIZE);
    nrf_begin(NRF_W_REGISTER | NRF_RX_ADDR_P0);
    for (i = 0; i < 5; ++i) {
        spi_transfer(rx_address[i]);
    }
    PC_ODR |= NRF_CSN_PIN;
    nrf_begin(NRF_W_REGISTER | NRF_TX_ADDR);
    for (i = 0; i < 5; ++i) {
        spi_transfer(rx_address[i]);
    }
    PC_ODR |= NRF_CSN_PIN;
    nrf_command(NRF_FLUSH_TX);
    nrf_command(NRF_FLUSH_RX);
    nrf_write_register(NRF_STATUS, 0x70);

    if (nrf_read_register(NRF_CONFIG) != 0x0C ||
        nrf_read_register(NRF_EN_AA) != 0x01 ||
        nrf_read_register(NRF_EN_RXADDR) != 0x01 ||
        nrf_read_register(NRF_SETUP_AW) != 0x03 ||
        nrf_read_register(NRF_SETUP_RETR) != 0x13 ||
        nrf_read_register(NRF_RF_CH) != NRF_CHANNEL ||
        nrf_read_register(NRF_RF_SETUP) != 0x06 ||
        nrf_read_register(NRF_DYNPD) != 0x00 ||
        nrf_read_register(NRF_FEATURE) != 0x00 ||
        nrf_read_register(NRF_RX_PW_P0) != PAYLOAD_SIZE) {
        radio_fault(FAULT_CONFIG);
        return 0;
    }
    nrf_begin(NRF_RX_ADDR_P0);
    for (i = 0; i < 5; ++i) {
        if (spi_transfer(NRF_NOP) != rx_address[i]) {
            radio_fault(FAULT_CONFIG);
            break;
        }
    }
    PC_ODR |= NRF_CSN_PIN;
    nrf_begin(NRF_TX_ADDR);
    for (i = 0; i < 5; ++i) {
        if (spi_transfer(NRF_NOP) != rx_address[i]) {
            radio_fault(FAULT_CONFIG);
            break;
        }
    }
    PC_ODR |= NRF_CSN_PIN;
    if (nrf_fault != FAULT_NONE) {
        return 0;
    }
    nrf_write_register(NRF_CONFIG, 0x0F); /* CRC16, powered PRX. */
    delay_ms(5);
    if (nrf_read_register(NRF_CONFIG) != 0x0F || nrf_fault != FAULT_NONE) {
        radio_fault(FAULT_CONFIG);
        return 0;
    }
    PD_ODR |= NRF_CE_PIN;
    delay_us(150); /* RX settling >=130 us. */
    return 1;
}

static void apply_packet(void)
{
    u8 command;
    u8 i;
    command = rx_payload[3];
    if (rx_payload[0] != 0x42 || rx_payload[1] != 0x5A ||
        rx_payload[2] != 0x02 || command > 2 ||
        rx_payload[4] != (u8)(command ^ 0xFF)) {
        ++invalid_packet_count;
        return;
    }
    for (i = 5; i < PAYLOAD_SIZE; ++i) {
        if (rx_payload[i] != 0) {
            ++invalid_packet_count;
            return;
        }
    }
    local_stop_service();
    ++valid_packet_count;
    link_age_ms = 0;
    link_state = LINK_CONNECTED;
    led_phase_ms = 0;
    link_led_update();
    if (command == 2) {
        return; /* Heartbeat cannot rearm a locally stopped alarm. */
    }
    last_command = command;
    if (command == 0) {
        alarm_stop();
    } else if (release_us >= RELEASE_US && (PD_IDR & STOP_PIN) != 0) {
        alarm_start();
    }
    /* A held/raw STOP always wins, including a transition during RX. */
    local_stop_service();
}

static void nrf_receive_poll(void)
{
    u8 packets;
    u8 fifo;
    u8 i;
    for (packets = 0; packets < 3 && nrf_ready != 0; ++packets) {
        local_stop_service();
        fifo = nrf_read_register(NRF_FIFO_STATUS);
        if (nrf_fault != FAULT_NONE) {
            return;
        }
        /* TX FIFO must remain empty in this RX-only app. This also
         * detects stuck-low MISO; reserved FIFO_STATUS bits stay zero. */
        if ((fifo & 0x8C) != 0 || (fifo & 0x10) == 0) {
            radio_fault(FAULT_STATUS);
            return;
        }
        if ((fifo & 0x01) != 0) {
            return;
        }
        nrf_begin(NRF_R_RX_PAYLOAD);
        for (i = 0; i < PAYLOAD_SIZE && nrf_fault == FAULT_NONE; ++i) {
            rx_payload[i] = spi_transfer(NRF_NOP);
        }
        PC_ODR |= NRF_CSN_PIN;
        if (nrf_fault != FAULT_NONE) {
            return;
        }
        ++rx_count;
        apply_packet();
        nrf_write_register(NRF_STATUS, 0x40); /* Clear RX_DR, poll FIFO. */
    }
}

void main(void)
{
    board_init();
    nrf_ready = nrf_init_rx();
    while (1) {
        local_stop_service();
        if (nrf_ready != 0) {
            nrf_receive_poll();
        }
        local_stop_service();
    }
}
