/* PTX adaptation of the hardware-tested nrf24_rx.c register sequence.
 * STM32F103 SPI1 HAL, 1 Mbps, CRC16, fixed 32 bytes, pipe-0 Auto-ACK.
 */
#include "nrf24_tx.h"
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
#define REG_TX_ADDR      0x10U
#define REG_RX_PW_P0     0x11U
#define REG_DYNPD        0x1CU
#define REG_FEATURE      0x1DU
#define CMD_W_REGISTER   0x20U
#define CMD_W_TX_PAYLOAD 0xA0U
#define CMD_FLUSH_TX     0xE1U
#define CMD_FLUSH_RX     0xE2U
#define CMD_NOP          0xFFU
#define STATUS_TX_DS     0x20U
#define STATUS_MAX_RT    0x10U
#define SPI_TIMEOUT_MS   10U
#define TX_TIMEOUT_MS    20U

volatile uint8_t nrf_ready = 0U;
volatile HAL_StatusTypeDef last_tx_result = HAL_ERROR;
volatile uint8_t last_nrf_status = 0xFFU;
volatile uint32_t tx_count = 0U;
volatile uint8_t last_command = 0xFFU;

static SPI_HandleTypeDef *radio_spi;
static const uint8_t tx_address[5] = {0x45, 0x55, 0x67, 0x10, 0x21};

static void csn(GPIO_PinState level)
{
    HAL_GPIO_WritePin(NRF_CSN_GPIO_Port, NRF_CSN_Pin, level);
}

static HAL_StatusTypeDef begin_command(uint8_t cmd)
{
    uint8_t status = 0xFFU;
    HAL_StatusTypeDef result = HAL_SPI_TransmitReceive(radio_spi, &cmd, &status,
                                                       1U, SPI_TIMEOUT_MS);
    last_nrf_status = status;
    /* Bit 7 is always zero; reject disconnected/floating MISO=0xFF. */
    return (result == HAL_OK && (status & 0x80U) == 0U) ? HAL_OK : HAL_ERROR;
}

static HAL_StatusTypeDef command(uint8_t cmd)
{
    csn(GPIO_PIN_RESET);
    HAL_StatusTypeDef result = begin_command(cmd);
    csn(GPIO_PIN_SET);
    return result;
}

static HAL_StatusTypeDef write_bytes(uint8_t cmd, const uint8_t *data, uint16_t size)
{
    csn(GPIO_PIN_RESET);
    HAL_StatusTypeDef result = begin_command(cmd);
    if (result == HAL_OK) {
        result = HAL_SPI_Transmit(radio_spi, data, size, SPI_TIMEOUT_MS);
    }
    csn(GPIO_PIN_SET);
    return result;
}

static HAL_StatusTypeDef write_reg(uint8_t reg, uint8_t value)
{
    return write_bytes(CMD_W_REGISTER | reg, &value, 1U);
}

