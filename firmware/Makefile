# CSE322 home control - TM4C123GH6PM (EK-TM4C123GXL LaunchPad)
#
#   make            build build/home_control.{elf,bin,hex}
#   make flash      program over the LaunchPad's debug USB with OpenOCD
#   make flash-lm4  program with lm4flash (brew install lm4tools)
#   make monitor    open the USB serial console (115200 baud)

TARGET  := home_control
CROSS   ?= arm-none-eabi-
CC      := $(CROSS)gcc
OBJCOPY := $(CROSS)objcopy
SIZE    := $(CROSS)size

BUILD   := build
SRCS    := $(wildcard src/*.c)
OBJS    := $(patsubst src/%.c,$(BUILD)/%.o,$(SRCS))

CPU     := -mcpu=cortex-m4 -mthumb -mfloat-abi=soft
CFLAGS  := $(CPU) -std=c11 -Os -g3 -Wall -Wextra -Wshadow -Wno-unused-parameter \
           -ffreestanding -fno-builtin -fno-common -ffunction-sections -fdata-sections \
           -fno-tree-loop-distribute-patterns -MMD -MP
LDFLAGS := $(CPU) -T linker/tm4c123gh6pm.ld -nostdlib -nostartfiles \
           -Wl,--gc-sections -Wl,-Map=$(BUILD)/$(TARGET).map -Wl,--print-memory-usage
LDLIBS  := -lgcc

all: $(BUILD)/$(TARGET).bin $(BUILD)/$(TARGET).hex
	@$(SIZE) $(BUILD)/$(TARGET).elf

$(BUILD)/%.o: src/%.c | $(BUILD)
	$(CC) $(CFLAGS) -c $< -o $@

$(BUILD)/$(TARGET).elf: $(OBJS) linker/tm4c123gh6pm.ld
	$(CC) $(LDFLAGS) $(OBJS) $(LDLIBS) -o $@

$(BUILD)/$(TARGET).bin: $(BUILD)/$(TARGET).elf
	$(OBJCOPY) -O binary $< $@

$(BUILD)/$(TARGET).hex: $(BUILD)/$(TARGET).elf
	$(OBJCOPY) -O ihex $< $@

$(BUILD):
	mkdir -p $@

flash: $(BUILD)/$(TARGET).elf
	openocd -f board/ti_ek-tm4c123gxl.cfg -c "program $< verify reset exit"

flash-lm4: $(BUILD)/$(TARGET).bin
	lm4flash -v $<

monitor:
	python3 ../tools/serial_console.py

clean:
	rm -rf $(BUILD)

.PHONY: all flash flash-lm4 monitor clean

-include $(OBJS:.o=.d)
