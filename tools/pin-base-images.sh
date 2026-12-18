#!/usr/bin/env bash
# Pins every FROM image in the Dockerfile to the digest its tag points to now.
# Run it once to pin, and again whenever the base images should move to newer patch releases;
# then rebuild, rerun the tests and commit the Dockerfile.
#   bash tools/pin-base-images.sh
set -euo pipefail
cd "$(dirname "$0")/.."

grep -E '^FROM ' Dockerfile | sed -E 's/^FROM (--platform=[^ ]+ )?//' | awk '{print $1}' |
while read -r ref; do
  tag="${ref%@*}"
  digest="$(docker buildx imagetools inspect "$tag" | awk '/^Digest:/ {print $2; exit}')"
  [ -n "$digest" ] || { echo "no digest for $tag" >&2; exit 1; }
  REF="$ref" NEW="$tag@$digest" perl -pi -e 's/^(FROM (?:--platform=\S+ )?)\Q$ENV{REF}\E(?=\s)/$1$ENV{NEW}/' Dockerfile
  echo "$tag -> $digest"
done
grep -E '^FROM ' Dockerfile
