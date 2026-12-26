#!/usr/bin/env bash
# Makes the test key that signs tntron for Android until there is a permanent one (make-key.sh). One that is
# there already stays, so that the next build can be installed over the last one.
set -euo pipefail
KEY=${1:-$HOME/.android/tntron-test.p12}
[ ! -s "$KEY" ] || exit 0
mkdir -p "$(dirname "$KEY")"
keytool -genkeypair -keystore "$KEY" -storetype PKCS12 -storepass android -alias tntron \
  -dname "CN=tntron test key" -keyalg RSA -keysize 4096 -validity 36500 2>/dev/null
echo "made a new test key: $KEY"
