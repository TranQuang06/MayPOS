#pragma once
#include "PaymentCore.h"
#include <freertos/FreeRTOS.h>
#include <freertos/queue.h>

namespace receipt {
enum class FetchKind { Baseline, Poll, Sync, Close };
struct ApiRequest {
    FetchKind kind = FetchKind::Poll;
    uint32_t generation = 0;
    char token[1025]{};
    char account[IdSize]{};
    char cursor[IdSize]{};
};
struct ApiBatch {
    FetchKind kind = FetchKind::Poll;
    uint32_t generation = 0;
    bool ok = false, fatal = false, overflow = false;
    uint32_t retryAfterMs = 0;
    const char* error = "";
    char cursor[IdSize]{};
    Transaction items[BatchLimit]{};
    size_t count = 0;
};
class ApiWorker {
public:
    bool begin();
    bool submit(const ApiRequest& request);
    ApiBatch* take();
private:
    QueueHandle_t requests_ = nullptr, results_ = nullptr;
    ApiBatch batch_;
    static void run(void* self);
    bool scan(const ApiRequest& request);
};
}
