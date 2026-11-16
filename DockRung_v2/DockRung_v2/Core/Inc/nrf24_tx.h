#ifndef NRF24_TX_H
#define NRF24_TX_H

#include "stm32f1xx_hal.h"

#define NRF24_TX_PAYLOAD_SIZE 32U
#define NRF24_TX_CHANNEL      76U
#define NRF24_COMMAND_OFF     0U
#define NRF24_COMMAND_ON      1U
#define NRF24_COMMAND_HEARTBEAT 2U

/* Debugger-visible state. TX success means a receiver radio ACK, not application
 * alarm confirmation. tx_count counts all ACKed packets, including heartbeats.
 * last_command starts at 0xFF and records only requested ON/OFF commands.
 */
extern volatile uint8_t nrf_ready;
extern volatile HAL_StatusTypeDef last_tx_result;
extern volatile uint8_t last_nrf_status;
extern volatile uint32_t tx_count;
extern volatile uint8_t last_command;

/* Init explicitly configures PTX, CRC16, fixed payload, pipe-0 Auto-ACK and
 * 500 us / 3 hardware retries. CE pulses once per SendCommand; no software resend.
 * SendCommand accepts OFF, ON or HEARTBEAT. MAX_RT returns HAL_ERROR while
 * retaining nrf_ready; SPI/config faults and completion timeout clear nrf_ready
 * until explicit reinitialization/reset. A completion timeout returns HAL_TIMEOUT.
 */
HAL_StatusTypeDef NRF24_TX_Init(SPI_HandleTypeDef *spi);
HAL_StatusTypeDef NRF24_TX_SendCommand(uint8_t command);

#endif
