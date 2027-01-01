#!/bin/bash
# Stalni potpis za APK iz ovog fork-a. Tajna POTPIS_W204 je jedan red: <lozinka>.<PKCS12 u base64>.
# Upisuje ključ u $RUNNER_TEMP i javlja build.gradle-u gde je (STRADAOS_KEYSTORE…). Bez tajne ne radi ništa, a sa pogrešno
# nalepljenom staje, da se ne objavi APK koji ne može da se instalira preko prethodnog. $1 = očekivani SHA-256 sertifikata.
set -euo pipefail
S=$(printf '%s' "${POTPIS_W204:-}" | tr -d '[:space:]')
if [ -z "$S" ]; then
  echo "::notice::Tajna POTPIS_W204 nije uneta: APK se pravi, ali se ne objavljuje."
  echo "ima=ne" >> "$GITHUB_OUTPUT"
  exit 0
fi
greska() { echo "::error::Tajna POTPIS_W204 nije ispravna ($1). Obriši je i nalepi ponovo ceo sadržaj fajla, jedan red."; exit 1; }
PW=${S%%.*}; echo "::add-mask::$PW"
[ "$PW" != "$S" ] && [ -n "$PW" ] || greska "nedostaje deo"
K="$RUNNER_TEMP/potpis.p12"
printf '%s' "${S#*.}" | base64 -d > "$K" 2>/dev/null || greska "nije cela"
OTISAK=$(PW="$PW" keytool -exportcert -keystore "$K" -storetype PKCS12 -storepass:env PW -alias w204 2>/dev/null | sha256sum | cut -d' ' -f1)
[ "$OTISAK" = "$1" ] || greska "drugi ključ ili nije cela"
{ echo "STRADAOS_KEYSTORE=$K"; echo "STRADAOS_KEYSTORE_PASSWORD=$PW"; echo "STRADAOS_KEY_ALIAS=w204"; } >> "$GITHUB_ENV"
echo "ima=da" >> "$GITHUB_OUTPUT"
echo "Potpis je ispravan."
