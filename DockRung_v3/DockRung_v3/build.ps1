param(
    [ValidateSet('Debug','Release')][string]$Configuration='Release',
    [string]$Toolchain='',
    [switch]$NativeTest,
    [switch]$ServoCalibration,
    [string]$HostCompiler='',
    [ValidateRange(10,1800)][int]$TimeoutSeconds=180
)
$ErrorActionPreference='Stop'
$root=$PSScriptRoot
$clock=[Diagnostics.Stopwatch]::StartNew()
$out=Join-Path $root $(if($ServoCalibration){'build/ServoCalibration/'+$Configuration}else{'build/'+$Configuration})
New-Item -ItemType Directory -Path $out -Force | Out-Null
function Invoke-Bounded([string]$Program,[string[]]$Arguments) {
    $remaining=$TimeoutSeconds-[int]$clock.Elapsed.TotalSeconds
    if($remaining -le 0){throw 'Overall local build deadline exceeded.'}
    $stdout=Join-Path $out 'process.stdout.log';$stderr=Join-Path $out 'process.stderr.log'
    $quoted=@($Arguments | ForEach-Object { '"'+($_ -replace '"','\"')+'"' })
    $p=New-Object Diagnostics.Process
    $p.StartInfo.FileName=$Program
    $p.StartInfo.WorkingDirectory=$root
    $p.StartInfo.Arguments=$quoted -join ' '
    $p.StartInfo.UseShellExecute=$false
    $p.StartInfo.CreateNoWindow=$true
    $p.StartInfo.RedirectStandardOutput=$true
    $p.StartInfo.RedirectStandardError=$true
    try {
        if(!$p.Start()){throw "Cannot start local tool: $Program"}
        $outputTask=$p.StandardOutput.ReadToEndAsync()
        $errorTask=$p.StandardError.ReadToEndAsync()
        if(!$p.WaitForExit($remaining*1000)) {
            & taskkill.exe /PID $p.Id /T /F | Out-Null
            throw "Local tool deadline exceeded: $Program"
        }
        $outputText=$outputTask.GetAwaiter().GetResult()
        $errorText=$errorTask.GetAwaiter().GetResult()
        [IO.File]::WriteAllText($stdout,$outputText)
        [IO.File]::WriteAllText($stderr,$errorText)
        if($outputText){Write-Output $outputText.TrimEnd()}
        if($errorText){Write-Output $errorText.TrimEnd()}
        if($p.ExitCode -ne 0){throw "$Program failed ($($p.ExitCode))."}
    } finally {$p.Dispose()}
}
if($NativeTest) {
    $hostPrefix=@()
    if(!$HostCompiler){
        $found=Get-Command clang,gcc -ErrorAction SilentlyContinue | Select-Object -First 1
        if($found){$HostCompiler=$found.Source}
        else {
            $python=Get-Command python -ErrorAction SilentlyContinue
            if($python){$HostCompiler=$python.Source;$hostPrefix=@('-m','ziglang','cc')}
        }
    } elseif([IO.Path]::GetFileNameWithoutExtension($HostCompiler) -eq 'zig') {$hostPrefix=@('cc')}
    elseif([IO.Path]::GetFileNameWithoutExtension($HostCompiler) -match '^python') {$hostPrefix=@('-m','ziglang','cc')}
    if(!$HostCompiler){throw 'Native tests need clang/gcc, Python with installed ziglang, or -HostCompiler <compiler.exe>. No compiler is downloaded.'}
    $common=$hostPrefix+@('-std=c11','-O1','-UNDEBUG','-Wall','-Wextra','-Werror',('-I'+(Join-Path $root 'Core/Inc')))
    foreach($card in 1,2) {
        Invoke-Bounded $HostCompiler ($common+@(('-DCARD_ID='+$card),'-c',(Join-Path $root 'tests/card_peer.c'),'-o',(Join-Path $out "card_peer$card.o")))
    }
    $test=Join-Path $out 'dock_core_test.exe'
    Invoke-Bounded $HostCompiler ($common+@((Join-Path $root 'tests/core_test.c'),(Join-Path $root 'Core/Src/dock_core.c'),(Join-Path $root 'Core/Src/dock_uart.c'),(Join-Path $out 'card_peer1.o'),(Join-Path $out 'card_peer2.o'),'-o',$test))
    Invoke-Bounded $test @()
    $calTest=Join-Path $out 'dock_servo_cal_test.exe'
    Invoke-Bounded $HostCompiler ($common+@((Join-Path $root 'tests/servo_cal_test.c'),(Join-Path $root 'Core/Src/dock_servo_cal.c'),'-o',$calTest))
    Invoke-Bounded $calTest @()
    Invoke-Bounded 'python' @((Join-Path $root 'tests/radio_driver_test.py'))
    return
}
if($Toolchain) {
    $gcc=if(Test-Path $Toolchain -PathType Leaf){$Toolchain}else{Join-Path $Toolchain 'arm-none-eabi-gcc.exe'}
} else {
    $found=Get-Command arm-none-eabi-gcc.exe -ErrorAction SilentlyContinue
    if($found){$gcc=$found.Source}else {
        $candidates=@('C:/ST/STM32CubeIDE*/STM32CubeIDE/plugins/com.st.stm32cube.ide.mcu.externaltools.gnu-tools-for-stm32.*/tools/bin/arm-none-eabi-gcc.exe',
            'C:/Program Files/STMicroelectronics/STM32Cube/STM32CubeIDE*/STM32CubeIDE/plugins/com.st.stm32cube.ide.mcu.externaltools.gnu-tools-for-stm32.*/tools/bin/arm-none-eabi-gcc.exe')
        $gcc=($candidates | ForEach-Object {Get-Item $_ -ErrorAction SilentlyContinue} | Sort-Object FullName -Descending | Select-Object -First 1).FullName
    }
}
if(!$gcc -or !(Test-Path $gcc)){throw 'Installed STM32CubeIDE GCC not found. Pass -Toolchain <GCC bin directory or arm-none-eabi-gcc.exe>.'}
$bin=Split-Path $gcc
$flags=@('-mcpu=cortex-m3','-mthumb','-std=gnu11','-ffunction-sections','-fdata-sections','-fno-common','-Wall','-Wextra','-DSTM32F103xB','-DUSE_HAL_DRIVER')
if($ServoCalibration){$flags+='-DDOCK_SERVO_CALIBRATION_MODE=1'}
$flags+=if($Configuration -eq 'Debug'){@('-Og','-g3')}else{@('-Os','-g')}
foreach($include in @('Core/Inc','Drivers/STM32F1xx_HAL_Driver/Inc','Drivers/STM32F1xx_HAL_Driver/Inc/Legacy','Drivers/CMSIS/Include','Drivers/CMSIS/Device/ST/STM32F1xx/Include')){$flags+='-I'+(Join-Path $root $include)}
$sources=@(Get-ChildItem (Join-Path $root 'Core/Src/*.c') | ForEach-Object {$_.FullName})
foreach($name in @('hal','hal_cortex','hal_flash','hal_flash_ex','hal_gpio','hal_gpio_ex','hal_pwr','hal_rcc','hal_rcc_ex')) {
    $sources+=Join-Path $root ('Drivers/STM32F1xx_HAL_Driver/Src/stm32f1xx_'+$name+'.c')
}
$sources+=Join-Path $root 'Core/Startup/startup_stm32f103c8tx.s'
$objects=@()
foreach($source in $sources) {
    $object=Join-Path $out (([IO.Path]::GetFileName($source))+'.o');$objects+=$object
    Invoke-Bounded $gcc ($flags+@('-c',$source,'-o',$object))
}
$artifact=if($ServoCalibration){'DockRung_v3_servo_cal_1'}else{'DockRung_v3'}
$elf=Join-Path $out ($artifact+'.elf');$map=Join-Path $out ($artifact+'.map')
Invoke-Bounded $gcc (@('-mcpu=cortex-m3','-mthumb','--specs=nano.specs','--specs=nosys.specs',('-T'+(Join-Path $root 'STM32F103C8TX_FLASH.ld')),'-Wl,--gc-sections','-Wl,--print-memory-usage',('-Wl,-Map='+$map),'-o',$elf)+$objects+@('-Wl,--start-group','-lc','-lm','-Wl,--end-group'))
Invoke-Bounded (Join-Path $bin 'arm-none-eabi-objcopy.exe') @('-O','ihex',$elf,(Join-Path $out ($artifact+'.hex')))
Invoke-Bounded (Join-Path $bin 'arm-none-eabi-objcopy.exe') @('-O','binary',$elf,(Join-Path $out ($artifact+'.bin')))
Invoke-Bounded (Join-Path $bin 'arm-none-eabi-size.exe') @($elf)
Write-Output 'Local build only: linker enforces FLASH 64KiB / RAM 20KiB. No upload, reset, probe, or COM actions.'
if($ServoCalibration){Write-Output 'MAINTENANCE IMAGE: slot 1 PA0/PA1 jog only; cloud/RF disabled. Restore normal firmware before POS use.'}
