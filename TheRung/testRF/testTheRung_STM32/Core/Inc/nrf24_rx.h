#ifndef NRF24_RX_H
#define NRF24_RX_H

#include "stm32f4xx_hal.h"

#define NRF24_RX_PAYLOAD_SIZE 32U
#define NRF24_RX_CHANNEL      76U

typedef enum {
    NRF24_RX_ERROR = -1,
    NRF24_RX_EMPTY = 0,
    NRF24_RX_PACKET = 1
} NRF24_RX_Result;

/* CE/CSN pins are defined in main.h. Init leaves CE high in PRX mode.
 * Auto-ACK is disabled: this driver never transmits RF packets.
 * On failure, CE stays low. Caller must reset/reinitialize to try again.
 */
HAL_StatusTypeDef NRF24_RX_Init(SPI_HandleTypeDef *spi);

/* Read one fixed 32-byte packet if present; call again to drain RX FIFO.
 * Buffer is only valid on NRF24_RX_PACKET. No string terminator is added.
 */
NRF24_RX_Result NRF24_RX_Read(uint8_t payload[NRF24_RX_PAYLOAD_SIZE]);

#endif
