param(
    [ValidateSet('run', 'build', 'check')][string]$Action = 'run'
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

if (-not (Get-Command java -ErrorAction SilentlyContinue) -or -not (Get-Command javac -ErrorAction SilentlyContinue)) {
    throw 'Can cai JDK 21 (java va javac trong PATH).'
}
$javaVersion = (& java --version | Select-Object -First 1)
if ($javaVersion -notmatch '(?:java|openjdk) (\d+)' -or [int]$Matches[1] -lt 21) {
    throw "Can JDK 21 tro len; dang dung: $javaVersion"
}

$version = '3.9.9'
$cache = Join-Path $env:LOCALAPPDATA 'MayPos\tools'
$mavenHome = Join-Path $cache "apache-maven-$version"
$maven = Join-Path $mavenHome 'bin\mvn.cmd'
if (-not (Test-Path $maven -PathType Leaf)) {
    New-Item -ItemType Directory -Path $cache -Force | Out-Null
    $zip = Join-Path $cache "apache-maven-$version-bin.zip"
    $url = "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/$version/apache-maven-$version-bin.zip"
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    Write-Host "Downloading Maven $version (first run only)..."
    try {
        Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $zip
        $expected = (Invoke-WebRequest -UseBasicParsing -Uri "$url.sha512").Content.Trim().Split(' ')[0]
        $actual = (Get-FileHash -Algorithm SHA512 -LiteralPath $zip).Hash
        if ($actual -ine $expected) { throw 'Maven SHA512 verification failed.' }
        Expand-Archive -LiteralPath $zip -DestinationPath $cache -Force
    } finally {
        if (Test-Path $zip) { Remove-Item -LiteralPath $zip -Force }
    }
}

Push-Location $PSScriptRoot
try {
    switch ($Action) {
        'build' { & $maven '--batch-mode' 'verify' }
        'check' { & $maven '--batch-mode' 'compile' 'javafx:run' '-Djavafx.args=--check-config' }
        'run' { & $maven '--batch-mode' 'compile' 'javafx:run' }
    }
    if ($LASTEXITCODE -ne 0) { throw "Maven exited with code $LASTEXITCODE" }
} finally {
    Pop-Location
}
