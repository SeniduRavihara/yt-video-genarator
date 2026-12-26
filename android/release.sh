#!/usr/bin/env bash
# Builds the signed release APK. The key and its password stay outside the project.
set -euo pipefail
cd "$(dirname "$0")"

keys="${CINEMATIC_KEYS:-$HOME/.config/cinematic-scroll}"
for file in release.jks password; do
    [[ -f "$keys/$file" ]] || { echo "Missing $keys/$file. Restore it from your backup." >&2; exit 1; }
done
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-temurin-jdk}"
export CINEMATIC_KEYSTORE="$keys/release.jks"
CINEMATIC_KEYSTORE_PASSWORD="$(<"$keys/password")"
export CINEMATIC_KEYSTORE_PASSWORD

# The configuration cache would write the password into the project folder.
./gradlew --no-configuration-cache "${@:---offline}" lintRelease assembleRelease
echo "Ready: $PWD/app/build/outputs/apk/release/app-release.apk"
