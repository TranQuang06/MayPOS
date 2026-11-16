#include <Arduino.h>
#include <ArduinoJson.h>
#include <Audio.h>
#include <LittleFS.h>
#include <WiFi.h>
#include <driver/i2s.h>
#include <esp_http_client.h>
#include <time.h>
#include "config.h"
// Arduino's esp_crt_bundle.h shadows the SDK header with a different API.
// Use the IDF function and its built-in full root bundle, not Arduino's empty bundle.
extern "C" esp_err_t esp_crt_bundle_attach(void* conf);

namespace {
Audio audio;
constexpr size_t BATCH_SIZE = 20;
struct Transaction {
    uint64_t id;
    uint64_t amount;
};
Transaction pending[BATCH_SIZE];
size_t pendingCount = 0;
size_t pendingIndex = 0;
uint64_t lastId = 0;
bool baselineReady = false;
bool wifiWasConnected = false;
bool greeted = false;
bool storageReady = false;
uint32_t lastPoll = 0;
char serialLine[64];
size_t serialLength = 0;
bool serialOverflow = false;
// Fixed response storage: no unbounded allocation from an HTTP response.
char response[24576];
size_t responseLength = 0;
bool responseOverflow = false;

bool sepayConfigured() {
    return Config::SEPAY_TOKEN[0] && Config::ACCOUNT_NUMBER[0];
}

struct SpeechDownload {
    File file;
    size_t bytes = 0;
    bool failed = false;
    bool isMp3 = false;
};

esp_err_t receiveSpeech(esp_http_client_event_t* event) {
    auto& download = *static_cast<SpeechDownload*>(event->user_data);
    if (event->event_id == HTTP_EVENT_ON_HEADER &&
        !strcasecmp(event->header_key, "Content-Type")) {
        download.isMp3 = !strncasecmp(event->header_value, "audio/mpeg", 10);
    }
    if (event->event_id == HTTP_EVENT_ON_DATA) {
        constexpr size_t MAX_SPEECH_BYTES = 128 * 1024;
        if (download.failed || event->data_len < 0 ||
            static_cast<size_t>(event->data_len) > MAX_SPEECH_BYTES - download.bytes) {
            download.failed = true;
            return ESP_FAIL;
        }
        const size_t size = static_cast<size_t>(event->data_len);
        if (download.file.write(static_cast<const uint8_t*>(event->data), size) != size) {
            download.failed = true;
            return ESP_FAIL;
        }
        download.bytes += size;
    }
    return ESP_OK;
}

bool speak(const char* text) {
    if (WiFi.status() != WL_CONNECTED) {
        Serial.println("[TTS] Can WiFi va Internet. Dung 'tone' de thu loa offline.");
        return false;
    }
    if (!storageReady) {
        Serial.println("[TTS] LittleFS chua san sang; khong the luu MP3.");
        return false;
    }
    if (time(nullptr) < 1700000000) {
        Serial.println("[TTS] Cho NTP dong bo gio truoc khi tai MP3 qua HTTPS.");
        return false;
    }
    Serial.printf("[TTS] %s\n", text);
    // Download a finite MP3 first. The old network decoder treats chunked
    // responses without Content-Length as endless radio streams.
    String url = "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=vi&q=";
    constexpr char hex[] = "0123456789ABCDEF";
    url.reserve(url.length() + strlen(text) * 3);
    for (const unsigned char* p = reinterpret_cast<const unsigned char*>(text); *p; ++p) {
        const char encoded[] = {'%', hex[*p >> 4], hex[*p & 15], '\0'};
        url += encoded;
    }
    SpeechDownload download;
    download.file = LittleFS.open("/speech.mp3", FILE_WRITE);
    if (!download.file) {
        Serial.println("[TTS] Khong mo duoc file MP3.");
        return false;
    }
    esp_http_client_config_t config = {};
    config.url = url.c_str();
    config.user_agent = "Mozilla/5.0";
    config.timeout_ms = 10000;
    config.crt_bundle_attach = esp_crt_bundle_attach;
    config.disable_auto_redirect = true;
    config.event_handler = receiveSpeech;
    config.user_data = &download;
    esp_http_client_handle_t client = esp_http_client_init(&config);
    if (!client) {
        download.file.close();
        LittleFS.remove("/speech.mp3");
        Serial.println("[TTS] Khong du bo nho tao HTTPS client.");
        return false;
    }
    esp_http_client_set_header(client, "Accept-Encoding", "identity");
    const esp_err_t result = esp_http_client_perform(client);
    const int status = esp_http_client_get_status_code(client);
    const bool complete = esp_http_client_is_complete_data_received(client);
    esp_http_client_cleanup(client);
    download.file.close();
    Serial.printf("[TTS] HTTP %d, %s, MP3=%u bytes\n", status, esp_err_to_name(result),
                  static_cast<unsigned>(download.bytes));
    if (result != ESP_OK || status != 200 || !complete ||
        download.failed || !download.isMp3 || !download.bytes) {
        LittleFS.remove("/speech.mp3");
        Serial.println("[TTS] Tai MP3 that bai/khong day du; khong phat file loi.");
        return false;
    }
    if (!audio.connecttoFS(LittleFS, "/speech.mp3")) {
        Serial.println("[TTS] Khong mo duoc MP3 de phat.");
        return false;
    }
    return true;
}

void speakAmount(uint64_t amount) {
    char text[128];
    snprintf(text, sizeof(text), "Thanh toán thành công, đã nhận %llu đồng",
             static_cast<unsigned long long>(amount));
    speak(text);
}

void playTone() {
    audio.stopSong();
    // Stereo PCM: send the same sample to both MAX98357 channels.
    i2s_set_clk(I2S_NUM_0, 16000, I2S_BITS_PER_SAMPLE_16BIT, I2S_CHANNEL_STEREO);
    int16_t pcm[256 * 2];
    unsigned phase = 0;
    for (unsigned offset = 0; offset < 16000; offset += 256) {
        const unsigned frames = min(256U, 16000U - offset);
        for (unsigned i = 0; i < frames; ++i) {
            phase = (phase + 440) % 16000;
            pcm[2 * i] = pcm[2 * i + 1] = phase < 8000 ? 1800 : -1800;
        }
        size_t written = 0;
        const esp_err_t error = i2s_write(I2S_NUM_0, pcm, frames * 4, &written, pdMS_TO_TICKS(1000));
        if (error != ESP_OK || written != frames * 4) {
            Serial.println("[I2S] Loi ghi PCM.");
            break;
        }
    }
    i2s_zero_dma_buffer(I2S_NUM_0);
    Serial.println("[I2S] Da gui tone 440 Hz. Neu khong nghe: kiem tra day, SD va nguon.");
}

void handleCommand(const char* line) {
    if (!strcmp(line, "tone")) {
        if (audio.isRunning() || pendingIndex < pendingCount) {
            Serial.println("[Serial] Dang doc giao dich, hay cho het.");
        } else {
            playTone();
        }
        return;
    }
    if (audio.isRunning() || pendingIndex < pendingCount) {
        Serial.println("[Serial] Dang doc, hay gui lai sau.");
        return;
    }
    uint64_t amount = 0;
    if (!line[0]) return;
    for (const char* p = line; *p; ++p) {
        if (*p < '0' || *p > '9' || amount > (999999999999ULL - (*p - '0')) / 10) {
            Serial.println("[Serial] Nhap 'tone' hoac so nguyen 1..999999999999, ket thuc bang Enter.");
            return;
        }
        amount = amount * 10 + (*p - '0');
    }
    if (amount) speakAmount(amount);
}

void readSerial() {
    while (Serial.available()) {
        const char c = static_cast<char>(Serial.read());
        if (c == '\r') continue;
        if (c == '\n') {
            serialLine[serialLength] = '\0';
            if (!serialOverflow) handleCommand(serialLine);
            else Serial.println("[Serial] Lenh qua dai.");
            serialLength = 0;
            serialOverflow = false;
        } else if (serialLength < sizeof(serialLine) - 1) {
            serialLine[serialLength++] = c;
        } else {
            serialOverflow = true;
        }
    }
}

esp_err_t receiveHttp(esp_http_client_event_t* event) {
    if (event->event_id == HTTP_EVENT_ON_DATA) {
        if (responseOverflow || event->data_len < 0 ||
            static_cast<size_t>(event->data_len) > sizeof(response) - 1 - responseLength) {
            responseOverflow = true;
            return ESP_FAIL;
        }
        memcpy(response + responseLength, event->data, event->data_len);
        responseLength += event->data_len;
    }
    return ESP_OK;
}

void pollSepay() {
    if (time(nullptr) < 1700000000) {
        Serial.println("[TLS] Dang cho dong bo NTP de xac minh chung chi.");
        return;
    }
    String url = "https://my.sepay.vn/userapi/transactions/list?account_number=";
    url += Config::ACCOUNT_NUMBER; // Bank account numbers contain only digits.
    url += "&limit=20";
    if (baselineReady) {
        char since[32];
        snprintf(since, sizeof(since), "&since_id=%llu", static_cast<unsigned long long>(lastId));
        url += since; // SePay since_id is inclusive; filter equal IDs below.
    }
    responseLength = 0;
    responseOverflow = false;
    esp_http_client_config_t config = {};
    config.url = url.c_str();
    config.timeout_ms = 10000;
    config.crt_bundle_attach = esp_crt_bundle_attach;
    config.disable_auto_redirect = true; // Never forward the token to a redirect target.
    config.event_handler = receiveHttp;
    esp_http_client_handle_t client = esp_http_client_init(&config);
    if (!client) {
        Serial.println("[SePay] Khong du bo nho tao HTTPS client.");
        return;
    }
    const String auth = String("Bearer ") + Config::SEPAY_TOKEN;
    esp_http_client_set_header(client, "Authorization", auth.c_str());
    const esp_err_t result = esp_http_client_perform(client);
    const int status = esp_http_client_get_status_code(client);
    esp_http_client_cleanup(client);
    Serial.printf("[SePay] HTTP %d, %s\n", status, esp_err_to_name(result));
    if (result != ESP_OK || status != 200 || responseOverflow) {
        if (status == 401 || status == 403) Serial.println("[SePay] Kiem tra User API token va quyen truy cap.");
        if (status == 429) Serial.println("[SePay] Qua han muc API; tang POLL_MS trong config.h.");
        if (responseOverflow) Serial.println("[SePay] JSON vuot bo dem; khong cap nhat moc giao dich.");
        return;
    }
    response[responseLength] = '\0';
    // The loop task has an 8 KB stack shared with the TLS handshake above.
    // Keep JSON arenas in static storage, not in this function's stack frame.
    static StaticJsonDocument<256> filter;
    filter["status"] = true;
    filter["transactions"][0]["id"] = true;
    filter["transactions"][0]["amount_in"] = true;
    static StaticJsonDocument<4096> doc;
    const DeserializationError error = deserializeJson(doc, response, responseLength, DeserializationOption::Filter(filter));
    if (error || doc["status"].as<int>() != 200 || !doc["transactions"].is<JsonArray>()) {
        Serial.println("[SePay] JSON/status khong hop le; giu nguyen moc giao dich.");
        return;
    }
    const JsonArray transactions = doc["transactions"].as<JsonArray>();
    // Validate the entire batch before changing the cursor.
    for (JsonObject transaction : transactions) {
        if (!transaction["id"].as<uint64_t>() || transaction["amount_in"].isNull()) {
            Serial.println("[SePay] Giao dich thieu id/amount_in; khong xu ly dot nay.");
            return;
        }
    }
    if (!baselineReady) {
        for (JsonObject transaction : transactions) {
            const uint64_t id = transaction["id"].as<uint64_t>();
            if (id > lastId) lastId = id;
        }
        baselineReady = true;
        Serial.printf("[SePay] Da lay moc ID=%llu; khong doc lai lich su. San sang nhan tien moi.\n",
                      static_cast<unsigned long long>(lastId));
        return;
    }
    pendingCount = pendingIndex = 0;
    for (JsonObject transaction : transactions) {
        const uint64_t id = transaction["id"].as<uint64_t>();
        if (id <= lastId) continue;
        const double amount = transaction["amount_in"].as<double>();
        if (amount < 0 || amount > 999999999999.0 || amount != static_cast<uint64_t>(amount)) {
            pendingCount = 0;
            Serial.println("[SePay] So tien khong phai VND nguyen hop le; giu moc cu.");
            return;
        }
        if (pendingCount == BATCH_SIZE) return;
        pending[pendingCount++] = {id, static_cast<uint64_t>(amount)};
    }
    // API returns newest first. Announce in ID order, even for same-second transfers.
    for (size_t i = 1; i < pendingCount; ++i) {
        Transaction value = pending[i];
        size_t j = i;
        while (j && pending[j - 1].id > value.id) {
            pending[j] = pending[j - 1];
            --j;
        }
        pending[j] = value;
    }
    if (transactions.size() == BATCH_SIZE)
        Serial.println("[SePay] Canh bao: cham gioi han 20 giao dich; co the thieu giao dich khi mat mang lau.");
}
} // namespace

