#include "AudioWorker.h"
#include "NetworkResources.h"
#include <Arduino.h>
#include <AudioFileSource.h>
#include <AudioGeneratorMP3.h>
#include <AudioOutputI2S.h>
#include <AudioLogger.h>
#include <Preferences.h>
#include <WiFi.h>
#include <algorithm>
#include <driver/i2s.h>
#include <time.h>
#include <esp_http_client.h>
#include <new>

// Arduino shadows the SDK bundle header with a different, empty-bundle API.
extern "C" esp_err_t esp_crt_bundle_attach(void* conf);
#ifndef RECEIPT_I2S_DOUT
#define RECEIPT_I2S_DOUT 25
#endif
#ifndef RECEIPT_I2S_BCLK
#define RECEIPT_I2S_BCLK 26
#endif
#ifndef RECEIPT_I2S_LRCK
#define RECEIPT_I2S_LRCK 27
#endif

namespace receipt {
static const char* digits[] = {"không","một","hai","ba","bốn","năm","sáu","bảy","tám","chín"};
static String groupWords(unsigned n, bool leading) {
    String text;
    auto appendWord = [&text](const char* s) { if (text.length()) text += ' '; text += s; };
    const unsigned hundreds = n/100, tens = n/10%10, units = n%10;
    if (hundreds || leading) { appendWord(digits[hundreds]); appendWord("trăm"); }
    if (tens > 1) { appendWord(digits[tens]); appendWord("mươi"); }
    else if (tens == 1) appendWord("mười");
    else if (units && (hundreds || leading)) appendWord("lẻ");
    if (units) appendWord(units == 1 && tens > 1 ? "mốt" : units == 5 && tens ? "lăm" : digits[units]);
    return text;
}
static String amountWords(int64_t amount) {
    const char* suffix[] = {"","nghìn","triệu","tỷ"};
    unsigned groups[4]{};
    for (unsigned& group : groups) { group = unsigned(amount%1000); amount /= 1000; }
    String out;
    for (int i=3;i>=0;--i) if (groups[i]) {
        const bool leading = out.length() && groups[i] < 100;
        if (out.length()) out += ' ';
        out += groupWords(groups[i],leading);
        if (i) { out += ' '; out += suffix[i]; }
    }
    return out;
}
static String encode(const String& text) {
    static const char hex[] = "0123456789ABCDEF";
    String out; out.reserve(text.length()*3);
    for (unsigned i=0;i<text.length();++i) {
        const unsigned char c = text[i];
        if ((c>='a' && c<='z') || (c>='A' && c<='Z') || (c>='0' && c<='9')) out += char(c);
        else { out += '%'; out += hex[c>>4]; out += hex[c&15]; }
    }
    return out;
}
// Borrow the leased API scratch area for the MP3 prefix, then use bounded pages.
// No API/TLS scan may reuse that prefix until playback and decoding finish.
class SpeechMemory : public AudioFileSource {
public:
    ~SpeechMemory() override {
        while (head_) { Page* next=head_->next; delete head_; head_=next; }
    }
    bool append(const uint8_t* bytes, size_t length) {
        if (length_ < NetworkScratchSize) {
            const size_t count=std::min<size_t>(length,NetworkScratchSize-length_);
            memcpy(networkScratch+length_,bytes,count);
            length_+=count; bytes+=count; length-=count;
        }
        while (length) {
            if (!tail_ || tail_->used==sizeof(tail_->bytes)) {
                // Leave room for the active TLS handshake/record buffers.
                if (ESP.getFreeHeap()<48000) return false;
                Page* page=new (std::nothrow) Page;
                if (!page) return false;
                if (tail_) tail_->next=page; else head_=page;
                tail_=page;
            }
            const size_t count=std::min(length,sizeof(tail_->bytes)-tail_->used);
            memcpy(tail_->bytes+tail_->used,bytes,count);
            tail_->used+=count; length_+=count; bytes+=count; length-=count;
        }
        return true;
    }
    uint32_t read(void* data, uint32_t length) override {
        if (!current_) current_=head_;
        uint8_t* out=static_cast<uint8_t*>(data);
        const uint32_t wanted=std::min(length,length_-position_);
        uint32_t remaining=wanted;
        const uint32_t prefix=std::min<uint32_t>(length_,NetworkScratchSize);
        if (position_<prefix) {
            const uint32_t count=std::min(remaining,prefix-position_);
            memcpy(out,networkScratch+position_,count);
            out+=count; position_+=count; remaining-=count;
        }
        while (remaining && current_) {
            const size_t count=std::min<size_t>(remaining,current_->used-pagePosition_);
            memcpy(out,current_->bytes+pagePosition_,count);
            out+=count; pagePosition_+=count; position_+=count; remaining-=count;
            if (pagePosition_==current_->used && current_->next) {
                current_=current_->next; pagePosition_=0;
            }
        }
        return wanted-remaining;
    }
    bool isOpen() override { return true; }
    uint32_t getSize() override { return length_; }
    uint32_t getPos() override { return position_; }
    bool close() override { return true; }
    bool complete() const { return position_==length_; }
private:
    struct Page { Page* next=nullptr; size_t used=0; uint8_t bytes[4096]; };
    Page *head_=nullptr, *tail_=nullptr, *current_=nullptr;
    uint32_t length_=0, position_=0;
    size_t pagePosition_=0;
};

struct SpeechDownload {
    SpeechMemory& source;
    explicit SpeechDownload(SpeechMemory& value) : source(value) {}
    bool isMp3=false;
    int error=0;
};
static esp_err_t receiveSpeech(esp_http_client_event_t* event) {
    SpeechDownload& download=*static_cast<SpeechDownload*>(event->user_data);
    if (event->event_id==HTTP_EVENT_ON_HEADER && !strcasecmp(event->header_key,"Content-Type"))
        download.isMp3=!strncasecmp(event->header_value,"audio/mpeg",10);
    if (event->event_id==HTTP_EVENT_ON_DATA) {
        constexpr uint32_t MaxSpeechBytes=96000;
        if (event->data_len<0 || uint32_t(event->data_len)>MaxSpeechBytes-download.source.getSize())
            download.error=9;
        else if (!download.source.append(static_cast<const uint8_t*>(event->data),size_t(event->data_len)))
            download.error=6;
        if (download.error) return ESP_FAIL;
    }
    return ESP_OK;
}
class ReceiptOutput : public AudioOutputI2S {
public:
    ReceiptOutput() : AudioOutputI2S(0,EXTERNAL_I2S,4,APLL_DISABLE) {}
    bool stop() override {
        // Keep one driver across phrases, and preserve the final queued samples
        // when the decoder stops at EOF. drain() flushes them before checkpoint.
        return i2sOn;
    }
    bool ConsumeSample(int16_t sample[2]) override {
        if (!AudioOutputI2S::ConsumeSample(sample)) return false;
        ++samples; return true;
    }
    bool drain() {
        // Four 128-sample DMA buffers: enqueue silence until every receipt
        // sample has physically left I2S before recording the audio checkpoint.
        int16_t silence[2]{};
        unsigned written=0;
        const uint32_t start=millis();
        while (written<512 && millis()-start<2000) {
            if (AudioOutputI2S::ConsumeSample(silence)) ++written;
            else vTaskDelay(pdMS_TO_TICKS(1));
        }
        return written==512;
    }
    uint32_t samples = 0;
};
static int speak(int64_t amount, ReceiptOutput& output) {
    if (WiFi.status()!=WL_CONNECTED) return 2;
    if (time(nullptr)<1704067200) return 5;
    // Public online TTS receives only the amount phrase, never bank credentials.
    const String phrase=String("Đã nhận ")+amountWords(amount)+" đồng";
    const String url=String("https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=vi&q=")+encode(phrase);
    // Classic ESP32 cannot reliably handshake API TLS while MP3 pages and
    // decoder coexist. Keep the heavy-resource lease until both are released;
    // UART/event delivery never takes this lease.
    TlsLease lease;
    if (!lease) return 3;
    SpeechMemory source;
    SpeechDownload download{source};
    {
        esp_http_client_config_t config{};
        config.url=url.c_str();
        config.user_agent="Mozilla/5.0";
        config.timeout_ms=10000;
        config.crt_bundle_attach=esp_crt_bundle_attach;
        config.disable_auto_redirect=true;
        config.event_handler=receiveSpeech;
        config.user_data=&download;
        esp_http_client_handle_t client=esp_http_client_init(&config);
        if (!client) return 6;
        esp_http_client_set_header(client,"Accept-Encoding","identity");
        const esp_err_t result=esp_http_client_perform(client);
        const int status=esp_http_client_get_status_code(client);
        const bool complete=esp_http_client_is_complete_data_received(client);
        esp_http_client_cleanup(client);
        if (download.error) return download.error;
        if (result!=ESP_OK) return 3;
        if (status!=200) return 7;
        if (!complete || !source.getSize()) return 13;
        if (!download.isMp3) return 8;
    }
    // HTTP/TLS is closed before decoder allocation; API waits for playback.
    AudioGeneratorMP3 decoder;
    bool decodeFailed=false;
    decoder.RegisterStatusCB([](void* data, int code, const char*) {
        if (code!=MAD_ERROR_BUFLEN) *static_cast<bool*>(data)=true;
    },&decodeFailed);
    output.samples = 0;
    bool started = decoder.begin(&source,&output);
    const uint32_t start = millis();
    if (started) while (decoder.isRunning() && millis()-start < 45000) {
        if (!decoder.loop()) break;
        vTaskDelay(pdMS_TO_TICKS(1));
    }
    const bool complete = started && !decodeFailed && source.complete() && output.samples > 0 &&
        millis()-start < 45000 && output.drain();
    decoder.stop();
    return complete ? 0 : 10;
}
static bool tone(ReceiptOutput& output) {
    if (!output.SetRate(16000) || !output.SetBitsPerSample(16) ||
        !output.SetChannels(2) || !output.begin()) return false;
    unsigned phase=0;
    const uint32_t start=millis();
    for (unsigned frame=0; frame<16000; ++frame) {
        phase=(phase+440)%16000;
        int16_t sample[2];
        sample[0]=sample[1]=phase<8000 ? 1800 : -1800;
        while (!output.ConsumeSample(sample)) {
            if (millis()-start>=3000) { output.stop(); return false; }
            vTaskDelay(pdMS_TO_TICKS(1));
        }
    }
    const bool complete=output.drain();
    output.stop();
    return complete;
}
bool AudioWorker::begin() {
    queue_ = xQueueCreate(16,sizeof(Speech));
    if (!queue_ || xTaskCreatePinnedToCore(run,"receipt-audio",8192,this,1,nullptr,1) != pdPASS) {
        error_ = 1; return false;
    }
    return true;
}
bool AudioWorker::enqueue(const Transaction& transaction) {
    Speech speech{}; copy(speech.id,transaction.id); copy(speech.account,transaction.account); speech.amount = transaction.amount;
    if (!queue_) { error_ = 1; return false; }
    ++pending_;
    if (xQueueSend(queue_,&speech,0) != pdTRUE) { --pending_; overflow_ = true; return false; }
    return true;
}
bool AudioWorker::test(int64_t amount) {
    if (!initialized_ || amount<0 || amount>MaxMoney) return false;
    unsigned idle=0;
    if (!pending_.compare_exchange_strong(idle,1)) return false;
    Speech speech{}; speech.amount=amount; speech.test=true;
    const int previous=testState_.exchange(1);
    if (xQueueSend(queue_,&speech,0)!=pdTRUE) {
        testState_=previous; --pending_; return false;
    }
    return true;
}
const char* AudioWorker::testState() const {
    switch (testState_.load()) {
    case 1: return "QUEUED"; case 2: return "RUNNING";
    case 3: return "OK"; case 4: return "ERROR";
    default: return "IDLE";
    }
}
const char* AudioWorker::error() const {
    if (overflow_) return "AUDIO_QUEUE_OVERFLOW";
    switch (error_.load()) {
    case 1: return "AUDIO_INIT_FAILED";
    case 2: return "AUDIO_WIFI_UNAVAILABLE";
    case 3: return "AUDIO_TLS_FAILED"; case 4: return "AUDIO_CHECKPOINT_FAILED";
    case 5: return "AUDIO_CLOCK_UNTRUSTED"; case 6: return "AUDIO_MEMORY_UNAVAILABLE";
    case 7: return "AUDIO_HTTP_FAILED"; case 8: return "AUDIO_INVALID_MIME";
    case 9: return "AUDIO_RESPONSE_TOO_LARGE"; case 10: return "AUDIO_DECODE_FAILED";
    case 11: return "AUDIO_I2S_FAILED"; case 13: return "AUDIO_INCOMPLETE_RESPONSE";
    default: return "";
    }
}
void AudioWorker::run(void* value) {
    AudioWorker& self = *static_cast<AudioWorker*>(value);
    audioLogger = &silencedLogger;
    ReceiptOutput output;
    const bool pins = output.SetPinout(RECEIPT_I2S_BCLK,RECEIPT_I2S_LRCK,RECEIPT_I2S_DOUT);
    output.SetGain(0.35f); output.SetOutputModeMono(true);
    Preferences prefs;
    const bool storage = prefs.begin("receipt-audio",false);
    if (!pins || !storage) { self.error_ = 1; vTaskDelete(nullptr); return; }
    struct Marker { char id[IdSize]{}; char bank[IdSize]{}; } marker;
    if (prefs.getBytesLength("marker")==sizeof(marker)) prefs.getBytes("marker",&marker,sizeof(marker));
    self.initialized_ = true;
    Speech speech;
    for (;;) {
        if (xQueueReceive(self.queue_,&speech,portMAX_DELAY) != pdTRUE) continue;
        if (speech.test) self.testState_=2;
        else if (!strcmp(marker.id,speech.id) && !strcmp(marker.bank,speech.account)) {
            --self.pending_; continue;
        }
        bool completed=false;
        const unsigned attempts=speech.test ? 1 : 2;
        for (unsigned attempt=0; attempt<attempts && !completed; ++attempt) {
            const int result=speech.test && !speech.amount ? (tone(output) ? 0 : 11) : speak(speech.amount,output);
            self.error_=result;
            completed=result==0;
            if (!completed && attempt+1<attempts) vTaskDelay(pdMS_TO_TICKS(3000));
        }
        if (speech.test) {
            self.testState_=completed ? 3 : 4;
            --self.pending_;
            memset(&speech,0,sizeof(speech));
            continue;
        }
        if (completed) {
            // AUDIO ONLY: a power cut before the checkpoint can repeat speech.
            Marker next; copy(next.id,speech.id); copy(next.bank,speech.account);
            const bool saved = prefs.putBytes("marker",&next,sizeof(next))==sizeof(next);
            if (saved) { marker=next; self.error_ = 0; }
            else self.error_ = 4;
        }
        memset(&speech,0,sizeof(speech));
        --self.pending_;
    }
}
}
