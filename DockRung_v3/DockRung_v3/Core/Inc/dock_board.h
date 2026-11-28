#ifndef DOCK_BOARD_H
#define DOCK_BOARD_H
#include "dock_core.h"
void dock_board_init(void);
DockIo dock_board_io(void);
void dock_board_service(Dock *,DockParser *);
void dock_board_inputs(bool [2],bool [2]);
void dock_board_uart_irq(void);
void dock_board_radio_irq(void);
#endif
