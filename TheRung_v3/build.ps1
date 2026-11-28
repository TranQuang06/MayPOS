param(
    [ValidateSet(1,2)][int]$CardId = 1,
    [ValidateSet('Debug','Release')][string]$Configuration = 'Debug',
    [string]$Cosmic = 'C:\Program Files (x86)\COSMIC\FSE_Compilers\CXSTM8',
    [switch]$NativeTest
)
$ErrorActionPreference = 'Stop'
function Run-Tool([string]$Name, [string[]]$ToolArgs) {
    & (Join-Path $Cosmic $Name) @ToolArgs
    if ($LASTEXITCODE -ne 0) { throw "$Name failed: $LASTEXITCODE" }
}
Push-Location $PSScriptRoot
$oldPath = $env:PATH
try {
    $env:PATH = "$Cosmic;$oldPath"
    if ($NativeTest) {
        $testExe = Join-Path ([IO.Path]::GetTempPath()) "therung-core-$PID.exe"
        try {
            & python -m ziglang cc -std=c99 -Wall -Wextra -Werror "-DCARD_ID=$CardId" tests/core_test.c -o $testExe
            if ($LASTEXITCODE -ne 0) { throw 'Native core compilation failed' }
            & $testExe
            if ($LASTEXITCODE -ne 0) { throw 'Native core scenarios failed' }
        } finally { Remove-Item $testExe -Force -ErrorAction SilentlyContinue }
    }
    $common = @('+mods0', '-l', "-i$Cosmic\Hstm8", "-dCARD_ID=$CardId", "-co$Configuration\", "-cl$Configuration\")
    if ($Configuration -eq 'Debug') { $common += '-no' }
    Run-Tool 'cxstm8.exe' ($common + @('main.c'))
    Run-Tool 'cxstm8.exe' ($common + @('stm8_interrupt_vector.c'))
    $stem = "$Configuration\therung_v3_card$CardId"
    Run-Tool 'clnk.exe' @("-l$Cosmic\Lib", '-o', "$stem.sm8", '-m', "$stem.map", "$Configuration\therung_v3.lkf")
    Run-Tool 'chex.exe' @('-o', "$stem.s19", "$stem.sm8")
    Run-Tool 'chex.exe' @('-fi', '-o', "$stem.hex", "$stem.sm8")
    Run-Tool 'cvdwarf.exe' @("$stem.sm8")
    Write-Host "Built $stem (CARD_ID=$CardId). No device accessed."
} finally {
    $env:PATH = $oldPath
    Pop-Location
}
