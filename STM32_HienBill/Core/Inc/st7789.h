#ifndef BILL_ST7789_H
#define BILL_ST7789_H
#include "main.h"

/* Transport/init/stripe implementation reused from SPI_TFT7789; benchmark and
 * unused drawing/font APIs intentionally excluded from the bill firmware. */
extern SPI_HandleTypeDef hspi1;
#define ST7789_SPI_PORT hspi1
#define ST7789_WIDTH 172U
#define ST7789_HEIGHT 320U
#define X_SHIFT 34U
#define Y_SHIFT 0U
#define ST7789_ROTATION 2U
#define BLACK 0x0000U
#define WHITE 0xFFFFU
#define ST7789_MADCTL 0x36U
#define ST7789_MADCTL_MX 0x40U
#define ST7789_MADCTL_MY 0x80U
#define ST7789_MADCTL_MV 0x20U
#define ST7789_MADCTL_RGB 0x00U
#define ST7789_CASET 0x2AU
#define ST7789_RASET 0x2BU
#define ST7789_RAMWR 0x2CU
#define ST7789_COLMOD 0x3AU
#define ST7789_COLOR_MODE_16bit 0x55U
#define ST7789_INVON 0x21U
#define ST7789_SLPOUT 0x11U
#define ST7789_NORON 0x13U
#define ST7789_DISPON 0x29U
#define ST7789_RST_Clr() HAL_GPIO_WritePin(TFT_RST_GPIO_Port, TFT_RST_Pin, GPIO_PIN_RESET)
#define ST7789_RST_Set() HAL_GPIO_WritePin(TFT_RST_GPIO_Port, TFT_RST_Pin, GPIO_PIN_SET)
#define ST7789_DC_Clr() HAL_GPIO_WritePin(TFT_DC_GPIO_Port, TFT_DC_Pin, GPIO_PIN_RESET)
#define ST7789_DC_Set() HAL_GPIO_WritePin(TFT_DC_GPIO_Port, TFT_DC_Pin, GPIO_PIN_SET)
#define ST7789_Select() do { ST7789_WaitTransfer(); HAL_GPIO_WritePin(TFT_CS_GPIO_Port, TFT_CS_Pin, GPIO_PIN_RESET); } while (0)
#define ST7789_UnSelect() HAL_GPIO_WritePin(TFT_CS_GPIO_Port, TFT_CS_Pin, GPIO_PIN_SET)
void ST7789_Init(void);
void ST7789_SetRotation(uint8_t rotation);
void ST7789_BlitStripe(uint16_t y, uint16_t rows, const uint16_t *pixels);
void ST7789_WaitTransfer(void);
#endif
