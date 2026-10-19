#include "st7789.h"

#define ST7789_TRANSFER_TIMEOUT_MS 250U
#define ST7789_DMA_ERRORS (DMA_LISR_FEIF3 | DMA_LISR_DMEIF3 | DMA_LISR_TEIF3)
#define ST7789_DMA_CLEAR (DMA_LIFCR_CFEIF3 | DMA_LIFCR_CDMEIF3 | \
                         DMA_LIFCR_CTEIF3 | DMA_LIFCR_CHTIF3 | DMA_LIFCR_CTCIF3)

static uint8_t stripe_active;
static uint32_t stripe_started;

static void ST7789_TransferError(void)
{
	ST7789_SPI_PORT.Instance->CR2 &= ~SPI_CR2_TXDMAEN;
	DMA2_Stream3->CR &= ~DMA_SxCR_EN;
	ST7789_SPI_PORT.Instance->CR1 &= ~SPI_CR1_SPE;
	ST7789_UnSelect();
	Error_Handler();
	/* Error_Handler is expected not to return; never resume a failed transfer. */
	for (;;) {}
}

static uint8_t ST7789_TimedOut(uint32_t started)
{
	return (uint32_t)(DWT->CYCCNT - started) >=
	       (SystemCoreClock / 1000U) * ST7789_TRANSFER_TIMEOUT_MS;
}

static void ST7789_StopDMA(void)
{
	uint32_t started = DWT->CYCCNT;
	DMA2_Stream3->CR &= ~DMA_SxCR_EN;
	while ((DMA2_Stream3->CR & DMA_SxCR_EN) != 0U) {
		if (ST7789_TimedOut(started)) {
			ST7789_TransferError();
		}
	}
}

static void ST7789_WaitSPI(uint32_t started)
{
	while ((ST7789_SPI_PORT.Instance->SR & SPI_SR_TXE) == 0U ||
	       (ST7789_SPI_PORT.Instance->SR & SPI_SR_BSY) != 0U) {
		if ((ST7789_SPI_PORT.Instance->SR & (SPI_SR_MODF | SPI_SR_FRE)) != 0U ||
		    ST7789_TimedOut(started)) {
			ST7789_TransferError();
		}
	}
	if ((ST7789_SPI_PORT.Instance->SR & (SPI_SR_MODF | SPI_SR_FRE)) != 0U) {
		ST7789_TransferError();
	}
}

void ST7789_WaitTransfer(void)
{
	if (stripe_active == 0U) {
		return;
	}

	for (;;) {
		uint32_t status = DMA2->LISR;
		if ((status & ST7789_DMA_ERRORS) != 0U ||
		    (ST7789_SPI_PORT.Instance->SR & (SPI_SR_MODF | SPI_SR_FRE)) != 0U) {
			ST7789_TransferError();
		}
		if ((status & DMA_LISR_TCIF3) != 0U) {
			break;
		}
		if (ST7789_TimedOut(stripe_started)) {
			ST7789_TransferError();
		}
	}

	ST7789_SPI_PORT.Instance->CR2 &= ~SPI_CR2_TXDMAEN;
	ST7789_StopDMA();
	/* DMA complete only means DR was written, not that the final bit left MOSI. */
	ST7789_WaitSPI(DWT->CYCCNT);
	ST7789_UnSelect();
	ST7789_SPI_PORT.Instance->CR1 &= ~SPI_CR1_SPE;
	/* Two-line TX also receives: reading DR then SR clears RXNE/OVR. */
	__HAL_SPI_CLEAR_OVRFLAG(&ST7789_SPI_PORT);
	ST7789_SPI_PORT.Instance->CR1 &= ~SPI_CR1_DFF;
	ST7789_SPI_PORT.Instance->CR1 |= SPI_CR1_SPE;
	DMA2->LIFCR = ST7789_DMA_CLEAR;
	stripe_active = 0U;
}

static void ST7789_Transmit(uint8_t *data, uint16_t size)
{
	if (HAL_SPI_Transmit(&ST7789_SPI_PORT, data, size,
	                     ST7789_TRANSFER_TIMEOUT_MS) != HAL_OK) {
		ST7789_TransferError();
	}
	ST7789_WaitSPI(DWT->CYCCNT);
}

/**
 * @brief Write command to ST7789 controller
 * @param cmd -> command to write
 * @return none
 */
static void ST7789_WriteCommand(uint8_t cmd)
{
	ST7789_Select();
	ST7789_DC_Clr();
	ST7789_Transmit(&cmd, sizeof(cmd));
	ST7789_UnSelect();
}

