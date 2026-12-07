#!/usr/bin/env bash
set -euo pipefail
umask 077

if (( $# != 4 )); then
    printf '%s\n' 'Kullanım: bash scripts/release.sh SÜRÜM_KODU SÜRÜM_ADI HTTPS_APK_DİZİNİ HTTPS_MANİFEST_URL' >&2
    exit 2
fi
code="$1" name="$2" base="${3%/}" manifest="$4"
if [[ ! "$code" =~ ^[1-9][0-9]{0,8}$ || ! "$name" =~ ^[a-zA-Z0-9._-]{1,60}$ ||
      ! "$base" =~ ^https://[^[:space:]\"\\]+$ || ! "$manifest" =~ ^https://[^[:space:]\"\\]+$ ]]; then
    printf '%s\n' 'Geçerli sürüm ve HTTPS adresleri gerekli.' >&2
    exit 2
fi
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
keydir="$HOME/.android-keys"
export GAME_CAPTION_KEYSTORE="$keydir/game-caption.p12"
if [[ -z "${GAME_CAPTION_KEY_PASSWORD:-}" ]]; then
    read -r -s -p 'Game Caption imza parolası: ' GAME_CAPTION_KEY_PASSWORD
    printf '\n'
fi
export GAME_CAPTION_KEY_PASSWORD
mkdir -p "$keydir"
if [[ ! -f "$GAME_CAPTION_KEYSTORE" ]]; then
    keytool -genkeypair -storetype PKCS12 -keystore "$GAME_CAPTION_KEYSTORE" \
        -storepass:env GAME_CAPTION_KEY_PASSWORD -alias game-caption -keyalg RSA -keysize 3072 \
        -validity 10000 -dname 'CN=Game Caption' -noprompt
fi
"$root/gradlew" -p "$root" :phone:assembleRelease :tv:assembleRelease \
    "-PAPP_VERSION_CODE=$code" "-PAPP_VERSION_NAME=$name" "-PUPDATE_MANIFEST_URL=$manifest"
out="$root/build/release/$code"
mkdir -p "$out"
cp "$root/phone/build/outputs/apk/release/phone-release.apk" "$out/phone-release.apk"
cp "$root/tv/build/outputs/apk/release/tv-release.apk" "$out/tv-release.apk"
python3 - "$out" "$code" "$name" "$base" "${GAME_CAPTION_RELEASE_NOTES:-}" <<'PY'
import hashlib
import json
from pathlib import Path
import sys

directory, code, name, base, notes = sys.argv[1:]
root = Path(directory)
manifest = {}
for app in ("phone", "tv"):
    apk = root / f"{app}-release.apk"
    digest = hashlib.sha256()
    with apk.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    manifest[app] = {
        "versionCode": int(code),
        "versionName": name,
        "apkUrl": f"{base}/{apk.name}",
        "sha256": digest.hexdigest(),
        "notes": notes[:2000],
    }
(root / "game-caption-updates.json").write_text(
    json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
)
print(root)
PY
