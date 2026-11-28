#include <Arduino.h>
#include <driver/uart.h>
#include "dock_bridge.h"
#include "dock_network.h"

namespace {
constexpr uart_port_t kUart=UART_NUM_2;
// TLS is background work: a CPU-bound crypto step must not starve IDLE0.
// Equal-priority time slicing lets the idle watchdog run without disabling it.
static_assert(configUSE_TIME_SLICING==1,"Background TLS requires idle time slicing");
dock::Channels channels;
StaticQueue_t eventQueueControl,viewQueueControl;
uint8_t eventQueueStorage[8*sizeof(dock::NetEvent)];
uint8_t viewQueueStorage[sizeof(dock::View)];
StaticTask_t uartTaskControl,networkTaskControl;
StackType_t uartStack[8192],networkStack[16384];

bool writeFrame(void*,const dock::Frame& frame) {
  return uart_write_bytes(kUart,reinterpret_cast<const char*>(frame.bytes),frame.size)==frame.size;
}
void uartTask(void* argument) {
  QueueHandle_t driverEvents=static_cast<QueueHandle_t>(argument);
  static dock::Bridge bridge(writeFrame,nullptr);
  static dock::Parser parser;
  dock::Frame frame;dock::NetEvent network;uart_event_t serialEvent;
  uint32_t lastPublish=0;
  for(;;) {
    uint32_t now=millis();
    for(unsigned n=0;n<16&&xQueueReceive(driverEvents,&serialEvent,0)==pdTRUE;++n) {
      if(serialEvent.type==UART_FIFO_OVF||serialEvent.type==UART_BUFFER_FULL) {
        bridge.fault(now);uart_flush_input(kUart);parser.reset();
      } else if(serialEvent.type==UART_FRAME_ERR||serialEvent.type==UART_PARITY_ERR) bridge.fault(now);
    }
    uint8_t bytes[64];size_t budget=dock::kRingSize;
    while(budget) {
      size_t wanted=budget<sizeof(bytes)?budget:sizeof(bytes);
      int length=uart_read_bytes(kUart,bytes,wanted,0);if(length<=0) break;
      budget-=size_t(length);
      for(int i=0;i<length;++i) if(!parser.push(bytes[i],now)) bridge.fault(now);
      while(parser.take(frame,now)) bridge.receive(frame,now);
    }
    // Also expire an incomplete candidate when the UART has gone quiet.
    while(parser.take(frame,now)) bridge.receive(frame,now);
    if(parser.overflowed()) bridge.fault(now);
    for(unsigned n=0;n<8&&xQueueReceive(channels.events,&network,0)==pdTRUE;++n) bridge.network(network,now);
    bridge.tick(now);
    if(uint32_t(now-lastPublish)>=50) {
      lastPublish=now;dock::View view=bridge.view(now);xQueueOverwrite(channels.views,&view);
    }
    vTaskDelay(pdMS_TO_TICKS(2));
  }
}
}
void setup() {
  Serial.begin(115200);
  Serial.println("[dock] ASCII2; UART2 RX16 TX17 115200; autonomous bridge");
  channels.events=xQueueCreateStatic(8,sizeof(dock::NetEvent),eventQueueStorage,&eventQueueControl);
  channels.views=xQueueCreateStatic(1,sizeof(dock::View),viewQueueStorage,&viewQueueControl);
  uart_config_t config{};
  config.baud_rate=115200;config.data_bits=UART_DATA_8_BITS;
  config.parity=UART_PARITY_DISABLE;config.stop_bits=UART_STOP_BITS_1;
  config.flow_ctrl=UART_HW_FLOWCTRL_DISABLE;config.source_clk=UART_SCLK_APB;
  QueueHandle_t driverEvents=nullptr;
  if(!channels.events||!channels.views||
     uart_param_config(kUart,&config)!=ESP_OK||
     uart_set_pin(kUart,17,16,UART_PIN_NO_CHANGE,UART_PIN_NO_CHANGE)!=ESP_OK||
     uart_driver_install(kUart,512,512,16,&driverEvents,0)!=ESP_OK) {
    Serial.println("[dock] UART/queue initialization failed.");
    return;
  }
  TaskHandle_t uart=xTaskCreateStaticPinnedToCore(uartTask,"dock-uart",sizeof(uartStack),driverEvents,3,uartStack,&uartTaskControl,1);
  if(!uart) { Serial.println("[dock] UART task unavailable.");return; }
  TaskHandle_t network=xTaskCreateStaticPinnedToCore(dock::networkTask,"dock-network",sizeof(networkStack),&channels,tskIDLE_PRIORITY,networkStack,&networkTaskControl,0);
  if(!network) Serial.println("[dock] network task unavailable; UART remains live.");
}
void loop() { vTaskDelay(pdMS_TO_TICKS(1000)); }