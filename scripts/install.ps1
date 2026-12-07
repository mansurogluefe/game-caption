param(
    [string]$Tv,
    [string]$Phone,
    [switch]$Overlay,
    [switch]$Camera,
    [switch]$Notifications
)

$ErrorActionPreference = "Stop"
if (-not $Tv -and -not $Phone) {
    throw "Kullanım: .\scripts\install.ps1 [-Tv IP:PORT] [-Phone SERI_VEYA_IP:PORT] [-Overlay] [-Camera] [-Notifications]"
}
Get-Command adb -ErrorAction Stop | Out-Null
$Root = Split-Path -Parent $PSScriptRoot

function Install-App([string]$Device, [string]$Module) {
    if ($Device.StartsWith("-")) { throw "Geçersiz cihaz adresi." }
    $Package = "com.gamecaption.$Module"
    $Apk = Join-Path $Root "$Module/build/outputs/apk/debug/$Module-debug.apk"
    if (-not (Test-Path -LiteralPath $Apk)) { throw "APK bulunamadı: $Apk" }
    if ($Device.Contains(":")) { & adb connect $Device }
    $State = & adb -s $Device get-state
    if ($LASTEXITCODE -ne 0 -or $State -ne "device") {
        throw "Cihaz yetkili/çevrimiçi değil: $Device. Cihazda hata ayıklama onayını kontrol edin."
    }
    & adb -s $Device install -r $Apk
    if ($LASTEXITCODE -ne 0) { throw "APK kurulamadı: $Device" }
    if ($Overlay) {
        & adb -s $Device shell appops set $Package SYSTEM_ALERT_WINDOW allow
        if ($LASTEXITCODE -ne 0) { Write-Warning "Üst katman izni verilemedi: $Device" }
    }
    if ($Module -eq "phone") {
        if ($Camera) {
            & adb -s $Device shell pm grant $Package android.permission.CAMERA
            if ($LASTEXITCODE -ne 0) { Write-Warning "Kamera izni verilemedi: $Device" }
        }
        if ($Notifications) {
            $Sdk = & adb -s $Device shell getprop ro.build.version.sdk
            if ($LASTEXITCODE -eq 0 -and [int]$Sdk -ge 33) {
                & adb -s $Device shell pm grant $Package android.permission.POST_NOTIFICATIONS
                if ($LASTEXITCODE -ne 0) { Write-Warning "Bildirim izni verilemedi: $Device" }
            }
        }
    }
    & adb -s $Device shell am start -n "$Package/.MainActivity"
    if ($LASTEXITCODE -ne 0) { throw "Uygulama açılamadı: $Device" }
}

if ($Tv) { Install-App $Tv "tv" }
if ($Phone) { Install-App $Phone "phone" }
