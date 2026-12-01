#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
destination=app/src/main/assets/speech-model.zip
temporary=$(mktemp)
trap 'rm -f "$temporary"' EXIT
curl --fail --location --retry 2 \
  https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip -o "$temporary"
printf "%s  %s\n" 30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498 "$temporary" | sha256sum --check --status
unzip -tq "$temporary"
mv "$temporary" "$destination"
