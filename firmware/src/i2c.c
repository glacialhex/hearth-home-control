/*
 * i2c.c - I2C0 master on PB2 (SCL) / PB3 (SDA), polled, write-only.
 *
 * Each byte waits on the master's raw interrupt flag rather than the BUSY bit,
 * which can read clear for a few cycles after MCS is written. Every wait has a
 * timeout, so a missing or stuck device can never hang the main loop.
 */
#include "i2c.h"
#include "config.h"
#include "tm4c123_regs.h"

#define PB_SCL (1u << 2)
#define PB_SDA (1u << 3)
#define WAIT_LOOPS 40000u   /* ~2 ms at 80 MHz, far longer than one byte at 100 kHz */

void i2c_init(void)
{
    SYSCTL_RCGCI2C_R  |= 0x01u;
    SYSCTL_RCGCGPIO_R |= 0x02u;                          /* port B */
    while (!(SYSCTL_PRGPIO_R & 0x02u)) { }
    while (!(SYSCTL_PRI2C_R & 0x01u)) { }

    GPIO_AMSEL(GPIO_PORTB_BASE) &= ~(PB_SCL | PB_SDA);
    GPIO_AFSEL(GPIO_PORTB_BASE) |= PB_SCL | PB_SDA;
    GPIO_ODR(GPIO_PORTB_BASE)   |= PB_SDA;               /* SDA open-drain; SCL is driven by the I2C block */
    GPIO_PCTL(GPIO_PORTB_BASE)   = (GPIO_PCTL(GPIO_PORTB_BASE) & ~0x0000FF00u) | 0x00003300u;
    GPIO_PUR(GPIO_PORTB_BASE)   |= PB_SCL | PB_SDA;      /* weak pull-ups: with no display fitted the  */
    GPIO_DEN(GPIO_PORTB_BASE)   |= PB_SCL | PB_SDA;      /* lines idle high, so the probe gets a NACK */

    I2C0_MCR_R  = I2C_MCR_MFE;                           /* master mode */
    /* SCL = SYSCLK / (2 * (6 + 4) * (TPR + 1)) */
    I2C0_MTPR_R = SYSCLK_HZ / (20u * I2C_SPEED_HZ) - 1u;
    I2C0_MIMR_R = 0;
}

/* Starts one byte and waits for it. True when the byte was acknowledged. */
static bool step(uint32_t mcs)
{
    I2C0_MICR_R = 1u;
    I2C0_MCS_R = mcs;
    for (uint32_t i = 0; i < WAIT_LOOPS; i++) {
        if (I2C0_MRIS_R & 1u) {
            return !(I2C0_MCS_R & (I2C_MCS_ERROR | I2C_MCS_ARBLST));
        }
    }
    return false;
}

bool i2c_write(uint8_t addr, uint8_t prefix, const uint8_t *data, uint32_t n)
{
    I2C0_MSA_R = (uint32_t)addr << 1;                    /* R/S = 0: write */
    I2C0_MDR_R = prefix;
    if (!step(I2C_MCS_START | I2C_MCS_RUN | (n == 0 ? I2C_MCS_STOP : 0u))) goto fail;
    for (uint32_t i = 0; i < n; i++) {
        I2C0_MDR_R = data[i];
        if (!step(I2C_MCS_RUN | (i + 1u == n ? I2C_MCS_STOP : 0u))) goto fail;
    }
    return true;

fail:
    if (!(I2C0_MCS_R & I2C_MCS_ARBLST)) {
        I2C0_MICR_R = 1u;
        I2C0_MCS_R = I2C_MCS_STOP;                       /* release the bus */
        for (uint32_t i = 0; i < WAIT_LOOPS && !(I2C0_MRIS_R & 1u); i++) { }
    }
    return false;
}
