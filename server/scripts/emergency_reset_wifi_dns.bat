@echo off
setlocal
:: ========================================================
:: LEMON DESKTOP - EMERGENCY WI-FI DNS RESTORATION SCRIPT
:: Restores physical network adapters (Wi-Fi) to DHCP DNS
:: Flushes Windows DNS client resolver cache
:: Safe & non-destructive: Never disables the Wi-Fi adapter
:: ========================================================

net session >nul 2>&1
if %errorLevel% neq 0 (
    echo [ELEVATION] Requesting Administrator privileges to reset DNS...
    powershell -NoProfile -ExecutionPolicy Bypass -Command "Start-Process cmd -ArgumentList '/c \"\"%~f0\"\"' -Verb RunAs"
    exit /b
)

echo ========================================================
echo LEMON DESKTOP - EMERGENCY WI-FI DNS RESTORATION
echo ========================================================
echo Scanning active physical hardware adapters...

powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$adapters = Get-NetAdapter | Where-Object { $_.HardwareInterface -eq $true }; ^
   if (-not $adapters) { ^
       Write-Host '[!] No physical network adapters found.' -ForegroundColor Yellow; ^
   } else { ^
       foreach ($a in $adapters) { ^
           Write-Host ('[*] Resetting IPv4 & IPv6 DNS on adapter: ' + $a.Name + ' (' + $a.InterfaceDescription + ')...'); ^
           Set-DnsClientServerAddress -InterfaceAlias $a.Name -ResetServerAddresses -ErrorAction Continue; ^
           Set-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 -ResetServerAddresses -ErrorAction SilentlyContinue; ^
       } ^
   }; ^
   Enable-NetAdapterBinding -Name 'Wi-Fi' -ComponentId 'ms_tcpip6' -ErrorAction SilentlyContinue; ^
   Clear-DnsClientCache; ^
   Write-Host '[+] Successfully restored Wi-Fi DNS to automatic DHCP!' -ForegroundColor Green; ^
   Write-Host '[+] Windows DNS client resolver cache flushed.' -ForegroundColor Green; ^
   Get-DnsClientServerAddress -InterfaceAlias 'Wi-Fi' | Select-Object InterfaceAlias, AddressFamily, ServerAddresses | Format-Table -AutoSize"

echo ========================================================
echo DNS restoration complete. You may close this window.
pause