void audio_info(const char* info) {
    Serial.printf("[Audio] %s\n", info);
}

void audio_eof_mp3(const char*) {
    Serial.println("[TTS] Da phat het MP3; tiep tuc kiem tra SePay.");
}

void setup() {
    Serial.begin(115200);
    // The existing huge_app layout reserves an unused filesystem partition.
    // Initialize it on first use; only /speech.mp3 is replaced afterwards.
    storageReady = LittleFS.begin(true);
    if (!storageReady) Serial.println("[FS] Khong khoi tao duoc LittleFS.");
    audio.setPinout(Config::I2S_BCLK, Config::I2S_LRC, Config::I2S_DOUT);
    audio.setVolume(min(Config::VOLUME, 21U));
    audio.forceMono(true);
    audio.setConnectionTimeout(5000, 10000);
    Serial.println("\nESP32 + MAX98357: DIN=25 BCLK=26 LRC=27");
    Serial.println("Nhap tone + Enter de thu loa khong can Internet; nhap 150000 + Enter de thu giong doc.");
    if (!sepayConfigured()) Serial.println("[SePay] Chua cau hinh token/tai khoan; chi chay thu loa.");
    if (Config::WIFI_SSID[0]) {
        WiFi.mode(WIFI_STA);
        WiFi.setAutoReconnect(true);
        WiFi.begin(Config::WIFI_SSID, Config::WIFI_PASSWORD);
        Serial.println("[WiFi] Dang ket noi mang 2.4 GHz...");
    } else {
        Serial.println("[WiFi] Dien include/config.h de dung TTS/SePay.");
    }
    lastPoll = millis() - Config::POLL_MS;
}

