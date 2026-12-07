#!/usr/bin/env bash
set -euo pipefail
umask 077

if (( $# != 3 )); then
    printf '%s\n' 'Kullanım: bash scripts/release.sh SÜRÜM_KODU SÜRÜM_ADI GITHUB_ETİKETİ' >&2
    exit 2
fi
code="$1" name="$2" tag="$3"
if [[ ! "$code" =~ ^[1-9][0-9]{0,8}$ || "$code" -gt 209999999 || ! "$name" =~ ^[a-zA-Z0-9._-]{1,60}$ ||
      ! "$tag" =~ ^[a-zA-Z0-9][a-zA-Z0-9._-]{0,59}$ ]]; then
    printf '%s\n' 'Geçerli sürüm ve GitHub etiketi gerekli.' >&2
    exit 2
fi
releases="https://github.com/mansurogluefe/game-caption/releases"
base="$releases/download/$tag"
manifest="$releases/latest/download/game-caption-updates.json"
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
    -PAPP_ABI_SPLITS=true "-PAPP_VERSION_CODE=$code" "-PAPP_VERSION_NAME=$name" "-PUPDATE_MANIFEST_URL=$manifest"
out="$root/build/release/$code"
mkdir -p "$out"
python3 - "$root" "$out" "$code" "$name" "$base" "${GAME_CAPTION_RELEASE_NOTES:-}" <<'PY'
import hashlib
import json
from pathlib import Path
from shutil import copyfile
import sys

project, directory, code, name, base, notes = sys.argv[1:]
out = Path(directory)
abi_codes = {"armeabi-v7a": 1, "arm64-v8a": 2}
by_abi = {abi: {} for abi in abi_codes}
for app in ("phone", "tv"):
    build = Path(project) / app / "build/outputs/apk/release"
    outputs = json.loads((build / "output-metadata.json").read_text())["elements"]
    for abi, suffix in abi_codes.items():
        (element,) = [e for e in outputs if any(f["filterType"] == "ABI" and f["value"] == abi for f in e["filters"])]
        version = int(code) * 10 + suffix
        if element["versionCode"] != version or element["versionName"] != name:
            raise ValueError(f"Unexpected version for {app} {abi}: {element}")
        apk = out / f"{app}-{abi}-release.apk"
        copyfile(build / element["outputFile"], apk)
        digest = hashlib.sha256()
        with apk.open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(chunk)
        by_abi[abi][app] = {
            "versionCode": version,
            "versionName": name,
            "apkUrl": f"{base}/{apk.name}",
            "sha256": digest.hexdigest(),
            "notes": notes[:2000],
        }
(out / "game-caption-updates.json").write_text(
    json.dumps({"byAbi": by_abi}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
)
print(out)
PY