/**
 * @brief Write data to ST7789 controller
 * @param buff -> pointer of data buffer
 * @param buff_size -> size of the data buffer
 * @return none
 */
static void ST7789_WriteData(uint8_t *buff, size_t buff_size)
{
	ST7789_Select();
	ST7789_DC_Set();

	// split data in small chunks because HAL can't send more than 64K at once

	while (buff_size > 0) {
		uint16_t chunk_size = buff_size > 65535 ? 65535 : buff_size;
		ST7789_Transmit(buff, chunk_size);
		buff += chunk_size;
		buff_size -= chunk_size;
	}

	ST7789_UnSelect();
}
/**
 * @brief Write data to ST7789 controller, simplify for 8bit data.
 * data -> data to write
 * @return none
 */
static void ST7789_WriteSmallData(uint8_t data)
{
	ST7789_Select();
	ST7789_DC_Set();
	ST7789_Transmit(&data, sizeof(data));
	ST7789_UnSelect();
}

/**
 * @brief Set the rotation direction of the display
 * @param m -> rotation parameter(please refer it in st7789.h)
 * @return none
 */
void ST7789_SetRotation(uint8_t m)
{
	ST7789_WriteCommand(ST7789_MADCTL);	// MADCTL
	switch (m) {
	case 0:
		ST7789_WriteSmallData(ST7789_MADCTL_MX | ST7789_MADCTL_MY | ST7789_MADCTL_RGB);
		break;
	case 1:
		ST7789_WriteSmallData(ST7789_MADCTL_MY | ST7789_MADCTL_MV | ST7789_MADCTL_RGB);
		break;
	case 2:
		ST7789_WriteSmallData(ST7789_MADCTL_RGB);
		break;
	case 3:
		ST7789_WriteSmallData(ST7789_MADCTL_MX | ST7789_MADCTL_MV | ST7789_MADCTL_RGB);
		break;
	default:
		break;
	}
}

/**
 * @brief Set address of DisplayWindow
 * @param xi&yi -> coordinates of window
 * @return none
 */
static void ST7789_SetAddressWindow(uint16_t x0, uint16_t y0, uint16_t x1, uint16_t y1)
{
	ST7789_Select();
	uint16_t x_start = x0 + X_SHIFT, x_end = x1 + X_SHIFT;
	uint16_t y_start = y0 + Y_SHIFT, y_end = y1 + Y_SHIFT;
	
	/* Column Address set */
	ST7789_WriteCommand(ST7789_CASET); 
	{
		uint8_t data[] = {x_start >> 8, x_start & 0xFF, x_end >> 8, x_end & 0xFF};
		ST7789_WriteData(data, sizeof(data));
	}

	/* Row Address set */
	ST7789_WriteCommand(ST7789_RASET);
	{
		uint8_t data[] = {y_start >> 8, y_start & 0xFF, y_end >> 8, y_end & 0xFF};
		ST7789_WriteData(data, sizeof(data));
	}
	/* Write to RAM */
	ST7789_WriteCommand(ST7789_RAMWR);
	ST7789_UnSelect();
}

void ST7789_BlitStripe(uint16_t y, uint16_t rows, const uint16_t *pixels)
{
	ST7789_WaitTransfer();
	if (rows == 0U || y >= ST7789_HEIGHT) {
		return;
	}
	if (rows > ST7789_HEIGHT - y) {
		rows = ST7789_HEIGHT - y;
	}
	uint32_t count = (uint32_t)rows * ST7789_WIDTH;
	if (pixels == NULL || ((uintptr_t)pixels & 1U) != 0U || count > 65535U) {
		ST7789_TransferError();
	}

	ST7789_SetAddressWindow(0, y, ST7789_WIDTH - 1, y + rows - 1);
	ST7789_StopDMA();
	DMA2->LIFCR = ST7789_DMA_CLEAR;
	DMA2_Stream3->PAR = (uint32_t)&ST7789_SPI_PORT.Instance->DR;
	DMA2_Stream3->M0AR = (uint32_t)pixels;
	DMA2_Stream3->NDTR = count;
	/* Channel 3, memory-to-peripheral, halfwords, normal mode, no IRQs. */
	DMA2_Stream3->CR = (3U << DMA_SxCR_CHSEL_Pos) | DMA_SxCR_DIR_0 |
	                  DMA_SxCR_MINC | DMA_SxCR_PSIZE_0 | DMA_SxCR_MSIZE_0 |
	                  DMA_SxCR_PL_1;
	DMA2_Stream3->FCR = 0U;

	ST7789_Select();
	ST7789_DC_Set();
	ST7789_SPI_PORT.Instance->CR1 &= ~SPI_CR1_SPE;
	__HAL_SPI_CLEAR_OVRFLAG(&ST7789_SPI_PORT);
	/* 16-bit MSB-first shifts native RGB565 high byte first without a copy. */
	ST7789_SPI_PORT.Instance->CR1 &= ~SPI_CR1_LSBFIRST;
	ST7789_SPI_PORT.Instance->CR1 |= SPI_CR1_DFF | SPI_CR1_SPE;
	stripe_started = DWT->CYCCNT;
	stripe_active = 1U;
	__DMB();
	DMA2_Stream3->CR |= DMA_SxCR_EN;
	ST7789_SPI_PORT.Instance->CR2 |= SPI_CR2_TXDMAEN;
}

