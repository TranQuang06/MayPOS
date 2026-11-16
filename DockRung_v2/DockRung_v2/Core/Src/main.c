/* USER CODE BEGIN Header */
/**
  ******************************************************************************
  * @file           : main.c
  * @brief          : Main program body
  ******************************************************************************
  * @attention
  *
  * Copyright (c) 2026 STMicroelectronics.
  * All rights reserved.
  *
  * This software is licensed under terms that can be found in the LICENSE file
  * in the root directory of this software component.
  * If no LICENSE file comes with this software, it is provided AS-IS.
  *
  ******************************************************************************
  */
/* USER CODE END Header */
/* Includes ------------------------------------------------------------------*/
#include "main.h"

/* Private includes ----------------------------------------------------------*/
/* USER CODE BEGIN Includes */
#include "nrf24_tx.h"

/* USER CODE END Includes */

/* Private typedef -----------------------------------------------------------*/
/* USER CODE BEGIN PTD */
typedef struct {
  uint32_t changed_at;
  uint8_t candidate_pressed;
  uint8_t stable_pressed;
  uint8_t armed;
} Button;

/* USER CODE END PTD */

/* Private define ------------------------------------------------------------*/
/* USER CODE BEGIN PD */
#define BUTTON_DEBOUNCE_MS 20U
#define HEARTBEAT_INTERVAL_MS 500U
#define LINK_TIMEOUT_MS 2000U
#define LINK_WAITING 0U
#define LINK_CONNECTED 1U
#define LINK_LOST 2U
#define LINK_RADIO_FAULT 3U

/* USER CODE END PD */

/* Private macro -------------------------------------------------------------*/
/* USER CODE BEGIN PM */

/* USER CODE END PM */

/* Private variables ---------------------------------------------------------*/

SPI_HandleTypeDef hspi1;

/* USER CODE BEGIN PV */
static Button button_a;
static Button button_b;
volatile uint8_t link_state = LINK_WAITING;
static uint8_t link_seen;
static uint32_t link_activity_at;
static uint32_t heartbeat_at;
static uint32_t led_phase_at;

/* USER CODE END PV */

/* Private function prototypes -----------------------------------------------*/
void SystemClock_Config(void);
static void MX_GPIO_Init(void);
static void MX_SPI1_Init(void);
/* USER CODE BEGIN PFP */

/* USER CODE END PFP */

/* Private user code ---------------------------------------------------------*/
/* USER CODE BEGIN 0 */
static void Button_Init(Button *button, uint8_t pressed, uint32_t now)
{
  button->candidate_pressed = pressed;
  /* Treat every button as held at boot until a stable release is observed. */
  button->stable_pressed = 1U;
  button->armed = 0U;
  button->changed_at = now;
}

static uint8_t Button_Update(Button *button, uint8_t pressed, uint32_t now)
{
  uint8_t press_edge = 0U;
  if (pressed != button->candidate_pressed) {
    button->candidate_pressed = pressed;
    button->changed_at = now;
  }
  if ((uint32_t)(now - button->changed_at) >= BUTTON_DEBOUNCE_MS) {
    if (button->stable_pressed != button->candidate_pressed) {
      button->stable_pressed = button->candidate_pressed;
      if (button->stable_pressed != 0U) {
        press_edge = button->armed;
        button->armed = 0U;
      }
    }
    if (button->stable_pressed == 0U) {
      button->armed = 1U;
    }
  }
  return press_edge;
}

static void LED_Update(uint32_t now)
{
  uint32_t elapsed = (uint32_t)(now - led_phase_at);
  uint8_t on;

  switch (link_state) {
    case LINK_CONNECTED:
      on = 1U;
      break;
    case LINK_LOST:
      on = (elapsed % 250U) < 125U;
      break;
    case LINK_RADIO_FAULT:
      elapsed %= 1000U;
      on = elapsed < 80U || (elapsed >= 160U && elapsed < 240U);
      break;
    default:
      on = (elapsed % 1000U) < 500U;
      break;
  }
  HAL_GPIO_WritePin(LED_GPIO_Port, LED_Pin,
                    (on != 0U) == (LED_ACTIVE_LOW != 0U)
                    ? GPIO_PIN_RESET : GPIO_PIN_SET);
}

static void Link_Update(uint32_t now)
{
  uint8_t next_state;

  if (nrf_ready == 0U) {
    next_state = LINK_RADIO_FAULT;
  } else if ((uint32_t)(now - link_activity_at) >= LINK_TIMEOUT_MS) {
    next_state = LINK_LOST;
  } else {
    next_state = link_seen != 0U ? LINK_CONNECTED : LINK_WAITING;
  }
  if (next_state != link_state) {
    link_state = next_state;
    led_phase_at = now;
  }
  LED_Update(now);
}

