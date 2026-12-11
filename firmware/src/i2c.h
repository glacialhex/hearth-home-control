#ifndef I2C_H
#define I2C_H

#include <stdbool.h>
#include <stdint.h>

void i2c_init(void);
/* Writes 'prefix' then 'n' bytes of 'data' in one transaction. False on NACK or timeout. */
bool i2c_write(uint8_t addr, uint8_t prefix, const uint8_t *data, uint32_t n);

#endif
