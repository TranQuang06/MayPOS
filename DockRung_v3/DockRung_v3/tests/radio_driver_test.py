"""Run production radio state machines with simulated SPI registers, not RF hardware.
Only the named functions are compiled: MCU GPIO/assembly are outside this fixture.
"""
from pathlib import Path
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CARD = ROOT.parents[1] / 'TheRung_v3'


def function(source, name):
    start = source.rfind('\n', 0, source.index(name + '(')) + 1
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end] + '\n'


def run(code, directory, name):
    source = directory / (name + '.c')
    exe = directory / (name + '.exe')
    source.write_text(code, encoding='utf-8')
    subprocess.run([sys.executable, '-m', 'ziglang', 'cc', '-std=c11',
                    '-Wall', '-Wextra', '-Werror', '-Wno-unused-function',
                    '-I' + str(CARD), str(source), '-o', str(exe)], check=True)
    subprocess.run([str(exe)], check=True)


board = (ROOT / 'Core/Src/dock_board.c').read_text(encoding='utf-8')
# Keep production constants; simulated register access is the only transport.
constants = '\n'.join(line for line in board.splitlines() if line.startswith('#define '))
dock = r'''
#include <stdint.h>
#include <stdbool.h>
#include <string.h>
#include <assert.h>
#include <stdio.h>
#define DOCK_UART_MAX 256
#define GPIO_PIN_0 1
#define GPIO_PIN_4 16
#define SPI_CR1_SPE 64
#define USART_SR_TXE 128
struct Peripheral {uint32_t CR1,DR,SR;};
static struct Peripheral peripheral;
#define SPI1 (&peripheral)
#define USART1 (&peripheral)
#define GPIOA (&peripheral)
#define GPIOB (&peripheral)
static uint32_t tick,us;
static bool absent;
static uint8_t regs[32],address[5],wire_status;
static unsigned configurations;
static uint32_t HAL_GetTick(void){return tick;}
struct Clock {uint32_t CYCCNT;};
static struct Clock clock_reg;
#define DWT (&clock_reg)
static void pin(void *p,unsigned mask,bool high){(void)p;(void)mask;(void)high;}
static bool elapsed_us(uint32_t start,uint32_t delay){return us-start>=delay;}
'''
dock += constants + '\n'
# Actual file-scope driver state, excluding MCU-specific low-level SPI routines.
dock += board[board.index('static volatile uint16_t rx_head'):board.index('static void pin(')]
dock += r'''
typedef struct {unsigned used;bool dropping;} DockParser;
typedef struct {unsigned untouched;} Dock;
static void dock_transport_fault(Dock *d){(void)d;}
static void dock_parse(DockParser *p,Dock *d,uint8_t v,uint32_t t){(void)p;(void)d;(void)v;(void)t;}
static void dock_parse_timeout(DockParser *p,uint32_t t){(void)p;(void)t;}
static uint8_t radio_cmd(uint8_t cmd,uint8_t *out,const uint8_t *in,unsigned n){
    if(absent){spi_failed=true;return 255;}
    if(cmd==0x30||cmd==0x2a)memcpy(address,in,n);
    if(cmd==0x10||cmd==0x0a)memcpy(out,address,n);
    if(cmd==0x61){memset(out,0x42,n);regs[0x17]=1;}
    return wire_status;
}
static void reg_write(uint8_t reg,uint8_t value){
    if(reg==0 && value==0x0c)++configurations;
    if(absent)spi_failed=true;else regs[reg]=value;
}
static uint8_t reg_read(uint8_t reg){if(absent){spi_failed=true;return 255;}return regs[reg];}
'''
for name in ('radio_configure', 'radio_start', 'radio_poll', 'send_frame', 'dock_board_service'):
    dock += function(board, name)