static void App_SendCommand(uint8_t command)
{
  HAL_StatusTypeDef result = NRF24_TX_SendCommand(command);
  uint32_t now = HAL_GetTick();

  /* Commands take priority and postpone the next heartbeat. Never resend a
   * command in software, even when its ACK is missing.
   */
  heartbeat_at = now;
  if (result == HAL_OK) {
    link_seen = 1U;
    link_activity_at = now;
  }
}

static void App_Init(void)
{
  uint32_t now = HAL_GetTick();
  link_state = LINK_WAITING;
  link_seen = 0U;
  link_activity_at = now;
  led_phase_at = now;
  /* An absent/faulty radio must not prevent the button loop from running. */
  (void)NRF24_TX_Init(&hspi1);
  now = HAL_GetTick();
  heartbeat_at = now;
  Button_Init(&button_a,
              HAL_GPIO_ReadPin(BUTTON_A_GPIO_Port, BUTTON_A_Pin) == GPIO_PIN_RESET,
              now);
  Button_Init(&button_b,
              HAL_GPIO_ReadPin(BUTTON_B_GPIO_Port, BUTTON_B_Pin) == GPIO_PIN_RESET,
              now);
  Link_Update(now);
}

static void App_Process(void)
{
  uint32_t now = HAL_GetTick();
  uint8_t a_pressed = HAL_GPIO_ReadPin(BUTTON_A_GPIO_Port, BUTTON_A_Pin) == GPIO_PIN_RESET;
  uint8_t b_pressed = HAL_GPIO_ReadPin(BUTTON_B_GPIO_Port, BUTTON_B_Pin) == GPIO_PIN_RESET;
  uint8_t a_edge = Button_Update(&button_a, a_pressed, now);
  uint8_t b_edge = Button_Update(&button_b, b_pressed, now);

  /* Even a pending B press suppresses A. A held through B release remains
   * disarmed until its own debounced release followed by a new press.
   */
  if (b_pressed != 0U || button_b.stable_pressed != 0U) {
    button_a.armed = 0U;
    a_edge = 0U;
  }
  if (b_edge != 0U) {
    App_SendCommand(NRF24_COMMAND_OFF);
  } else if (a_edge != 0U) {
    App_SendCommand(NRF24_COMMAND_ON);
  } else if (nrf_ready != 0U &&
             (uint32_t)(now - heartbeat_at) >= HEARTBEAT_INTERVAL_MS) {
    App_SendCommand(NRF24_COMMAND_HEARTBEAT);
  }
  Link_Update(HAL_GetTick());
}


/* USER CODE END 0 */

/**
  * @brief  The application entry point.
  * @retval int
  */
int main(void)
{

  /* USER CODE BEGIN 1 */

  /* USER CODE END 1 */

  /* MCU Configuration--------------------------------------------------------*/

  /* Reset of all peripherals, Initializes the Flash interface and the Systick. */
  HAL_Init();

  /* USER CODE BEGIN Init */

  /* USER CODE END Init */

  /* Configure the system clock */
  SystemClock_Config();

  /* USER CODE BEGIN SysInit */

  /* USER CODE END SysInit */

  /* Initialize all configured peripherals */
  MX_GPIO_Init();
  MX_SPI1_Init();
  /* USER CODE BEGIN 2 */
  App_Init();

  /* USER CODE END 2 */

  /* Infinite loop */
  /* USER CODE BEGIN WHILE */
  while (1)
  {
    /* USER CODE END WHILE */

    /* USER CODE BEGIN 3 */
    App_Process();
  }
  /* USER CODE END 3 */
}

/**
  * @brief System Clock Configuration
  * @retval None
  */
void SystemClock_Config(void)
{
  RCC_OscInitTypeDef RCC_OscInitStruct = {0};
  RCC_ClkInitTypeDef RCC_ClkInitStruct = {0};

  /** Initializes the RCC Oscillators according to the specified parameters
  * in the RCC_OscInitTypeDef structure.
  */
  RCC_OscInitStruct.OscillatorType = RCC_OSCILLATORTYPE_HSI;
  RCC_OscInitStruct.HSIState = RCC_HSI_ON;
  RCC_OscInitStruct.HSICalibrationValue = RCC_HSICALIBRATION_DEFAULT;
  RCC_OscInitStruct.PLL.PLLState = RCC_PLL_NONE;
  if (HAL_RCC_OscConfig(&RCC_OscInitStruct) != HAL_OK)
  {
    Error_Handler();
  }

  /** Initializes the CPU, AHB and APB buses clocks
  */
  RCC_ClkInitStruct.ClockType = RCC_CLOCKTYPE_HCLK|RCC_CLOCKTYPE_SYSCLK
                              |RCC_CLOCKTYPE_PCLK1|RCC_CLOCKTYPE_PCLK2;
  RCC_ClkInitStruct.SYSCLKSource = RCC_SYSCLKSOURCE_HSI;
  RCC_ClkInitStruct.AHBCLKDivider = RCC_SYSCLK_DIV1;
  RCC_ClkInitStruct.APB1CLKDivider = RCC_HCLK_DIV1;
  RCC_ClkInitStruct.APB2CLKDivider = RCC_HCLK_DIV1;

  if (HAL_RCC_ClockConfig(&RCC_ClkInitStruct, FLASH_LATENCY_0) != HAL_OK)
  {
    Error_Handler();
  }
}

