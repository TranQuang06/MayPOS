/*
 * STM8S103F3P6 / Cosmic: NRF24L01(+) transmit-only example.
 * No STM32 HAL or STM8 Standard Peripheral Library required.
 * Wiring and debugger notes: README.md.
 */
#include <iostm8s103.h>

typedef unsigned char u8;
typedef unsigned int u16; /* Cosmic STM8: 16 bits. */

#define NRF_CHANNEL         76
#define NRF_PAYLOAD_SIZE    32
#define NRF_CE_PIN          0x04 /* PD2 */
#define NRF_CSN_PIN         0x10 /* PC4 */

#define NRF_CONFIG          0x00
#define NRF_EN_AA           0x01
#define NRF_EN_RXADDR       0x02
#define NRF_SETUP_AW        0x03
#define NRF_SETUP_RETR      0x04
#define NRF_RF_CH           0x05
#define NRF_RF_SETUP        0x06
#define NRF_STATUS          0x07
#define NRF_TX_ADDR         0x10
#define NRF_DYNPD           0x1C
#define NRF_FEATURE         0x1D

#define NRF_W_REGISTER      0x20
#define NRF_W_TX_PAYLOAD    0xA0
#define NRF_FLUSH_TX        0xE1
#define NRF_FLUSH_RX        0xE2
#define NRF_NOP             0xFF
#define NRF_TX_DS           0x20
#define NRF_MAX_RT          0x10
#define NRF_IRQ_FLAGS       0x70

#define TX_OK               0
#define TX_TIMEOUT          1
#define TX_MAX_RETRIES      2
#define TX_NOT_READY        3

/* Inspect these variables in STVD; TX_OK means sent, not received. */
volatile u8 nrf_ready = 0;
volatile u8 last_tx_result = TX_NOT_READY;
volatile u8 last_nrf_status = 0;
volatile u16 tx_count = 0;

static const u8 tx_address[5] = {0x45, 0x55, 0x67, 0x10, 0x21};
/* Fixed-width packet: text + terminating NUL + zero padding to 32 bytes. */
static const u8 tx_payload[NRF_PAYLOAD_SIZE] = "Hello World...";

static void board_init(void)
{
    /* Reset starts on HSI. Remove the default /8 divider: CPU = 16 MHz. */
    CLK_ICKCR |= 0x01;
    while ((CLK_ICKCR & 0x02) == 0) {
    }
    CLK_CKDIVR = 0x00;
    CLK_PCKENR1 |= 0x12; /* SPI and TIM4 clocks. */

    /* Set idle levels before enabling push-pull outputs. */
    PD_ODR &= (u8)~NRF_CE_PIN;
    PD_DDR |= NRF_CE_PIN;
    PD_CR1 |= NRF_CE_PIN;
    PD_CR2 &= (u8)~NRF_CE_PIN;

    PC_ODR = (char)((PC_ODR & (u8)~0x60) | NRF_CSN_PIN);
    PC_DDR = (char)((PC_DDR & (u8)~0x80) | 0x70);
    PC_CR1 = (char)((PC_CR1 & (u8)~0x80) | 0x70);
    PC_CR2 = (char)((PC_CR2 & (u8)~0x90) | 0x60);
    /* PC4=CSN, PC5=SCK, PC6=MOSI; PC7=MISO floating input. */

    SPI_CR1 = 0x00;
    SPI_CR2 = 0x03; /* Software NSS, internal NSS high (master). */
    SPI_ICR = 0x00;
    SPI_CR1 = 0x5C; /* Enable, master, MSB first, mode 0, 16 MHz/16. */

    TIM4_CR1 = 0x00;
    TIM4_IER = 0x00; /* Polling only; interrupt vector table unchanged. */
    TIM4_PSCR = 4;   /* 16 MHz / 2^4 = 1 MHz: one tick per us. */
    TIM4_ARR = 255;
    TIM4_EGR = 0x01; /* Load prescaler now. */
    TIM4_SR = 0x00;
    TIM4_CR1 = 0x01;
}

