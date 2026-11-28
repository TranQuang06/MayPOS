#include "main.h"
#include "dock_board.h"
#include <string.h>
/* HSI 8MHz, APB1/APB2 8MHz. No DMA, heap, or peripheral HAL modules needed. */
/* nRF24L01+ already uses its maximum PA level: RF_PWR=3 (0dBm).
 * Only the dock increases hardware retries; card PHY/settings stay unchanged. */
#define DOCK_RF_SETUP 0x06u
#define DOCK_RF_RETR 0x2fu /* 750us ARD, 15 retries, within 20ms TX budget */
#define TX_SLOTS 24u
static volatile uint16_t rx_head,rx_tail;
static volatile uint8_t rx_ring[512];
static volatile bool uart_fault,radio_irq;
typedef struct {uint16_t length;uint8_t bytes[DOCK_UART_MAX];} TxFrame;
static TxFrame tx[TX_SLOTS];
static uint8_t tx_read,tx_write,tx_count;
static uint16_t tx_offset;
static bool spi_failed,radio_ready;
static uint8_t radio_state;
static uint32_t radio_at,radio_ready_at;
static void pin(GPIO_TypeDef *port,uint16_t mask,bool high) {port->BSRR=high?mask:(uint32_t)mask<<16;}
static bool elapsed_us(uint32_t start,uint32_t delay) {return (uint32_t)(DWT->CYCCNT-start)>=delay*8u;}
static uint8_t spi_byte(uint8_t value) {
    uint32_t at=DWT->CYCCNT;
    while(!(SPI1->SR&SPI_SR_TXE))if(elapsed_us(at,1000)){spi_failed=true;return 0xff;}
    *(__IO uint8_t *)&SPI1->DR=value;
    while(!(SPI1->SR&SPI_SR_RXNE))if(elapsed_us(at,1000)){spi_failed=true;return 0xff;}
    return *(__IO uint8_t *)&SPI1->DR;
}
static uint8_t radio_cmd(uint8_t command,uint8_t *read,const uint8_t *write,unsigned n) {
    pin(GPIOA,GPIO_PIN_4,false);uint8_t status=spi_byte(command);
    for(unsigned i=0;i<n;i++){uint8_t v=spi_byte(write?write[i]:0xff);if(read)read[i]=v;}
    pin(GPIOA,GPIO_PIN_4,true);
    if(status&0x80)spi_failed=true;
    return status;
}
static void reg_write(uint8_t reg,uint8_t value) {radio_cmd((uint8_t)(0x20|reg),0,&value,1);}
static uint8_t reg_read(uint8_t reg) {uint8_t value;radio_cmd(reg,&value,0,1);return value;}
static bool radio_configure(void) {
    static const uint8_t regs[][2]={{0,0x0c},{1,1},{2,1},{3,3},{4,DOCK_RF_RETR},{5,76},{6,DOCK_RF_SETUP},{0x11,32},{0x1c,0},{0x1d,0}};
    pin(GPIOB,GPIO_PIN_0,false);spi_failed=false;radio_state=0;
    /* Clear a stuck local SPI transfer before probing a recovered module. */
    SPI1->CR1&=~SPI_CR1_SPE;
    (void)SPI1->DR;(void)SPI1->SR;
    SPI1->CR1|=SPI_CR1_SPE;
    for(unsigned i=0;i<sizeof regs/sizeof regs[0];i++)reg_write(regs[i][0],regs[i][1]);
    radio_cmd(0xe1,0,0,0);radio_cmd(0xe2,0,0,0);reg_write(7,0x70);
    for(unsigned i=0;i<sizeof regs/sizeof regs[0];i++)if(reg_read(regs[i][0])!=regs[i][1])spi_failed=true;
    reg_write(0,0x0e);if(reg_read(0)!=0x0e)spi_failed=true;
    radio_ready_at=HAL_GetTick();return !spi_failed;
}
static bool radio_start(void *context,uint8_t card,const uint8_t *request) {
    (void)context;
    if(!radio_ready||(uint32_t)(HAL_GetTick()-radio_ready_at)<5)return false;
    uint8_t address[5]={0x45,0x55,0x67,0x30,card},readback[5];
    pin(GPIOB,GPIO_PIN_0,false);radio_state=0;spi_failed=false;
    reg_write(0,0x0e);radio_cmd(0xe1,0,0,0);radio_cmd(0xe2,0,0,0);reg_write(7,0x70);
    radio_cmd(0x30,0,address,5);radio_cmd(0x2a,0,address,5);
    radio_cmd(0x10,readback,0,5);if(memcmp(address,readback,5))spi_failed=true;
    radio_cmd(0x0a,readback,0,5);if(memcmp(address,readback,5))spi_failed=true;
    radio_cmd(0xa0,0,request,32);
    if(spi_failed){radio_ready=false;return false;}
    pin(GPIOB,GPIO_PIN_0,true);radio_at=DWT->CYCCNT;radio_state=1;return true;
}
static int radio_poll(void *context,uint8_t *reply) {
    (void)context;if(!radio_ready)return -1;
    if(!radio_state)return 0;
    if(radio_state==1){
        if(!elapsed_us(radio_at,16))return 0;
        pin(GPIOB,GPIO_PIN_0,false);radio_state=2;
    }
    /* IRQ is advisory; polling covers a missed edge and bounded TX timeout. */
    radio_irq=false;uint8_t status=radio_cmd(0xff,0,0,0);
    if(spi_failed){radio_ready=false;return -1;}
    if(radio_state==2) {
        if(status&0x30){
            /* A lost auto-ACK does not mean the card missed the request.
             * Listen for its application reply even after MAX_RT. */
            reg_write(7,0x30);radio_cmd(0xe1,0,0,0);
            reg_write(0,0x0f);pin(GPIOB,GPIO_PIN_0,true);radio_state=3;radio_at=DWT->CYCCNT;
        }
        else if(elapsed_us(radio_at,20000)){pin(GPIOB,GPIO_PIN_0,false);radio_cmd(0xe1,0,0,0);radio_state=0;}
        return 0;
    }
    if(radio_state==3&&elapsed_us(radio_at,160))radio_state=4;
    if(radio_state==4) {
        uint8_t fifo=reg_read(0x17);
        if(fifo&0x88){radio_ready=false;return -1;} /* reserved bits must be zero */
        if(!(fifo&1)) {
            radio_cmd(0x61,reply,0,32);reg_write(7,0x40);
            /* Keep PRX until a valid core reply or the next bounded request. */
            return spi_failed?-1:1;
        }
    }
    return spi_failed?-1:0;
}
static bool send_frame(void *context,const uint8_t *bytes,uint16_t n) {
    (void)context;if(n>DOCK_UART_MAX||tx_count==TX_SLOTS)return false;
    TxFrame *f=&tx[tx_write];memcpy(f->bytes,bytes,n);f->length=n;
    tx_write=(uint8_t)((tx_write+1)%TX_SLOTS);++tx_count;return true;
}
static void servo(void *context,uint8_t card,uint16_t pulse) {
    (void)context;uint32_t bit=card==1?TIM_CCER_CC1E:TIM_CCER_CC2E;
    if(!pulse){TIM4->CCER&=~bit;return;}
    if(card==1)TIM4->CCR1=pulse;else TIM4->CCR2=pulse;
    /* Preload was transferred before enabling output; never emit a stale boot pulse. */
    if(!(TIM4->CCER&bit)){TIM4->EGR=TIM_EGR_UG;TIM4->CCER|=bit;}
}
static void led(void *context,uint8_t card,bool on) {(void)context;pin(GPIOB,card==1?GPIO_PIN_12:GPIO_PIN_13,on);}
static void buzzer(void *context,bool on) {(void)context;pin(GPIOA,GPIO_PIN_8,on);}
DockIo dock_board_io(void) {DockIo io={send_frame,radio_start,radio_poll,servo,led,buzzer,0};return io;}
static void gpio(uint32_t pins,uint32_t mode,uint32_t pull,GPIO_TypeDef *port) {
    GPIO_InitTypeDef g={0};g.Pin=pins;g.Mode=mode;g.Pull=pull;g.Speed=GPIO_SPEED_FREQ_HIGH;HAL_GPIO_Init(port,&g);
}
void dock_board_init(void) {
    __HAL_RCC_GPIOA_CLK_ENABLE();__HAL_RCC_GPIOB_CLK_ENABLE();__HAL_RCC_SPI1_CLK_ENABLE();
    __HAL_RCC_USART1_CLK_ENABLE();__HAL_RCC_TIM4_CLK_ENABLE();
    CoreDebug->DEMCR|=CoreDebug_DEMCR_TRCENA_Msk;DWT->CYCCNT=0;DWT->CTRL|=DWT_CTRL_CYCCNTENA_Msk;
    pin(GPIOA,GPIO_PIN_4,true);pin(GPIOA,GPIO_PIN_8,false);pin(GPIOB,GPIO_PIN_0|GPIO_PIN_12|GPIO_PIN_13,false);
    /* Servo pins remain LOW until TIM4 channels are explicitly enabled by CAP. */
    pin(GPIOB,GPIO_PIN_6|GPIO_PIN_7,false);
    gpio(GPIO_PIN_4|GPIO_PIN_8,GPIO_MODE_OUTPUT_PP,GPIO_NOPULL,GPIOA);
    gpio(GPIO_PIN_0|GPIO_PIN_12|GPIO_PIN_13,GPIO_MODE_OUTPUT_PP,GPIO_NOPULL,GPIOB);
    gpio(GPIO_PIN_0|GPIO_PIN_1,GPIO_MODE_INPUT,GPIO_PULLUP,GPIOA);
    gpio(GPIO_PIN_10|GPIO_PIN_11,GPIO_MODE_INPUT,GPIO_PULLUP,GPIOB);
    gpio(GPIO_PIN_1,GPIO_MODE_IT_FALLING,GPIO_PULLUP,GPIOB);
    gpio(GPIO_PIN_5|GPIO_PIN_7|GPIO_PIN_9,GPIO_MODE_AF_PP,GPIO_NOPULL,GPIOA);
    gpio(GPIO_PIN_6,GPIO_MODE_INPUT,GPIO_NOPULL,GPIOA);gpio(GPIO_PIN_10,GPIO_MODE_INPUT,GPIO_PULLUP,GPIOA);
    gpio(GPIO_PIN_6|GPIO_PIN_7,GPIO_MODE_AF_PP,GPIO_NOPULL,GPIOB);
    SPI1->CR1=SPI_CR1_MSTR|SPI_CR1_SSM|SPI_CR1_SSI|SPI_CR1_BR_1; /* /8 = 1MHz, mode0 */
    SPI1->CR1|=SPI_CR1_SPE;
    USART1->BRR=(8000000u+57600u)/115200u;USART1->CR2=0;USART1->CR3=USART_CR3_EIE;
    USART1->CR1=USART_CR1_UE|USART_CR1_TE|USART_CR1_RE|USART_CR1_RXNEIE|USART_CR1_PEIE;
    TIM4->PSC=7;TIM4->ARR=19999;TIM4->CCR1=0;TIM4->CCR2=0;
    TIM4->CCMR1=(6u<<4)|TIM_CCMR1_OC1PE|(6u<<12)|TIM_CCMR1_OC2PE;
    TIM4->CCER=0;TIM4->EGR=TIM_EGR_UG;TIM4->CR1=TIM_CR1_ARPE|TIM_CR1_CEN;
    HAL_NVIC_SetPriority(USART1_IRQn,1,0);HAL_NVIC_EnableIRQ(USART1_IRQn);
    HAL_NVIC_SetPriority(EXTI1_IRQn,2,0);HAL_NVIC_EnableIRQ(EXTI1_IRQn);
    radio_ready=false;radio_ready_at=HAL_GetTick();
}
void dock_board_inputs(bool sensor[2],bool button[2]) {
    sensor[0]=!(GPIOB->IDR&GPIO_PIN_10);sensor[1]=!(GPIOB->IDR&GPIO_PIN_11);
    button[0]=!(GPIOA->IDR&GPIO_PIN_0);button[1]=!(GPIOA->IDR&GPIO_PIN_1);
}
void dock_board_uart_irq(void) {
    uint32_t status=USART1->SR;
    if(status&(USART_SR_RXNE|USART_SR_ORE|USART_SR_FE|USART_SR_NE|USART_SR_PE)) {
        uint8_t value=(uint8_t)USART1->DR;
        if(status&(USART_SR_ORE|USART_SR_FE|USART_SR_NE|USART_SR_PE))uart_fault=true;
        else {uint16_t next=(uint16_t)((rx_head+1)&511);if(next==rx_tail)uart_fault=true;else{rx_ring[rx_head]=value;rx_head=next;}}
    }
}
void dock_board_radio_irq(void) {EXTI->PR=GPIO_PIN_1;radio_irq=true;}
void dock_board_service(Dock *d,DockParser *parser) {
    if(uart_fault){uart_fault=false;dock_transport_fault(d);rx_tail=rx_head;parser->used=0;parser->dropping=true;}
    /* Drain bounded ring snapshot; ISR remains producer-only. */
    uint16_t end=rx_head;
    while(rx_tail!=end){uint8_t value=rx_ring[rx_tail];rx_tail=(uint16_t)((rx_tail+1)&511);dock_parse(parser,d,value,HAL_GetTick());}
    dock_parse_timeout(parser,HAL_GetTick());
    if(tx_count&&(USART1->SR&USART_SR_TXE)) {
        TxFrame *f=&tx[tx_read];USART1->DR=f->bytes[tx_offset++];
        if(tx_offset==f->length){tx_offset=0;tx_read=(uint8_t)((tx_read+1)%TX_SLOTS);--tx_count;}
    }
    /* Retry local radio faults at 1Hz, without resetting core receipts/servo. */
    if(!radio_ready&&(uint32_t)(HAL_GetTick()-radio_ready_at)>=1000)radio_ready=radio_configure();
}