/**
  * @brief SPI1 Initialization Function
  * @retval None
  */
static void MX_SPI1_Init(void)
{
  /* USER CODE BEGIN SPI1_Init 0 */

  /* USER CODE END SPI1_Init 0 */
  /* USER CODE BEGIN SPI1_Init 1 */

  /* USER CODE END SPI1_Init 1 */
  hspi1.Instance = SPI1;
  hspi1.Init.Mode = SPI_MODE_MASTER;
  hspi1.Init.Direction = SPI_DIRECTION_2LINES;
  hspi1.Init.DataSize = SPI_DATASIZE_8BIT;
  hspi1.Init.CLKPolarity = SPI_POLARITY_LOW;
  hspi1.Init.CLKPhase = SPI_PHASE_1EDGE;
  hspi1.Init.NSS = SPI_NSS_SOFT;
  hspi1.Init.BaudRatePrescaler = SPI_BAUDRATEPRESCALER_8;
  hspi1.Init.FirstBit = SPI_FIRSTBIT_MSB;
  hspi1.Init.TIMode = SPI_TIMODE_DISABLE;
  hspi1.Init.CRCCalculation = SPI_CRCCALCULATION_DISABLE;
  hspi1.Init.CRCPolynomial = 10;
  if (HAL_SPI_Init(&hspi1) != HAL_OK)
  {
    Error_Handler();
  }
  /* USER CODE BEGIN SPI1_Init 2 */

  /* USER CODE END SPI1_Init 2 */
}

/**
  * @brief GPIO Initialization Function
  * @retval None
  */
static void MX_GPIO_Init(void)
{
  GPIO_InitTypeDef GPIO_InitStruct = {0};
  /* USER CODE BEGIN MX_GPIO_Init_1 */

  /* USER CODE END MX_GPIO_Init_1 */
  __HAL_RCC_GPIOA_CLK_ENABLE();
  __HAL_RCC_GPIOC_CLK_ENABLE();

  HAL_GPIO_WritePin(NRF_CE_GPIO_Port, NRF_CE_Pin, GPIO_PIN_RESET);
  HAL_GPIO_WritePin(NRF_CSN_GPIO_Port, NRF_CSN_Pin, GPIO_PIN_SET);
  HAL_GPIO_WritePin(LED_GPIO_Port, LED_Pin, GPIO_PIN_SET);

  GPIO_InitStruct.Pin = NRF_CE_Pin | NRF_CSN_Pin;
  GPIO_InitStruct.Mode = GPIO_MODE_OUTPUT_PP;
  GPIO_InitStruct.Pull = GPIO_NOPULL;
  GPIO_InitStruct.Speed = GPIO_SPEED_FREQ_LOW;
  HAL_GPIO_Init(GPIOA, &GPIO_InitStruct);

  GPIO_InitStruct.Pin = LED_Pin;
  GPIO_InitStruct.Mode = GPIO_MODE_OUTPUT_PP;
  GPIO_InitStruct.Pull = GPIO_NOPULL;
  GPIO_InitStruct.Speed = GPIO_SPEED_FREQ_LOW;
  HAL_GPIO_Init(LED_GPIO_Port, &GPIO_InitStruct);

  GPIO_InitStruct.Pin = BUTTON_A_Pin | BUTTON_B_Pin;
  GPIO_InitStruct.Mode = GPIO_MODE_INPUT;
  GPIO_InitStruct.Pull = GPIO_PULLUP;
  HAL_GPIO_Init(GPIOA, &GPIO_InitStruct);
  /* USER CODE BEGIN MX_GPIO_Init_2 */

  /* USER CODE END MX_GPIO_Init_2 */
}

/* USER CODE BEGIN 4 */

/* USER CODE END 4 */

/**
  * @brief  This function is executed in case of error occurrence.
  * @retval None
  */
void Error_Handler(void)
{
  /* USER CODE BEGIN Error_Handler_Debug */
  /* User can add his own implementation to report the HAL error return state */
  __disable_irq();
  while (1)
  {
  }
  /* USER CODE END Error_Handler_Debug */
}
#ifdef USE_FULL_ASSERT
/**
  * @brief  Reports the name of the source file and the source line number
  *         where the assert_param error has occurred.
  * @param  file: pointer to the source file name
  * @param  line: assert_param error line source number
  * @retval None
  */
void assert_failed(uint8_t *file, uint32_t line)
{
  /* USER CODE BEGIN 6 */
  /* User can add his own implementation to report the file name and line number,
     ex: printf("Wrong parameters value: file %s on line %d\r\n", file, line) */
  /* USER CODE END 6 */
}
#endif /* USE_FULL_ASSERT */
