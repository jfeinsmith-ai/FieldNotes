#!/usr/bin/env bash
# Fetches the pinned Mermaid bundle that draws diagrams in the summary viewer (offline, inside the APK).
set -euo pipefail
cd "$(dirname "$0")/.."
version=12.4.1
bundle_sha256=9b5293fd4b93ee841010d1089147c585d2a29a7f9605070d2a0d8d3c32f90820
temporary=$(mktemp -d)
trap 'rm -rf "$temporary"' EXIT
curl --fail --location --retry 2 "https://registry.npmjs.org/mermaid/-/mermaid-$version.tgz" -o "$temporary/mermaid.tgz"
tar -xzf "$temporary/mermaid.tgz" -C "$temporary" package/dist/mermaid.min.js
printf '%s  %s\n' "$bundle_sha256" "$temporary/package/dist/mermaid.min.js" | sha256sum --check --status
mkdir -p app/src/main/assets/viewer
mv "$temporary/package/dist/mermaid.min.js" app/src/main/assets/viewer/mermaid.min.js
# Mermaid's LICENSE and THIRD_PARTY_NOTICES for this version are committed next to the other license texts.
