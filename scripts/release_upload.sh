#!/usr/bin/env bash
# Puts files on a GitHub release, and succeeds only once every one of them is really there:
#   release_upload.sh <tag> <file>...
# Needs GH_TOKEN (and GH_REPO outside a checkout).
# GitHub refuses one upload now and then (HTTP 502), after gh has already deleted the old copy: one
# file out of 326 stopped the whole week's publication, half done. Here the release is listed again
# after each round, and what is missing or not identical (SHA-256, computed by GitHub) is sent again,
# and nothing else: a file already there, byte for byte, costs nothing.
set -euo pipefail

tag=$1
shift
here=$(dirname "$0")
ROUNDS=6

# Each file's fingerprint, taken once.
declare -A sums
for file in "$@"; do
  sums[$file]="$(basename "$file") sha256:$(sha256sum "$file" | cut -d' ' -f1)"
done

# Files not on the release as they are here, one per line. A listing that fails is fatal
# (release_assets.sh retries it first): nothing is taken for sent, nor for missing.
remaining() {
  local online file
  online=$("$here/release_assets.sh" "$tag" --digests)
  for file in "$@"; do
    # A copy whose fingerprint GitHub does not give (old assets) counts as different.
    grep -qxF -- "${sums[$file]}" <<< "$online" || printf '%s\n' "$file"
  done
}

for ((round = 1; ; round++)); do
  left=$(remaining "$@")
  if [ -z "$left" ]; then
    echo "$# fichier(s) en ligne sur la release $tag, vérifié(s) un par un."
    exit 0
  fi
  count=$(wc -l <<< "$left")
  if [ "$round" -gt "$ROUNDS" ]; then
    echo "::error::$count fichier(s) pas en ligne après $ROUNDS essais : $(tr '\n' ' ' <<< "$left")"
    exit 1
  fi
  if [ "$round" -gt 1 ]; then
    echo "::warning::$count fichier(s) pas arrivé(s) : essai $round."
    sleep $((10 * (round - 1)))
  fi
  # A refused file stops its whole batch, never the next one: big batches first (GitHub counts the
  # requests), then smaller ones, then one by one, so that it ends up alone.
  case $round in 1) batch=50 ;; 2) batch=10 ;; *) batch=1 ;; esac
  xargs -d '\n' -n "$batch" gh release upload "$tag" --clobber -- <<< "$left" || true
done
