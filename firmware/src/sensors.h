#ifndef SENSORS_H
#define SENSORS_H

#include <stdbool.h>
#include <stdint.h>

void sensors_init(void);
void sensors_poll(void);                 /* non-blocking; call every loop */
int32_t sensors_light(void);             /* 0-100 %, or -1 when not enabled */
int32_t sensors_gas(void);               /* 0-100 %, or -1 when not enabled */
bool sensors_gas_alarm(void);

#endif