dock += r'''
int main(void){
    Dock d={17};DockParser parser={0};uint8_t request[32]={0},reply[32];
    absent=true;tick=1000;dock_board_service(&d,&parser);
    assert(!radio_ready&&spi_failed&&configurations==1);
    for(tick=1001;tick<2000;++tick)dock_board_service(&d,&parser);
    assert(configurations==1);
    absent=false;dock_board_service(&d,&parser);
    assert(radio_ready&&!spi_failed&&configurations==2&&d.untouched==17);
    tick+=5;assert(radio_start(0,1,request));
    /* A missing auto-ACK must still allow a real application reply. */
    us=16;wire_status=0x10;assert(radio_poll(0,reply)==0&&radio_state==3);
    us+=160;regs[0x17]=0;assert(radio_poll(0,reply)==1&&reply[0]==0x42);
    assert(regs[6]==6&&regs[4]==0x2f);
    absent=true;assert(radio_poll(0,reply)==-1&&!radio_ready);
    tick=3000;dock_board_service(&d,&parser);assert(!radio_ready);
    absent=false;tick=4000;dock_board_service(&d,&parser);assert(radio_ready);
    /* Retry timer remains correct across HAL tick wrap. */
    radio_ready=false;radio_ready_at=UINT32_MAX-499;tick=499;
    unsigned before=configurations;dock_board_service(&d,&parser);assert(configurations==before);
    tick=500;dock_board_service(&d,&parser);assert(radio_ready&&configurations==before+1);
    puts("PASS dock driver: SPI loss/recovery/repeated loss, bounded retries, MAX_RT reply, tick wrap");
}
'''

hal = (CARD / 'card_hal.h').read_text(encoding='utf-8')
card = r'''
#define CARD_HOST
#include "card_core.h"
#include <assert.h>
#include <stdio.h>
#define CE 4
#define CSN 16
#define CONFIG 0
#define STATUS 7
#define FLUSH_TX 0xe1
#define FLUSH_RX 0xe2
static Card card;
static u8 radio_fault,PD_ODR,PC_ODR,SPI_CR1,SPI_CR2,SPI_ICR,SPI_DR,SPI_SR;
static u32 radio_checked_at;
static const u8 address[5]={0x45,0x55,0x67,0x30,CARD_ID};
static u8 regs[32],current,index_,absent,stop;
static unsigned initializations,polls;
static void fault(u8 reason){radio_fault=reason;}
static void wait_ticks(u16 ticks){card_tick(&card,(u16)((ticks+124)/125),stop);}
static void write_reg(u8 reg,u8 value){
    if(reg==0&&value==0x0c)++initializations;
    if(absent)radio_fault=1;else regs[reg]=value;
}
static void check_reg(u8 reg,u8 expected){if(absent||regs[reg]!=expected)radio_fault=3;}
static void write_address(u8 reg){(void)reg;}
static u8 begin(u8 cmd){current=cmd;index_=0;return 0;}
static u8 spi(u8 v){(void)v;(void)current;return address[index_++%5];}
static void command(u8 cmd){(void)cmd;}
static void radio_poll(void){++polls;}
'''
card += function(hal, 'radio_init') + function(hal, 'radio_service')
card += r'''
int main(void){
    card_init(&card);card_tick(&card,20,0);card.sequence=91;card.alarm=card.output=1;
    card.alarm_age=1000;absent=1;radio_init();assert(radio_fault&&initializations==1);
    card.now=radio_checked_at+999;radio_service();assert(initializations==1);
    card.now++;absent=0;radio_service();
    assert(!radio_fault&&initializations==2&&polls==1&&card.sequence==91&&card.alarm);
    assert(card.alarm_age>1000&&regs[4]==0x23&&regs[6]==6);
    /* Radio-only power reset: healthy-looking FIFO must not strand PRX. */
    regs[0]=8;card.now=radio_checked_at+1000;radio_service();assert(radio_fault);
    stop=1;card.now=radio_checked_at+1000;radio_service();
    assert(!radio_fault&&!card.alarm&&!card.output&&card.sequence==91);
    stop=0;card.alarm=1;card.alarm_age=29990;radio_fault=1;
    card.now=radio_checked_at+1000;radio_service();assert(!card.alarm);
    radio_fault=1;radio_checked_at=UINT32_MAX-499;card.now=499;
    unsigned before=initializations;radio_service();assert(initializations==before);
    card.now=500;radio_service();assert(!radio_fault&&initializations==before+1);
    puts("PASS card driver: fault recovery/brownout detection, receipts preserved, STOP/hard-cap during retry, tick wrap");
}
'''
with tempfile.TemporaryDirectory(prefix='dock-radio-') as temp:
    for name, code in (('dock', dock), ('card', card)):
        run(code, Path(temp), name)
