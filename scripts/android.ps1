param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('dev', 'build', 'release', 'install', 'lint', 'format', 'check', 'logs', 'screenshot', 'clean')]
    [string]$Action
)

$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
$debugApk = 'app/build/outputs/apk/debug/app-debug.apk'
$releaseApk = 'app/build/outputs/apk/release/app-release-unsigned.apk'

function Invoke-Tool {
    param([string]$Executable, [string[]]$Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) {
        exit $LASTEXITCODE
    }
}

switch ($Action) {
    { $_ -in 'dev', 'build', 'install' } {
        Invoke-Tool '.\gradlew.bat' ':app:assembleDebug'
        if ($Action -eq 'dev') {
            Invoke-Tool 'android' @('run', "--apks=$debugApk")
        }
        if ($Action -eq 'install') {
            Invoke-Tool 'android' @('install', "--apks=$debugApk")
        }
    }
    'release' {
        Invoke-Tool '.\gradlew.bat' ':app:assembleRelease'
        Write-Output "Unsigned APK: $releaseApk"
    }
    'lint' {
        Invoke-Tool 'pnpm' @('exec', 'biome', 'lint', '.')
        Invoke-Tool '.\gradlew.bat' @(':app:ktlintCheck', ':app:lintDebug')
    }
    'format' {
        Invoke-Tool 'pnpm' @('exec', 'biome', 'format', '--write', '.')
        Invoke-Tool '.\gradlew.bat' ':app:ktlintFormat'
    }
    'check' {
        Invoke-Tool 'pnpm' @('exec', 'biome', 'check', '.')
        Invoke-Tool '.\gradlew.bat' @(':app:ktlintCheck', ':app:lintDebug', ':app:assembleDebug')
    }
    'logs' {
        $appProcess = & adb shell pidof -s org.persiansms.app
        if ($LASTEXITCODE -ne 0 -or -not $appProcess) {
            throw 'PersianSMS is not running on the connected Android device.'
        }
        Invoke-Tool 'adb' @('logcat', "--pid=$($appProcess.Trim())")
    }
    'screenshot' {
        New-Item -ItemType Directory -Force -Path 'artifacts' | Out-Null
        Invoke-Tool 'android' @('screen', 'capture', '-o', 'artifacts/persiansms.png')
    }
    'clean' {
        Invoke-Tool '.\gradlew.bat' ':app:clean'
    }
}
