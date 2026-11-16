#pragma once
#include <freertos/FreeRTOS.h>
#include <freertos/semphr.h>

namespace receipt {
// Classic ESP32 has no PSRAM. Serialize TLS and MP3 playback: decoder plus
// compressed pages leave too little heap for a concurrent API TLS handshake.
extern SemaphoreHandle_t networkTls;
// Exclusive scratch storage: API body while scanning, MP3 prefix while speaking.
// Every access requires TlsLease, including the entire decoder lifetime.
constexpr size_t NetworkScratchSize=24576;
extern char networkScratch[NetworkScratchSize];
class TlsLease {
public:
    TlsLease() : acquired_(networkTls && xSemaphoreTake(networkTls,portMAX_DELAY)==pdTRUE) {}
    ~TlsLease() { if (acquired_) xSemaphoreGive(networkTls); }
    explicit operator bool() const { return acquired_; }
    TlsLease(const TlsLease&)=delete;
    TlsLease& operator=(const TlsLease&)=delete;
private:
    bool acquired_;
};
}
