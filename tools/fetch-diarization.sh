#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
temporary=$(mktemp -d)
trap 'rm -rf "$temporary"' EXIT
upstream=https://github.com/k2-fsa/sherpa-onnx/releases/download
assets=app/src/main/assets
fetch() {
  curl --fail --location --retry 2 "$upstream/$1" -o "$temporary/$2"
  printf '%s  %s\n' "$3" "$temporary/$2" | sha256sum --check --status
}
fetch v1.13.2/sherpa-onnx-1.13.2.aar sherpa.aar aa5505c0ec4f8bdaee5f214a64ba3012be64f2aecc022e82a64f33392b8dd245
fetch speaker-segmentation-models/sherpa-onnx-pyannote-segmentation-3-0.tar.bz2 segmentation.tar.bz2 24615ee884c897d9d2ba09bb4d30da6bb1b15e685065962db5b02e76e4996488
fetch speaker-recongition-models/3dspeaker_speech_eres2net_base_sv_zh-cn_3dspeaker_16k.onnx embedding.onnx f1ee61be04000b50392a63442e5dd9feaea7e81dddd494d3647cf1c3d88a1498
mkdir -p app/libs
tar -xjf "$temporary/segmentation.tar.bz2" -C "$temporary" \
  sherpa-onnx-pyannote-segmentation-3-0/model.int8.onnx sherpa-onnx-pyannote-segmentation-3-0/LICENSE
mv "$temporary/sherpa.aar" app/libs/sherpa-onnx-1.13.2.aar
mv "$temporary/embedding.onnx" "$assets/speaker-embedding.onnx"
mv "$temporary/sherpa-onnx-pyannote-segmentation-3-0/model.int8.onnx" "$assets/speaker-segmentation.onnx"
mv "$temporary/sherpa-onnx-pyannote-segmentation-3-0/LICENSE" "$assets/Pyannote-LICENSE.txt"
# The upstream attribution files for sherpa-onnx, 3D-Speaker, and ONNX Runtime
# are already included in the source archive.