void loop() {
    audio.loop();
    readSerial();
    const bool connected = WiFi.status() == WL_CONNECTED;
    if (connected && !wifiWasConnected) {
        Serial.print("[WiFi] IP: ");
        Serial.println(WiFi.localIP());
        configTime(0, 0, "pool.ntp.org", "time.google.com");
    }
    if (!connected && wifiWasConnected) Serial.println("[WiFi] Mat ket noi; dang ket noi lai.");
    wifiWasConnected = connected;
    if (!connected || audio.isRunning()) {
        delay(1);
        return;
    }
    if (!greeted) {
        if (time(nullptr) < 1700000000) {
            delay(1);
            return;
        }
        greeted = true;
        speak("Loa thông báo chuyển khoản đã sẵn sàng.");
        return;
    }
    if (pendingIndex < pendingCount) {
        const Transaction transaction = pending[pendingIndex++];
        if (transaction.id > lastId) {
            lastId = transaction.id;
            if (transaction.amount) {
                Serial.printf("[SePay] ID=%llu, +%llu VND\n", static_cast<unsigned long long>(transaction.id),
                              static_cast<unsigned long long>(transaction.amount));
                speakAmount(transaction.amount);
            }
        }
        return;
    }
    if (sepayConfigured() && millis() - lastPoll >= Config::POLL_MS) {
        pollSepay(); // Only poll while idle: HTTPS must not starve MP3 decoding.
        lastPoll = millis();
    }
    delay(1);
}
