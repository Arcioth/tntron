#!/usr/bin/env bash
# Makes the key that signs tntron for Android. This is needed once, ever.
#
#   bash android-app/make-key.sh [FILE]      (tntron-android-key.p12 in your home folder if you name none)
#
# A phone only installs an update that is signed with the same key as the app it has. So keep a copy of the
# file and its password in a safe place: nobody can make the same key again, and nobody needs to see it.
set -euo pipefail
REPO=${TNTRON_REPO:-Arcioth/tntron}
KEY=${1:-$HOME/tntron-android-key.p12}

say() { printf '%s\n' "$@"; }
stop() { say "$*" >&2; exit 1; }

command -v openssl >/dev/null || stop "This needs openssl. With Nix: nix-shell -p openssl gh --run 'bash android-app/make-key.sh'"
[ ! -e "$KEY" ] || stop "$KEY exists already. If that is your key, keep it: with another one, nobody could update tntron."
case "$(cd "$(dirname "$KEY")" && pwd)/" in "$(cd "$(dirname "$0")/.." && pwd)/"*) stop "Please choose a place outside of the repository, so the key can't be committed by accident." ;; esac

say "Choose a password for the key, at least 8 characters. You won't see it while you type."
read -rsp "Password: " PASS; echo
read -rsp "Once more: " AGAIN; echo
[ "$PASS" = "$AGAIN" ] || stop "These two are not the same. Nothing was made; just start again."
[ ${#PASS} -ge 8 ] || stop "That is shorter than 8 characters. Nothing was made; just start again."

umask 077
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
openssl req -x509 -newkey rsa:4096 -sha256 -days 36500 -nodes -subj "/CN=tntron" -keyout "$TMP/key.pem" -out "$TMP/cert.pem" 2>/dev/null
export PASS
openssl pkcs12 -export -name tntron -inkey "$TMP/key.pem" -in "$TMP/cert.pem" -out "$TMP/key.p12" -passout env:PASS
mv "$TMP/key.p12" "$KEY"
say "" "Your key is in $KEY"
say "Its fingerprint: $(openssl x509 -in "$TMP/cert.pem" -noout -fingerprint -sha256 | cut -d= -f2)"

if command -v gh >/dev/null && gh auth status >/dev/null 2>&1; then
  openssl base64 -A -in "$KEY" | gh secret set TNTRON_KEY_FILE -R "$REPO"
  printf %s "$PASS" | gh secret set TNTRON_KEY_PASSWORD -R "$REPO"
  say "" "GitHub has it now, as two secrets that only the builds of $REPO can use. From the next build on, the APKs are signed with it."
else
  openssl base64 -A -in "$KEY" > "$KEY.txt"
  say "" "GitHub still needs it. Open https://github.com/$REPO/settings/secrets/actions and add two secrets with \"New repository secret\":"
  say "  TNTRON_KEY_FILE      everything that is in $KEY.txt"
  say "  TNTRON_KEY_PASSWORD  the password you just chose"
  say "Then delete $KEY.txt."
fi
say "" "Now copy $KEY to a second place, for example a USB stick, and write down the password."
