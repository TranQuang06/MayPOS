#pragma once
#include <stddef.h>
#include <string.h>

namespace dock {
// Only bounded protocol identifiers may enter logs, never arbitrary error text.
inline size_t diagnosticTokenLength(const char* value,size_t max) {
  if(!value) return 0;
  for(size_t n=0;n<=max;++n) {
    char c=value[n];
    if(!c) return n;
    if(!((c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='_')) return 0;
  }
  return 0;
}
inline const char* diagnosticSqlCode(const char* value) {
  size_t n=diagnosticTokenLength(value,8);
  return n==5||(n==8&&!strncmp(value,"PGRST",5))?value:"REDACTED";
}
inline const char* diagnosticDockError(const char* value) {
  size_t n=diagnosticTokenLength(value,64);
  return n>5&&!strncmp(value,"DOCK_",5)?value:"REDACTED";
}
} // namespace dock
