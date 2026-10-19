# GNU Make, ARM GCC and PowerShell (Windows); no CubeIDE workspace required.
# make ARM_GCC="C:/path/to/tools/bin" all
TARGET := STM32_HienBill
BUILD := build
ARM_GCC ?=
PREFIX := $(if $(ARM_GCC),$(ARM_GCC)/,)arm-none-eabi-
CC := "$(PREFIX)gcc"
OBJCOPY := "$(PREFIX)objcopy"
SIZE := "$(PREFIX)size"

HAL_DIR := Drivers/STM32F4xx_HAL_Driver/Src
HAL_MODULES := hal hal_cortex hal_dma hal_dma_ex hal_exti hal_flash hal_flash_ex hal_flash_ramfunc hal_gpio hal_pwr hal_pwr_ex hal_rcc hal_rcc_ex hal_spi hal_uart
C_SOURCES := Core/Src/main.c Core/Src/stm32f4xx_hal_msp.c Core/Src/stm32f4xx_it.c Core/Src/system_stm32f4xx.c \
 Core/Src/st7789.c Core/Src/bill_protocol.c Core/Src/bill_font.c Core/Src/bill_display.c Core/Src/bill_app.c \
 $(addprefix $(HAL_DIR)/stm32f4xx_,$(addsuffix .c,$(HAL_MODULES)))
ASM_SOURCE := Core/Startup/startup_stm32f411ceux.s
OBJECTS := $(addprefix $(BUILD)/,$(C_SOURCES:.c=.o)) $(BUILD)/$(ASM_SOURCE:.s=.o)
CPU := -mcpu=cortex-m4 -mthumb -mfpu=fpv4-sp-d16 -mfloat-abi=hard
INCLUDES := -ICore/Inc -IDrivers/STM32F4xx_HAL_Driver/Inc -IDrivers/STM32F4xx_HAL_Driver/Inc/Legacy \
 -IDrivers/CMSIS/Device/ST/STM32F4xx/Include -IDrivers/CMSIS/Include
CFLAGS := $(CPU) -std=c11 -Os -g3 -Wall -Wextra -fno-common -ffunction-sections -fdata-sections \
 -fstack-usage -MMD -MP -DUSE_HAL_DRIVER -DSTM32F411xE $(INCLUDES)
# STM32 Reset_Handler owns startup; keep constructor hooks, not hosted crt0/exit.
LDFLAGS := $(CPU) -nostartfiles -TSTM32F411CEUX_FLASH.ld --specs=nano.specs --specs=nosys.specs \
 -Wl,--gc-sections,-Map=$(BUILD)/$(TARGET).map,--print-memory-usage -static

.PHONY: all clean
all: $(BUILD)/$(TARGET).elf $(BUILD)/$(TARGET).hex $(BUILD)/$(TARGET).bin

$(BUILD)/%.o: %.c
	@powershell -NoProfile -Command "New-Item -ItemType Directory -Force -Path '$(dir $@)' | Out-Null"
	$(CC) $(CFLAGS) -c "$<" -o "$@"

$(BUILD)/%.o: %.s
	@powershell -NoProfile -Command "New-Item -ItemType Directory -Force -Path '$(dir $@)' | Out-Null"
	$(CC) $(CPU) -x assembler-with-cpp -g3 -c "$<" -o "$@"

$(BUILD)/$(TARGET).elf: $(OBJECTS) STM32F411CEUX_FLASH.ld Makefile
	$(CC) -l:crti.o -l:crtbegin.o $(OBJECTS) $(LDFLAGS) -Wl,--start-group -lc -lm -Wl,--end-group -l:crtend.o -l:crtn.o -o "$@"
	$(SIZE) "$@"

$(BUILD)/$(TARGET).hex: $(BUILD)/$(TARGET).elf
	$(OBJCOPY) -O ihex "$<" "$@"

$(BUILD)/$(TARGET).bin: $(BUILD)/$(TARGET).elf
	$(OBJCOPY) -O binary "$<" "$@"

clean:
	@powershell -NoProfile -Command "if (Test-Path '$(BUILD)') { Remove-Item -Recurse -Force '$(BUILD)' }"

-include $(OBJECTS:.o=.d)
