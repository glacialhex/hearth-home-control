/*
 * system.c - 80 MHz clock, 1 ms SysTick time base, watchdog.
 */
#include "system.h"
#include "config.h"
#include "tm4c123_regs.h"

static volatile uint32_t s_ms;

void system_clock_init(void)
{
    /* Main oscillator on, then run the PLL from the 16 MHz crystal. */
    SYSCTL_RCC_R &= ~SYSCTL_RCC_MOSCDIS;
    for (volatile uint32_t i = 0; i < 100000u && !(SYSCTL_RIS_R & SYSCTL_RIS_MOSCPUPRIS); i++) { }

    SYSCTL_RCC2_R |= SYSCTL_RCC2_USERCC2;              /* use RCC2 fields               */
    SYSCTL_RCC2_R |= SYSCTL_RCC2_BYPASS2;              /* run from raw clock while setting up */
    SYSCTL_RCC_R   = (SYSCTL_RCC_R & ~SYSCTL_RCC_XTAL_M) | SYSCTL_RCC_XTAL_16MHZ;
    SYSCTL_RCC2_R &= ~SYSCTL_RCC2_OSCSRC2_M;           /* source = main oscillator       */
    SYSCTL_RCC2_R &= ~SYSCTL_RCC2_PWRDN2;              /* PLL on                         */
    SYSCTL_RCC2_R |= SYSCTL_RCC2_DIV400;               /* 400 MHz PLL output             */
    SYSCTL_RCC2_R  = (SYSCTL_RCC2_R & ~SYSCTL_RCC2_SYSDIV2_M) | (4u << 22); /* 400 / 5 = 80 MHz */
    while (!(SYSCTL_RIS_R & SYSCTL_RIS_PLLLRIS)) { }   /* wait for PLL lock              */
    SYSCTL_RCC2_R &= ~SYSCTL_RCC2_BYPASS2;             /* switch to the PLL              */
}

void systick_init(void)
{
    NVIC_ST_CTRL_R    = 0;
    NVIC_ST_RELOAD_R  = SYSCLK_HZ / 1000u - 1u;
    NVIC_ST_CURRENT_R = 0;
    NVIC_ST_CTRL_R    = 0x7;   /* core clock, interrupt, enable */
}

void SysTick_Handler(void)
{
    s_ms++;
}

uint32_t millis(void)
{
    return s_ms;
}

bool system_reset_was_watchdog(void)
{
    bool wdt = (SYSCTL_RESC_R & SYSCTL_RESC_WDT0) != 0;
    SYSCTL_RESC_R = 0;
    return wdt;
}

void watchdog_init(void)
{
#if FEATURE_WATCHDOG
    SYSCTL_RCGCWD_R |= 1u;
    while (!(SYSCTL_PRWD_R & 1u)) { }
    WDT0_LOAD_R = SYSCLK_HZ;            /* 1 s; reset fires on the 2nd timeout = 2 s hang */
    WDT0_TEST_R |= WDT_TEST_STALL;      /* pause while the debugger halts the CPU */
    WDT0_CTL_R |= WDT_CTL_RESEN | WDT_CTL_INTEN;
    WDT0_LOCK_R = 0;                    /* any value other than the key locks it */
#endif
}

void watchdog_feed(void)
{
#if FEATURE_WATCHDOG
    WDT0_LOCK_R = WDT_UNLOCK_KEY;
    WDT0_ICR_R = 1u;                    /* reload the counter */
    WDT0_LOCK_R = 0;
#endif
}
