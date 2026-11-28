#pragma once
#include <freertos/FreeRTOS.h>
#include <freertos/queue.h>
namespace dock {
struct Channels { QueueHandle_t events=nullptr,views=nullptr; };
void networkTask(void* channels);
} // namespace dock
