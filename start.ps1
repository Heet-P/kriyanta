# Starts the Kriyanta dev setup with one command:
#   1. the AI dev server (Vite serving /api/ai, Gemini key from app/.env.local) on 127.0.0.1:5173
#   2. the Kriyanta_Phone emulator, small, at the bottom-left of the screen
#   3. adb reverse tcp:5173 on every connected device (emulator and USB phone), so debug builds reach the server
#   4. opens Kriyanta on the emulator if it is installed
#
# Usage:  .\start.ps1   (or double-click start.cmd)
# Safe to run again: whatever is already running is left alone; the emulator window is just moved back into place.

# Not 'Stop': in Windows PowerShell 5.1 that turns adb's normal stderr chatter ("daemon starting") into errors.
$ErrorActionPreference = 'Continue'
$root     = $PSScriptRoot
$sdk      = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$adb      = Join-Path $sdk 'platform-tools\adb.exe'
$emulator = Join-Path $sdk 'emulator\emulator.exe'
$avd      = 'Kriyanta_Phone'
$port     = 5173
$package  = 'com.naanstop.kriyanta'
$logDir   = Join-Path $env:TEMP 'kriyanta'

function Step([string]$text) { Write-Host ''; Write-Host "> $text" -ForegroundColor Cyan }
function Ok([string]$text)   { Write-Host "  $text" -ForegroundColor Green }
function Warn([string]$text) { Write-Host "  $text" -ForegroundColor Yellow }

New-Item -ItemType Directory -Force $logDir | Out-Null
foreach ($tool in $adb, $emulator) { if (-not (Test-Path $tool)) { throw "Not found: $tool (is the Android SDK installed?)" } }

# ---------------------------------------------------------------- 1. AI dev server
Step 'AI dev server'
function Get-Listeners { @(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) }
$listeners = @(Get-Listeners)
if ($listeners.Count -gt 0) {
    if ($listeners | Where-Object { $_.LocalAddress -in '127.0.0.1', '0.0.0.0' }) {
        Ok "already running on port $port"
    } else {
        # A server on [::1] only cannot be reached through adb reverse.
        Warn "something is listening on [::1]:$port only, so the phone can't reach it."
        Warn "Close that server (its terminal) and run this script again."
    }
} else {
    $app = Join-Path $root 'app'
    if (-not (Test-Path (Join-Path $app 'node_modules'))) {
        Write-Host '  installing npm packages (first run only)...'
        Push-Location $app; npm install; Pop-Location
    }
    $cmd = "`$host.UI.RawUI.WindowTitle = 'Kriyanta AI server'; Set-Location '$app'; npx vite --host 127.0.0.1 --port $port --strictPort"
    Start-Process powershell -WindowStyle Minimized -ArgumentList '-NoExit', '-Command', $cmd
    $deadline = (Get-Date).AddSeconds(90)
    while (@(Get-Listeners).Count -eq 0 -and (Get-Date) -lt $deadline) { Start-Sleep -Milliseconds 500 }
    if (@(Get-Listeners).Count -gt 0) { Ok "started on http://127.0.0.1:$port (minimized window 'Kriyanta AI server')" }
    else { Warn "did not start within 90 s; open the 'Kriyanta AI server' window to see why" }
}

# ---------------------------------------------------------------- 2. Emulator
Step 'Emulator'
Add-Type -AssemblyName System.Windows.Forms
if (-not ('KriyantaWin' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class KriyantaWin {
    [DllImport("user32.dll")] public static extern bool MoveWindow(IntPtr hWnd, int x, int y, int w, int h, bool repaint);
    [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int cmd);
}
'@
}

function Get-EmulatorWindow {
    Get-Process -Name 'qemu-system-x86_64' -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
}

& $adb start-server 2>$null | Out-Null
if (Get-Process -Name 'qemu-system-x86_64' -ErrorAction SilentlyContinue) {
    Ok 'already running'
} else {
    Start-Process $emulator -WindowStyle Hidden `
        -ArgumentList '-avd', $avd, '-gpu', 'host', '-no-boot-anim', '-netdelay', 'none', '-netspeed', 'full' `
        -RedirectStandardOutput (Join-Path $logDir 'emulator.log') -RedirectStandardError (Join-Path $logDir 'emulator-err.log')
    Ok "starting $avd (log: $logDir\emulator.log)"
}

# Small, bottom-left: 70% of the screen's usable height, phone aspect (1080 x 2400), 10 px from the edges.
$deadline = (Get-Date).AddSeconds(90)
while (-not ($win = Get-EmulatorWindow) -and (Get-Date) -lt $deadline) { Start-Sleep -Milliseconds 500 }
if ($win) {
    $area = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
    $h = [int]($area.Height * 0.70)
    $w = [int]($h * 1080 / 2400)
    $x = $area.Left + 11
    $y = $area.Bottom - $h - 10
    [KriyantaWin]::ShowWindow($win.MainWindowHandle, 9) | Out-Null   # SW_RESTORE
    [KriyantaWin]::MoveWindow($win.MainWindowHandle, $x, $y, $w, $h, $true) | Out-Null
    Ok "window placed at bottom-left (${w}x${h})"
} else {
    Warn 'no emulator window after 90 s; see the log above'
}

# Wait for Android to finish booting.
$serial = $null
$deadline = (Get-Date).AddSeconds(240)
while ((Get-Date) -lt $deadline) {
    $serial = (& $adb devices) | Select-String '^(emulator-\d+)\s+device' | ForEach-Object { $_.Matches[0].Groups[1].Value } | Select-Object -First 1
    if ($serial -and ((& $adb -s $serial shell getprop sys.boot_completed 2>$null) -match '1')) { break }
    Start-Sleep -Seconds 2
}
if ($serial) { Ok "booted ($serial)" } else { Warn 'did not finish booting within 4 minutes' }

# ---------------------------------------------------------------- 3. adb reverse on every device
Step 'Connecting devices to the AI server'
$devices = (& $adb devices) | Select-String '^(\S+)\s+device$' | ForEach-Object { $_.Matches[0].Groups[1].Value }
if (-not $devices) { Warn 'no devices connected' }
foreach ($d in $devices) {
    & $adb -s $d reverse "tcp:$port" "tcp:$port" | Out-Null
    $model = (& $adb -s $d shell getprop ro.product.model).Trim()
    Ok "$d ($model): localhost:$port on the device -> this PC"
}

# ---------------------------------------------------------------- 4. Open the app
Step 'Kriyanta'
if ($serial) {
    if ((& $adb -s $serial shell pm list packages $package) -match $package) {
        & $adb -s $serial shell monkey -p $package -c android.intent.category.LAUNCHER 1 2>$null | Out-Null
        Ok "opened on $serial"
    } else {
        Warn "not installed on the emulator. Build and install: cd android; ./kbuild :app:installDebug"
    }
}

Write-Host ''
Write-Host 'Ready.' -ForegroundColor Green
