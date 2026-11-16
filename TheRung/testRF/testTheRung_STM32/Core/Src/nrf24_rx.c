/* Receive-only adaptation of the SPI/register sequence demonstrated in
 * stm32_hal_nrf24_library-main/NRF24.c and examples/TX_RX/main_rx.c.
 * F411 HAL, static payload, no Auto-ACK, no TX payload commands.
 */
#include "nrf24_rx.h"
#include "main.h"
#include <string.h>

#define REG_CONFIG       0x00U
#define REG_EN_AA        0x01U
#define REG_EN_RXADDR    0x02U
#define REG_SETUP_AW     0x03U
#define REG_SETUP_RETR   0x04U
#define REG_RF_CH        0x05U
#define REG_RF_SETUP     0x06U
#define REG_STATUS       0x07U
#define REG_RX_ADDR_P0   0x0AU
#define REG_RX_PW_P0     0x11U
#define REG_FIFO_STATUS  0x17U
#define REG_DYNPD        0x1CU
#define REG_FEATURE      0x1DU
#define CMD_W_REGISTER   0x20U
#define CMD_R_RX_PAYLOAD 0x61U
#define CMD_FLUSH_TX     0xE1U
#define CMD_FLUSH_RX     0xE2U
#define CMD_NOP          0xFFU
#define RX_EMPTY         0x01U
#define SPI_TIMEOUT_MS   10U

static SPI_HandleTypeDef *radio_spi;
static const uint8_t rx_address[5] = {0x45, 0x55, 0x67, 0x10, 0x21};

static void csn(GPIO_PinState level)
{
    HAL_GPIO_WritePin(NRF_CSN_GPIO_Port, NRF_CSN_Pin, level);
}

static HAL_StatusTypeDef command(uint8_t cmd)
{
    uint8_t status = 0xFFU;
    csn(GPIO_PIN_RESET);
    HAL_StatusTypeDef result = HAL_SPI_TransmitReceive(radio_spi, &cmd, &status,
                                                      1U, SPI_TIMEOUT_MS);
    csn(GPIO_PIN_SET);
    /* STATUS bit 7 must be zero; reject a floating/disconnected MISO=0xFF. */
    return (result == HAL_OK && (status & 0x80U) == 0U) ? HAL_OK : HAL_ERROR;
}

static HAL_StatusTypeDef write_bytes(uint8_t reg, const uint8_t *data, uint16_t size)
{
    uint8_t cmd = CMD_W_REGISTER | reg;
    csn(GPIO_PIN_RESET);
    HAL_StatusTypeDef result = HAL_SPI_Transmit(radio_spi, &cmd, 1U, SPI_TIMEOUT_MS);
    if (result == HAL_OK) {
        result = HAL_SPI_Transmit(radio_spi, data, size, SPI_TIMEOUT_MS);
    }
    csn(GPIO_PIN_SET);
    return result;
}

static HAL_StatusTypeDef write_reg(uint8_t reg, uint8_t value)
{
    return write_bytes(reg, &value, 1U);
}

static HAL_StatusTypeDef read_bytes(uint8_t reg, uint8_t *data, uint16_t size)
{
    uint8_t status = 0xFFU;
    csn(GPIO_PIN_RESET);
    HAL_StatusTypeDef result = HAL_SPI_TransmitReceive(radio_spi, &reg, &status,
                                                      1U, SPI_TIMEOUT_MS);
    if (result == HAL_OK && (status & 0x80U) == 0U) {
        result = HAL_SPI_Receive(radio_spi, data, size, SPI_TIMEOUT_MS);
    } else {
        result = HAL_ERROR;
    }
    csn(GPIO_PIN_SET);
    return result;
}

static HAL_StatusTypeDef verify_reg(uint8_t reg, uint8_t expected)
{
    uint8_t actual = 0xFFU;
    return (read_bytes(reg, &actual, 1U) == HAL_OK && actual == expected)
           ? HAL_OK : HAL_ERROR;
}

