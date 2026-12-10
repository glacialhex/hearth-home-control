/*
 * temp.c - LM35 on PE3 (AIN0), ADC0 sample sequencer 3, software triggered.
 *
 * Each conversion is averaged 64x in hardware. One conversion is started every
 * TEMP_SAMPLE_MS; temp_take_average() returns the mean of those since the last
 * call, in tenths of a degree (LM35: 10 mV/degC, so 1 mV = 0.1 degC).
 */
#include "temp.h"
#include "config.h"
#include "system.h"
#include "tm4c123_regs.h"

#define PE_LM35 (1u << 3)
#define SS3     (1u << 3)

static uint32_t s_sum, s_count, s_last_ms;
static bool s_busy;

static int32_t raw_to_tenths(uint32_t raw_sum, uint32_t n)
{
    /* tenths = mV = raw * VREF / 4096, rounded */
    uint32_t den = n * 4096u;
    return (int32_t)((raw_sum * ADC_VREF_MV + den / 2u) / den) + TEMP_OFFSET_TENTHS;
}

void temp_init(void)
{
    SYSCTL_RCGCADC_R  |= 0x01u;
    SYSCTL_RCGCGPIO_R |= 0x10u;                           /* port E */
    while (!(SYSCTL_PRGPIO_R & 0x10u)) { }
    while (!(SYSCTL_PRADC_R & 0x01u)) { }

    GPIO_DIR(GPIO_PORTE_BASE)   &= ~PE_LM35;
    GPIO_AFSEL(GPIO_PORTE_BASE) |= PE_LM35;
    GPIO_DEN(GPIO_PORTE_BASE)   &= ~PE_LM35;
    GPIO_AMSEL(GPIO_PORTE_BASE) |= PE_LM35;               /* analog mode */

    ADC0_CC_R     = 0x1;                                  /* ADC clock = 16 MHz PIOSC */
    ADC0_PC_R     = 0x1;                                  /* 125 ksps */
    ADC0_ACTSS_R &= ~SS3;
    ADC0_EMUX_R  &= ~0xF000u;                             /* SS3 triggered by software */
    ADC0_SSMUX3_R = 0;                                    /* AIN0 = PE3 */
    ADC0_SSCTL3_R = 0x6;                                  /* IE0 | END0 */
    ADC0_IM_R    &= ~SS3;                                 /* polled, no interrupt */
    ADC0_SAC_R    = 0x6;                                  /* 64x hardware averaging */
    ADC0_ISC_R    = SS3;
    ADC0_ACTSS_R |= SS3;

    s_last_ms = millis();
}

int32_t temp_read_now_tenths(void)
{
    while (s_busy && !(ADC0_RIS_R & SS3)) { }             /* let a running conversion finish */
    ADC0_ISC_R = SS3;
    ADC0_PSSI_R = SS3;
    while (!(ADC0_RIS_R & SS3)) { }
    uint32_t raw = ADC0_SSFIFO3_R & 0xFFFu;
    ADC0_ISC_R = SS3;
    s_busy = false;
    return raw_to_tenths(raw, 1);
}

void temp_poll(void)
{
    if (s_busy) {
        if (!(ADC0_RIS_R & SS3)) return;
        s_sum += ADC0_SSFIFO3_R & 0xFFFu;
        s_count++;
        ADC0_ISC_R = SS3;
        s_busy = false;
    }
    if (every_ms(&s_last_ms, TEMP_SAMPLE_MS)) {
        ADC0_PSSI_R = SS3;
        s_busy = true;
    }
}

bool temp_take_average(int32_t *tenths)
{
    if (s_count == 0) return false;
    *tenths = raw_to_tenths(s_sum, s_count);
    s_sum = 0;
    s_count = 0;
    return true;
}
