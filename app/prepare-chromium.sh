#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p .engine
file=.engine/aloha-157.aar
digest=456d9aad10cd2e55c38e48df325f2ef120c69722bc7cc0e6b58f2b56dfc544ab
if [[ -f "$file" ]] && echo "$digest  $file" | sha256sum -c -; then exit 0; fi
curl --fail --silent --show-error --location --proto '=https' --retry 3 --max-time 150 \
  'https://github.com/AlohaBrowser/aloha-core/releases/download/abr-157.0.8103.39/aloha-bromium-localbuild.aar' -o "$file.part"
echo "$digest  $file.part" | sha256sum -c -
mv "$file.part" "$file"