HAL_StatusTypeDef NRF24_RX_Init(SPI_HandleTypeDef *spi)
{
    uint8_t address_readback[5] = {0};
    radio_spi = spi;
    HAL_GPIO_WritePin(NRF_CE_GPIO_Port, NRF_CE_Pin, GPIO_PIN_RESET);
    csn(GPIO_PIN_SET);
    HAL_Delay(100U);

    /* Always set configuration explicitly: resetting the MCU alone does not
     * reset a separately powered radio. Power down before changing registers.
     */
    if (write_reg(REG_CONFIG, 0x0CU) != HAL_OK ||
        write_reg(REG_EN_AA, 0x00U) != HAL_OK ||
        write_reg(REG_EN_RXADDR, 0x01U) != HAL_OK ||
        write_reg(REG_SETUP_AW, 0x03U) != HAL_OK ||
        write_reg(REG_SETUP_RETR, 0x00U) != HAL_OK ||
        write_reg(REG_RF_CH, NRF24_RX_CHANNEL) != HAL_OK ||
        write_reg(REG_RF_SETUP, 0x06U) != HAL_OK ||
        write_reg(REG_DYNPD, 0x00U) != HAL_OK ||
        write_reg(REG_FEATURE, 0x00U) != HAL_OK ||
        write_reg(REG_RX_PW_P0, NRF24_RX_PAYLOAD_SIZE) != HAL_OK ||
        write_bytes(REG_RX_ADDR_P0, rx_address, sizeof(rx_address)) != HAL_OK ||
        command(CMD_FLUSH_TX) != HAL_OK ||
        command(CMD_FLUSH_RX) != HAL_OK ||
        write_reg(REG_STATUS, 0x70U) != HAL_OK) {
        return HAL_ERROR;
    }

    if (verify_reg(REG_CONFIG, 0x0CU) != HAL_OK ||
        verify_reg(REG_EN_AA, 0x00U) != HAL_OK ||
        verify_reg(REG_EN_RXADDR, 0x01U) != HAL_OK ||
        verify_reg(REG_SETUP_AW, 0x03U) != HAL_OK ||
        verify_reg(REG_RF_CH, NRF24_RX_CHANNEL) != HAL_OK ||
        verify_reg(REG_RF_SETUP, 0x06U) != HAL_OK ||
        verify_reg(REG_RX_PW_P0, NRF24_RX_PAYLOAD_SIZE) != HAL_OK ||
        verify_reg(REG_DYNPD, 0x00U) != HAL_OK ||
        verify_reg(REG_FEATURE, 0x00U) != HAL_OK ||
        read_bytes(REG_RX_ADDR_P0, address_readback, sizeof(address_readback)) != HAL_OK ||
        memcmp(address_readback, rx_address, sizeof(rx_address)) != 0) {
        return HAL_ERROR;
    }

    /* PWR_UP=1, PRIM_RX=1, EN_CRC=1, CRCO=1. Never enter PTX while powered. */
    if (write_reg(REG_CONFIG, 0x0FU) != HAL_OK) {
        return HAL_ERROR;
    }
    HAL_Delay(5U);
    if (verify_reg(REG_CONFIG, 0x0FU) != HAL_OK) {
        return HAL_ERROR;
    }
    HAL_GPIO_WritePin(NRF_CE_GPIO_Port, NRF_CE_Pin, GPIO_PIN_SET);
    HAL_Delay(1U); /* RX settling >= 130 us; no microsecond timer needed. */
    return HAL_OK;
}

NRF24_RX_Result NRF24_RX_Read(uint8_t payload[NRF24_RX_PAYLOAD_SIZE])
{
    uint8_t fifo = 0U;
    if (read_bytes(REG_FIFO_STATUS, &fifo, 1U) != HAL_OK) {
        return NRF24_RX_ERROR;
    }
    if ((fifo & RX_EMPTY) != 0U) {
        return NRF24_RX_EMPTY;
    }

    if (read_bytes(CMD_R_RX_PAYLOAD, payload, NRF24_RX_PAYLOAD_SIZE) != HAL_OK ||
        write_reg(REG_STATUS, 0x40U) != HAL_OK) {
        return NRF24_RX_ERROR;
    }
    /* FIFO_STATUS, not RX_DR alone, is the source of truth. A packet arriving
     * while RX_DR is cleared will still be read on the next poll.
     */
    return NRF24_RX_PACKET;
}
