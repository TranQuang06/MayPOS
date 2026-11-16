#pragma once
#include <stddef.h>
#include <stdint.h>
#include <string.h>

namespace receipt {
// Length is the raw line length, not strlen: embedded NUL must not hide a suffix.
inline bool discoveryNonce(const char* line, size_t length) {
    constexpr char prefix[] = "POS_IDENTIFY ";
    if (length != sizeof(prefix)-1+32 || memcmp(line,prefix,sizeof(prefix)-1)) return false;
    for (size_t i=sizeof(prefix)-1;i<length;++i)
        if (!((line[i]>='0' && line[i]<='9') || (line[i]>='a' && line[i]<='f'))) return false;
    return true;
}
inline void deviceMacId(const uint8_t (&mac)[6], char (&id)[13]) {
    constexpr char hex[] = "0123456789ABCDEF";
    for (size_t i=0;i<6;++i) { id[i*2]=hex[mac[i]>>4]; id[i*2+1]=hex[mac[i]&15]; }
    id[12]=0;
}
}
