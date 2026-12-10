#ifndef TEMP_H
#define TEMP_H

#include <stdbool.h>
#include <stdint.h>

void temp_init(void);
void temp_poll(void);                       /* call every loop: takes a sample every TEMP_SAMPLE_MS */
int32_t temp_read_now_tenths(void);         /* blocking single reading, used at boot */
bool temp_take_average(int32_t *tenths);    /* mean of the samples since the last call */

#endif
