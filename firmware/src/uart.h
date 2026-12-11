#ifndef UART_H
#define UART_H

#include <stdbool.h>

typedef enum {
    PORT_USB = 0,   /* UART0, PA0/PA1, LaunchPad USB virtual COM port */
    PORT_BT  = 1,   /* UART1, PB0/PB1, HC-05 (Bluetooth Classic, spec) */
    PORT_BLE = 2,   /* UART5, PE4/PE5, HM-10 (Bluetooth LE, for iPhones) */
    PORT_COUNT
} port_t;

void uart_init_all(void);
int  uart_getc(port_t p);                  /* -1 when nothing is waiting */
void uart_write(port_t p, const char *s);

#endif
