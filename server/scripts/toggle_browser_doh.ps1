<#
.SYNOPSIS
    Manages Browser DNS-over-HTTPS (DoH) & SafeSearch Registry Policies for Lemon DNS Shield.
.DESCRIPTION
    Configures or restores registry policies for Google Chrome, Microsoft Edge, and Brave Browser
    to prevent browsers from bypassing Lemon's local DNS filter via encrypted DoH, and enforces
    authoritative Google SafeSearch at the browser policy layer.
.PARAMETER Disable
    Disables browser DoH (DnsOverHttpsMode = "off") and enforces Google SafeSearch (ForceGoogleSafeSearch = 1).
.PARAMETER Restore
    Restores browser settings by removing DnsOverHttpsMode and ForceGoogleSafeSearch policy values.
.EXAMPLE
    .\toggle_browser_doh.ps1 -Disable
    .\toggle_browser_doh.ps1 -Restore
#>
param(
    [switch]$Disable,
    [switch]$Restore
)

if (-not $Disable -and -not $Restore) {
    Write-Host "Usage: .\toggle_browser_doh.ps1 -Disable | -Restore" -ForegroundColor Yellow
    exit 1
}

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Write-Host "[!] Administrator privileges required to modify HKLM policies." -ForegroundColor Red
    exit 1
}

$policies = @(
    "HKLM:\SOFTWARE\Policies\Google\Chrome",
    "HKLM:\SOFTWARE\Policies\Microsoft\Edge",
    "HKLM:\SOFTWARE\Policies\BraveSoftware\Brave-Browser"
)

if ($Disable) {
    Write-Host "[*] Hardening browser policies (Disabling DoH & Enforcing SafeSearch)..." -ForegroundColor Cyan
    foreach ($path in $policies) {
        if (-not (Test-Path $path)) {
            New-Item -Path $path -Force | Out-Null
        }
        # 1. Disable Browser DoH bypass
        Set-ItemProperty -Path $path -Name "DnsOverHttpsMode" -Value "off" -Type String -Force
        # 2. Force SafeSearch in Chrome / Edge / Brave
        Set-ItemProperty -Path $path -Name "ForceGoogleSafeSearch" -Value 1 -Type DWord -Force
        Write-Host "    [+] Applied DnsOverHttpsMode='off' and ForceGoogleSafeSearch=1 at $path" -ForegroundColor Green
    }
    Write-Host "[+] Browser DoH disabled & SafeSearch enforced. Browsers will strictly route through Lemon DNS." -ForegroundColor Green
} elseif ($Restore) {
    Write-Host "[*] Restoring Browser policies..." -ForegroundColor Cyan
    foreach ($path in $policies) {
        if (Test-Path $path) {
            Remove-ItemProperty -Path $path -Name "DnsOverHttpsMode" -ErrorAction SilentlyContinue
            Remove-ItemProperty -Path $path -Name "ForceGoogleSafeSearch" -ErrorAction SilentlyContinue
            Write-Host "    [-] Removed DnsOverHttpsMode and ForceGoogleSafeSearch from $path" -ForegroundColor Yellow
        }
    }
    Write-Host "[+] Browser policies restored to default." -ForegroundColor Green
}
