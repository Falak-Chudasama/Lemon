@echo off
:: Lemon Desktop Windows 11 Elevated Launcher
:: Requests UAC elevation to allow binding local DNS (127.0.0.6:53 & ::1:53) to active physical adapters.

net session >nul 2>&1
if %errorLevel% neq 0 (
    echo [Lemon] Requesting Administrator elevation for Windows 11 DNS Firewall enforcement...
    powershell -NoProfile -Command "Start-Process cmd.exe -ArgumentList '/c cd /d ""%~dp0"" && run_elevated.bat' -Verb RunAs"
    exit /b
)

title Lemon Desktop Engine [Elevated]
cd /d "%~dp0"

echo ======================================================================
echo             LEMON DESKTOP ENGINE (WINDOWS 11 ELEVATED)
echo ======================================================================
echo Administrator privileges: CONFIRMED.
echo Working Directory: %CD%
echo.

:: Check and terminate any existing Lemon instance on port 10000 or port 53
for /f "tokens=5" %%a in ('netstat -aon ^| findstr /C:"127.0.0.6:10000" /C:"127.0.0.6:53" ^| findstr "LISTENING"') do (
    echo [Lemon] Stopping existing instance (PID %%a)...
    taskkill /F /PID %%a >nul 2>&1
)

:: Launch background DNS Watchdog failsafe
if exist "scripts\dns_watchdog.py" (
    echo [Lemon] Starting background DNS failsafe watchdog...
    start /B .venv\Scripts\python.exe scripts\dns_watchdog.py
)

:: Run FastAPI & DNS Engine
echo [Lemon] Starting Lemon Desktop Backend (FastAPI + RFC 1035 DNS Resolver)...
.venv\Scripts\python.exe run.py

:: On normal or crash exit, ensure DNS is clean
echo.
echo [Lemon] Engine terminated. Reverting physical adapter DNS...
powershell -NoProfile -NonInteractive -Command "Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true } | ForEach-Object { Set-DnsClientServerAddress -InterfaceAlias $_.Name -ResetServerAddresses }; Clear-DnsClientCache"
echo [Lemon] Physical adapters restored to automatic DHCP.
pause
