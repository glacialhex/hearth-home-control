/*
 * storage.c - keeps the temperature limit in the TM4C123's internal EEPROM,
 * so it survives a reset or power cut.  Block 0: word 0 = magic, word 1 = limit.
 */
#include "storage.h"
#include "config.h"
#include "tm4c123_regs.h"

#define MAGIC 0xC5E32201u

static bool s_ok;

static void small_delay(void)
{
    for (volatile int i = 0; i < 20; i++) { }
}

static bool wait_done(void)
{
    for (uint32_t i = 0; i < 2000000u; i++) {
        if (!(EEPROM_EEDONE_R & EEPROM_EEDONE_WORKING)) return true;
    }
    return false;
}

bool storage_init(void)
{
#if FEATURE_EEPROM
    SYSCTL_RCGCEEPROM_R |= 1u;
    small_delay();
    while (!(SYSCTL_PREEPROM_R & 1u)) { }
    if (!wait_done() || (EEPROM_EESUPP_R & EEPROM_EESUPP_ERR)) return s_ok = false;

    SYSCTL_SREEPROM_R |= 1u;            /* reset the module, as the datasheet's init asks */
    small_delay();
    SYSCTL_SREEPROM_R &= ~1u;
    small_delay();
    while (!(SYSCTL_PREEPROM_R & 1u)) { }
    if (!wait_done() || (EEPROM_EESUPP_R & EEPROM_EESUPP_ERR)) return s_ok = false;
    return s_ok = true;
#else
    return false;
#endif
}

static uint32_t read_word(uint32_t offset)
{
    EEPROM_EEBLOCK_R = 0;
    EEPROM_EEOFFSET_R = offset;
    return EEPROM_EERDWR_R;
}

static void write_word(uint32_t offset, uint32_t value)
{
    EEPROM_EEBLOCK_R = 0;
    EEPROM_EEOFFSET_R = offset;
    EEPROM_EERDWR_R = value;
    wait_done();
}

bool storage_load_limit(int32_t *limit)
{
    if (!s_ok || read_word(0) != MAGIC) return false;
    int32_t v = (int32_t)read_word(1);
    if (v < TEMP_LIMIT_MIN || v > TEMP_LIMIT_MAX) return false;
    *limit = v;
    return true;
}

void storage_save_limit(int32_t limit)
{
    if (!s_ok) return;
    if (read_word(1) != (uint32_t)limit) write_word(1, (uint32_t)limit);
    if (read_word(0) != MAGIC) write_word(0, MAGIC);
}
