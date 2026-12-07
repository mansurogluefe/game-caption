#!/usr/bin/env bash
set -euo pipefail

usage() {
    printf '%s\n' 'Kullanım: bash scripts/install.sh [--tv IP:PORT] [--phone SERI_VEYA_IP:PORT] [--overlay] [--camera] [--notifications]'
}

tv='' phone='' overlay=false camera=false notifications=false
while (( $# )); do
    case "$1" in
        --tv|--phone)
            (( $# >= 2 )) || { usage; exit 2; }
            [[ "$2" != -* && -n "$2" ]] || { usage; exit 2; }
            if [[ "$1" == --tv ]]; then tv="$2"; else phone="$2"; fi
            shift 2 ;;
        --overlay) overlay=true; shift ;;
        --camera) camera=true; shift ;;
        --notifications) notifications=true; shift ;;
        --help|-h) usage; exit 0 ;;
        *) usage; exit 2 ;;
    esac
done
[[ -n "$tv" || -n "$phone" ]] || { usage; exit 2; }
command -v adb >/dev/null || { printf '%s\n' 'Android SDK platform-tools (adb) PATH üzerinde bulunamadı.' >&2; exit 1; }
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"

install_app() {
    local device="$1" module="$2" package="com.gamecaption.$2"
    local apk="$root/$module/build/outputs/apk/debug/$module-debug.apk"
    [[ -f "$apk" ]] || { printf 'APK bulunamadı: %s\n' "$apk" >&2; exit 1; }
    if [[ "$device" == *:* ]]; then adb connect "$device"; fi
    if [[ "$(adb -s "$device" get-state)" != device ]]; then
        printf 'Cihaz yetkili/çevrimiçi değil: %s. Cihazda hata ayıklama onayını kontrol edin.\n' "$device" >&2
        exit 1
    fi
    adb -s "$device" install -r "$apk"
    if "$overlay"; then
        adb -s "$device" shell appops set "$package" SYSTEM_ALERT_WINDOW allow ||
            printf 'Üst katman izni verilemedi: %s\n' "$device" >&2
    fi
    if [[ "$module" == phone ]]; then
        if "$camera"; then
            adb -s "$device" shell pm grant "$package" android.permission.CAMERA ||
                printf 'Kamera izni verilemedi: %s\n' "$device" >&2
        fi
        if "$notifications" && [[ "$(adb -s "$device" shell getprop ro.build.version.sdk | tr -d '\r')" -ge 33 ]]; then
            adb -s "$device" shell pm grant "$package" android.permission.POST_NOTIFICATIONS ||
                printf 'Bildirim izni verilemedi: %s\n' "$device" >&2
        fi
    fi
    adb -s "$device" shell am start -n "$package/.MainActivity"
}

if [[ -n "$tv" ]]; then install_app "$tv" tv; fi
if [[ -n "$phone" ]]; then install_app "$phone" phone; fi