static HAL_StatusTypeDef read_bytes(uint8_t reg, uint8_t *data, uint16_t size)
{
    csn(GPIO_PIN_RESET);
    HAL_StatusTypeDef result = begin_command(reg);
    if (result == HAL_OK) {
        result = HAL_SPI_Receive(radio_spi, data, size, SPI_TIMEOUT_MS);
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

HAL_StatusTypeDef NRF24_TX_Init(SPI_HandleTypeDef *spi)
{
    uint8_t address_readback[5] = {0};
    radio_spi = spi;
    nrf_ready = 0U;
    last_tx_result = HAL_ERROR;
    HAL_GPIO_WritePin(NRF_CE_GPIO_Port, NRF_CE_Pin, GPIO_PIN_RESET);
    csn(GPIO_PIN_SET);
    if (spi == NULL || HAL_SPI_GetState(spi) != HAL_SPI_STATE_READY) {
        return HAL_ERROR;
    }
    HAL_Delay(100U);

    /* MCU reset does not reset a separately powered radio. Power it down
     * before explicitly replacing every parameter relevant to this link.
     */
    if (write_reg(REG_CONFIG, 0x0CU) != HAL_OK ||
        write_reg(REG_EN_AA, 0x01U) != HAL_OK ||
        write_reg(REG_EN_RXADDR, 0x01U) != HAL_OK ||
        write_reg(REG_SETUP_AW, 0x03U) != HAL_OK ||
        write_reg(REG_SETUP_RETR, 0x13U) != HAL_OK ||
        write_reg(REG_RF_CH, NRF24_TX_CHANNEL) != HAL_OK ||
        write_reg(REG_RF_SETUP, 0x06U) != HAL_OK ||
        write_reg(REG_DYNPD, 0x00U) != HAL_OK ||
        write_reg(REG_FEATURE, 0x00U) != HAL_OK ||
        write_reg(REG_RX_PW_P0, NRF24_TX_PAYLOAD_SIZE) != HAL_OK ||
        write_bytes(CMD_W_REGISTER | REG_RX_ADDR_P0, tx_address, sizeof(tx_address)) != HAL_OK ||
        write_bytes(CMD_W_REGISTER | REG_TX_ADDR, tx_address, sizeof(tx_address)) != HAL_OK ||
        command(CMD_FLUSH_TX) != HAL_OK ||
        command(CMD_FLUSH_RX) != HAL_OK ||
        write_reg(REG_STATUS, 0x70U) != HAL_OK) {
        return HAL_ERROR;
    }

    if (verify_reg(REG_CONFIG, 0x0CU) != HAL_OK ||
        verify_reg(REG_EN_AA, 0x01U) != HAL_OK ||
        verify_reg(REG_EN_RXADDR, 0x01U) != HAL_OK ||
        verify_reg(REG_SETUP_AW, 0x03U) != HAL_OK ||
        verify_reg(REG_SETUP_RETR, 0x13U) != HAL_OK ||
        verify_reg(REG_RF_CH, NRF24_TX_CHANNEL) != HAL_OK ||
        verify_reg(REG_RF_SETUP, 0x06U) != HAL_OK ||
        verify_reg(REG_RX_PW_P0, NRF24_TX_PAYLOAD_SIZE) != HAL_OK ||
        verify_reg(REG_DYNPD, 0x00U) != HAL_OK ||
        verify_reg(REG_FEATURE, 0x00U) != HAL_OK ||
        read_bytes(REG_RX_ADDR_P0, address_readback, sizeof(address_readback)) != HAL_OK ||
        memcmp(address_readback, tx_address, sizeof(tx_address)) != 0 ||
        read_bytes(REG_TX_ADDR, address_readback, sizeof(address_readback)) != HAL_OK ||
        memcmp(address_readback, tx_address, sizeof(tx_address)) != 0 ||
        write_reg(REG_CONFIG, 0x0EU) != HAL_OK) {
        return HAL_ERROR;
    }
    HAL_Delay(5U);
    if (verify_reg(REG_CONFIG, 0x0EU) != HAL_OK) {
        return HAL_ERROR;
    }
    nrf_ready = 1U;
    return HAL_OK;
}

HAL_StatusTypeDef NRF24_TX_SendCommand(uint8_t requested_command)
{
    uint8_t payload[NRF24_TX_PAYLOAD_SIZE] = {0};
    HAL_StatusTypeDef result = HAL_ERROR;
    uint32_t started;
    if (requested_command <= NRF24_COMMAND_ON) {
        last_command = requested_command;
    }
    last_tx_result = HAL_ERROR;
    if (nrf_ready == 0U || requested_command > NRF24_COMMAND_HEARTBEAT) {
        return HAL_ERROR;
    }
    payload[0] = 0x42U;
    payload[1] = 0x5AU;
    payload[2] = 0x02U;
    payload[3] = requested_command;
    payload[4] = requested_command ^ 0xFFU;

    if (command(CMD_FLUSH_TX) != HAL_OK ||
        write_reg(REG_STATUS, 0x70U) != HAL_OK ||
        write_bytes(CMD_W_TX_PAYLOAD, payload, sizeof(payload)) != HAL_OK) {
        goto failed;
    }
    HAL_GPIO_WritePin(NRF_CE_GPIO_Port, NRF_CE_Pin, GPIO_PIN_SET);
    HAL_Delay(1U); /* CE >= 10 us; exactly one payload is queued. */
    HAL_GPIO_WritePin(NRF_CE_GPIO_Port, NRF_CE_Pin, GPIO_PIN_RESET);

    started = HAL_GetTick();
    do {
        if (command(CMD_NOP) != HAL_OK) {
            goto failed;
        }
        if ((last_nrf_status & STATUS_MAX_RT) != 0U) {
            /* No peer is normal: discard this packet, then try only the next
             * button command or scheduled heartbeat. Cleanup errors are faults.
             */
            if (write_reg(REG_STATUS, 0x70U) != HAL_OK ||
                command(CMD_FLUSH_TX) != HAL_OK) {
                goto failed;
            }
            return HAL_ERROR;
        }
        if ((last_nrf_status & STATUS_TX_DS) != 0U) {
            if (write_reg(REG_STATUS, STATUS_TX_DS) != HAL_OK) {
                goto failed;
            }
            ++tx_count;
            last_tx_result = HAL_OK;
            return HAL_OK;
        }
    } while ((uint32_t)(HAL_GetTick() - started) < TX_TIMEOUT_MS);
    result = HAL_TIMEOUT;

failed:
    HAL_GPIO_WritePin(NRF_CE_GPIO_Port, NRF_CE_Pin, GPIO_PIN_RESET);
    nrf_ready = 0U;
    last_tx_result = result;
    return result;
}