/* Only call with 1..250 us: TIM4 is an 8-bit counter. */
static void delay_us(u8 us)
{
    TIM4_CNTR = 0;
    while ((u8)TIM4_CNTR < us) {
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

static u8 spi_transfer(u8 value)
{
    while ((SPI_SR & 0x02) == 0) { /* TXE */
    }
    SPI_DR = value;
    while ((SPI_SR & 0x01) == 0) { /* RXNE */
    }
    value = (u8)SPI_DR;
    while ((SPI_SR & 0x80) != 0) { /* BSY: finish before raising CSN. */
    }
    return value;
}

static u8 nrf_command(u8 command)
{
    u8 status;
    PC_ODR &= (u8)~NRF_CSN_PIN;
    status = spi_transfer(command);
    PC_ODR |= NRF_CSN_PIN;
    return status;
}

static void nrf_write_register(u8 reg, u8 value)
{
    PC_ODR &= (u8)~NRF_CSN_PIN;
    spi_transfer((u8)(NRF_W_REGISTER | reg));
    spi_transfer(value);
    PC_ODR |= NRF_CSN_PIN;
}

static u8 nrf_read_register(u8 reg)
{
    u8 value;
    PC_ODR &= (u8)~NRF_CSN_PIN;
    spi_transfer(reg); /* R_REGISTER = 0x00. */
    value = spi_transfer(NRF_NOP);
    PC_ODR |= NRF_CSN_PIN;
    return value;
}

static u8 nrf_init_tx(void)
{
    u8 i;

    PD_ODR &= (u8)~NRF_CE_PIN;
    PC_ODR |= NRF_CSN_PIN;
    delay_ms(100); /* Allow module supply / power-on reset to settle. */

    nrf_write_register(NRF_CONFIG, 0x0C); /* Power down, PTX, CRC 2 bytes. */
    nrf_write_register(NRF_EN_AA, 0x00); /* No ACK: no receiver required. */
    nrf_write_register(NRF_EN_RXADDR, 0x00);
    nrf_write_register(NRF_SETUP_AW, 0x03); /* 5-byte address. */
    nrf_write_register(NRF_SETUP_RETR, 0x00);
    nrf_write_register(NRF_RF_CH, NRF_CHANNEL);
    nrf_write_register(NRF_RF_SETUP, 0x06); /* 1 Mbps, 0 dBm. */
    nrf_write_register(NRF_DYNPD, 0x00);
    nrf_write_register(NRF_FEATURE, 0x00); /* Static payload, no ACK payload. */

    PC_ODR &= (u8)~NRF_CSN_PIN;
    spi_transfer(NRF_W_REGISTER | NRF_TX_ADDR);
    for (i = 0; i < 5; ++i) {
        spi_transfer(tx_address[i]); /* Least significant address byte first. */
    }
    PC_ODR |= NRF_CSN_PIN;

    nrf_command(NRF_FLUSH_TX);
    nrf_command(NRF_FLUSH_RX);
    nrf_write_register(NRF_STATUS, NRF_IRQ_FLAGS); /* Write 1 to clear. */

    /* Detect missing module / broken SPI before claiming it is ready. */
    if (nrf_read_register(NRF_RF_CH) != NRF_CHANNEL ||
        nrf_read_register(NRF_SETUP_AW) != 0x03 ||
        nrf_read_register(NRF_RF_SETUP) != 0x06 ||
        nrf_read_register(NRF_EN_AA) != 0x00 ||
        nrf_read_register(NRF_CONFIG) != 0x0C) {
        return 0;
    }

    nrf_write_register(NRF_CONFIG, 0x0E); /* PWR_UP=1, PRIM_RX=0. */
    delay_ms(5); /* Standby-I startup requires at least 1.5 ms. */
    return (u8)(nrf_read_register(NRF_CONFIG) == 0x0E);
}

static u8 nrf_send_hello(void)
{
    u8 i;
    u8 result;

    PD_ODR &= (u8)~NRF_CE_PIN;
    nrf_write_register(NRF_STATUS, NRF_IRQ_FLAGS);

    PC_ODR &= (u8)~NRF_CSN_PIN;
    spi_transfer(NRF_W_TX_PAYLOAD);
    for (i = 0; i < NRF_PAYLOAD_SIZE; ++i) {
        spi_transfer(tx_payload[i]);
    }
    PC_ODR |= NRF_CSN_PIN;

    PD_ODR |= NRF_CE_PIN;
    delay_us(20); /* CE >= 10 us starts one packet. */
    PD_ODR &= (u8)~NRF_CE_PIN;

    result = TX_TIMEOUT;
    for (i = 0; i < 100; ++i) {
        last_nrf_status = nrf_command(NRF_NOP);
        if ((last_nrf_status & NRF_MAX_RT) != 0) {
            result = TX_MAX_RETRIES;
            break;
        }
        if ((last_nrf_status & NRF_TX_DS) != 0 &&
            (last_nrf_status & 0x80) == 0) {
            /* STATUS bit 7 is reserved/zero; reject disconnected MISO=0xFF. */
            result = TX_OK;
            break;
        }
        delay_us(100);
    }

    nrf_write_register(NRF_STATUS, NRF_IRQ_FLAGS);
    if (result != TX_OK) {
        nrf_command(NRF_FLUSH_TX);
    }
    return result;
}

void main(void)
{
    board_init();
    nrf_ready = nrf_init_tx();
    if (nrf_ready == 0) {
        /* Fix power/wiring, then reset; inspect nrf_ready in STVD. */
        while (1) {
        }
    }

    while (1) {
        last_tx_result = nrf_send_hello();
        if (last_tx_result == TX_OK) {
            ++tx_count;
        }
        delay_ms(1000);
    }
}