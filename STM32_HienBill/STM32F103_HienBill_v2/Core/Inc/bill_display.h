#ifndef BILL_DISPLAY_H
#define BILL_DISPLAY_H
#include "bill_protocol.h"
void bill_display_screen(const BillScreen *screen);
void bill_display_waiting(void);
void bill_display_stale(void);
#endif
