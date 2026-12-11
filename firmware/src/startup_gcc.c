/*
 * startup_gcc.c - vector table and reset handler for GCC builds.
 * (Keil / IAR / CCS projects use their own startup file instead; see README.)
 */
#include <stddef.h>
#include <stdint.h>

extern int main(void);

extern uint32_t _sidata, _sdata, _edata, _sbss, _ebss, _estack;

void Reset_Handler(void);
void Default_Handler(void);

/* Handlers the firmware implements (weak so unused ones fall back to Default_Handler). */
void SysTick_Handler(void) __attribute__((weak, alias("Default_Handler")));
void GPIOA_Handler(void)   __attribute__((weak, alias("Default_Handler")));
void UART0_Handler(void)   __attribute__((weak, alias("Default_Handler")));
void UART1_Handler(void)   __attribute__((weak, alias("Default_Handler")));
void UART5_Handler(void)   __attribute__((weak, alias("Default_Handler")));
void GPIOF_Handler(void)   __attribute__((weak, alias("Default_Handler")));

#define VECTOR_COUNT (16 + 139)
#define IRQ(n) (16 + (n))

typedef void (*vector_t)(void);

/* Fill every slot with Default_Handler, then override the ones we use. */
#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Woverride-init"
__attribute__((section(".isr_vector"), used))
const vector_t g_vectors[VECTOR_COUNT] = {
    [0 ... VECTOR_COUNT - 1] = Default_Handler,
    [0]  = (vector_t)(uintptr_t)&_estack,
    [1]  = Reset_Handler,
    [7]  = 0, [8] = 0, [9] = 0, [10] = 0, [13] = 0,
    [15] = SysTick_Handler,
    [IRQ(0)]  = GPIOA_Handler,
    [IRQ(5)]  = UART0_Handler,
    [IRQ(6)]  = UART1_Handler,
    [IRQ(30)] = GPIOF_Handler,
    [IRQ(61)] = UART5_Handler,
};
#pragma GCC diagnostic pop

void Reset_Handler(void)
{
    uint32_t *src = &_sidata;
    uint32_t *dst = &_sdata;
    while (dst < &_edata) *dst++ = *src++;
    for (dst = &_sbss; dst < &_ebss;) *dst++ = 0;

    main();
    for (;;) { }
}

/* Any unexpected interrupt or fault parks here; the watchdog then resets the chip. */
void Default_Handler(void)
{
    for (;;) { }
}

/* GCC may emit calls to these even in freestanding code. */
void *memset(void *d, int c, size_t n)
{
    uint8_t *p = d;
    while (n--) *p++ = (uint8_t)c;
    return d;
}

void *memcpy(void *d, const void *s, size_t n)
{
    uint8_t *dp = d;
    const uint8_t *sp = s;
    while (n--) *dp++ = *sp++;
    return d;
}
