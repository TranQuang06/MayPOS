#include "dock_diagnostics.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

int main() {
  assert(!strcmp(dock::diagnosticSqlCode("22023"),"22023"));
  assert(!strcmp(dock::diagnosticSqlCode("PGRST202"),"PGRST202"));
  assert(!strcmp(dock::diagnosticDockError("DOCK_FINAL_MISMATCH"),"DOCK_FINAL_MISMATCH"));
  const char* unsafe[]={nullptr,"","user@example.invalid","sb_publishable_fixture_key","Bearer secret.fixture.token","DOCK_ERROR\nTOKEN","DOCK_INVALID_UUID:session_id","DOCK_password","https://example.invalid"};
  for(const char* value:unsafe) {
    assert(!strcmp(dock::diagnosticSqlCode(value),"REDACTED"));
    assert(!strcmp(dock::diagnosticDockError(value),"REDACTED"));
  }
  char oversized[80];memset(oversized,'A',sizeof oversized);memcpy(oversized,"DOCK_",5);oversized[79]=0;
  assert(!strcmp(dock::diagnosticDockError(oversized),"REDACTED"));
  printf("[dock.http] /rest/v1/rpc/rpc_dock_simple_report status=400 code=%s error=%s\n",dock::diagnosticSqlCode("22023"),dock::diagnosticDockError("DOCK_FINAL_MISMATCH"));
  printf("[dock.http] /auth/v1/token status=400 code=%s error=%s\n",dock::diagnosticSqlCode("invalid_credentials"),dock::diagnosticDockError("fixture password must never reach logs"));
  puts("dock diagnostics redaction: PASS");
}