/**
 * @brief Initialize ST7789 controller
 * @param none
 * @return none
 */
void ST7789_Init(void)
{
	/* CYCCNT bounds polling even when the HAL millisecond tick is not advancing. */
	CoreDebug->DEMCR |= CoreDebug_DEMCR_TRCENA_Msk;
	DWT->CTRL |= DWT_CTRL_CYCCNTENA_Msk;
	ST7789_WaitTransfer();
	HAL_Delay(10);
    ST7789_RST_Clr();
    HAL_Delay(10);
    ST7789_RST_Set();
    HAL_Delay(20);

    ST7789_WriteCommand(ST7789_COLMOD);		//	Set color mode
    ST7789_WriteSmallData(ST7789_COLOR_MODE_16bit);
  	ST7789_WriteCommand(0xB2);				//	Porch control
	{
		uint8_t data[] = {0x0C, 0x0C, 0x00, 0x33, 0x33};
		ST7789_WriteData(data, sizeof(data));
	}
	ST7789_SetRotation(ST7789_ROTATION);	//	MADCTL (Display Rotation)
	
	/* Internal LCD Voltage generator settings */
    ST7789_WriteCommand(0XB7);				//	Gate Control
    ST7789_WriteSmallData(0x35);			//	Default value
    ST7789_WriteCommand(0xBB);				//	VCOM setting
    ST7789_WriteSmallData(0x19);			//	0.725v (default 0.75v for 0x20)
    ST7789_WriteCommand(0xC0);				//	LCMCTRL	
    ST7789_WriteSmallData (0x2C);			//	Default value
    ST7789_WriteCommand (0xC2);				//	VDV and VRH command Enable
    ST7789_WriteSmallData (0x01);			//	Default value
    ST7789_WriteCommand (0xC3);				//	VRH set
    ST7789_WriteSmallData (0x12);			//	+-4.45v (defalut +-4.1v for 0x0B)
    ST7789_WriteCommand (0xC4);				//	VDV set
    ST7789_WriteSmallData (0x20);			//	Default value
    ST7789_WriteCommand (0xC6);				//	Frame rate control in normal mode
    ST7789_WriteSmallData (0x0F);			//	Default value (60HZ)
    ST7789_WriteCommand (0xD0);				//	Power control
    ST7789_WriteSmallData (0xA4);			//	Default value
    ST7789_WriteSmallData (0xA1);			//	Default value
	/**************** Division line ****************/

	ST7789_WriteCommand(0xE0);
	{
		uint8_t data[] = {0xD0, 0x04, 0x0D, 0x11, 0x13, 0x2B, 0x3F, 0x54, 0x4C, 0x18, 0x0D, 0x0B, 0x1F, 0x23};
		ST7789_WriteData(data, sizeof(data));
	}

    ST7789_WriteCommand(0xE1);
	{
		uint8_t data[] = {0xD0, 0x04, 0x0C, 0x11, 0x13, 0x2C, 0x3F, 0x44, 0x51, 0x2F, 0x1F, 0x1F, 0x20, 0x23};
		ST7789_WriteData(data, sizeof(data));
	}
    ST7789_WriteCommand (ST7789_INVON);		//	Inversion ON
	ST7789_WriteCommand (ST7789_SLPOUT);	//	Out of sleep mode
	HAL_Delay(120);	/* SLPOUT requires 120 ms before subsequent commands. */
  	ST7789_WriteCommand (ST7789_NORON);		//	Normal Display on
  	ST7789_WriteCommand (ST7789_DISPON);	//	Main screen turned on	

	HAL_Delay(50);
}

