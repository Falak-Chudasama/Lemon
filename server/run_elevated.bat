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

:: Stop any existing Lemon instance gracefully first so it cleans up DNS, then force-kill if needed
for /f "tokens=5" %%a in ('netstat -aon ^| findstr /C:"127.0.0.6:10000" /C:"127.0.0.1:10000" ^| findstr "LISTENING"') do (
    echo [Lemon] Stopping existing instance (PID %%a)...
    taskkill /PID %%a >nul 2>&1
    timeout /t 2 /nobreak >nul
    taskkill /F /PID %%a >nul 2>&1
)

:: Run FastAPI & DNS Engine (automatically manages PID-linked DNS failsafe watchdog)
echo [Lemon] Starting Lemon Desktop Backend (FastAPI + RFC 1035 DNS Resolver)...
if exist ".venv\Scripts\python.exe" (
    .venv\Scripts\python.exe run.py
) else (
    python run.py
)

:: On normal or crash exit, ensure ALL physical adapter DNS (IPv4 & IPv6) are clean
echo.
echo [Lemon] Engine terminated. Reverting physical adapter DNS...
powershell -NoProfile -NonInteractive -Command "Get-NetAdapter | Where-Object { $_.HardwareInterface -eq $true } | ForEach-Object { Get-DnsClientServerAddress -InterfaceAlias $_.Name -ErrorAction SilentlyContinue | Set-DnsClientServerAddress -ResetServerAddresses -ErrorAction SilentlyContinue }; Clear-DnsClientCache"
echo [Lemon] Physical adapters restored to automatic DHCP.
pause
