#ifndef STORAGE_H
#define STORAGE_H

#include <stdbool.h>
#include <stdint.h>

bool storage_init(void);                     /* false if the EEPROM reports an error */
bool storage_load_limit(int32_t *limit);     /* false if nothing valid is stored */
void storage_save_limit(int32_t limit);

#endif
