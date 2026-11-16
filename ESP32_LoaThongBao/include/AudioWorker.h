#pragma once
#include "PaymentCore.h"
#include <freertos/FreeRTOS.h>
#include <freertos/queue.h>
#include <atomic>

namespace receipt {
class AudioWorker {
public:
    bool begin();
    bool enqueue(const Transaction& transaction);
    bool test(int64_t amount);
    const char* testState() const;
    bool ready() const { return initialized_ && !overflow_ && error_.load() == 0; }
    const char* error() const;
private:
    struct Speech { char id[IdSize]; char account[IdSize]; int64_t amount; bool test; };
    QueueHandle_t queue_ = nullptr;
    std::atomic<bool> initialized_{false};
    std::atomic<int> error_{0};
    std::atomic<bool> overflow_{false};
    std::atomic<unsigned> pending_{0};
    std::atomic<int> testState_{0};
    static void run(void* self);
};
}
