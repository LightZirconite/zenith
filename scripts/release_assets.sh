#!/usr/bin/env bash
# Names of the assets of a GitHub release, one per line, each followed by its SHA-256
# ("sha256:...", computed by GitHub) with --digests:
#   release_assets.sh <tag> [--digests]
# Needs GH_TOKEN (and GH_REPO outside a checkout). Prints nothing when the release does not exist.
# Any other failure (API hiccup) is retried, then fatal: an empty listing must never be taken for
# "no asset yet" (a fresh Lufop base would replace the accumulated one).
set -euo pipefail

tag=$1
fields='.[].name'
if [ "${2:-}" = --digests ]; then fields='.[] | select(.state == "uploaded") | "\(.name) \(.digest // "")"'; fi
err=$(mktemp)
trap 'rm -f "$err"' EXIT

# gh api with retries; returns 4 when the resource does not exist.
api() {
  local attempt out
  for attempt in 1 2 3 4 5; do
    if out=$(gh api "$@" 2>"$err"); then
      printf '%s\n' "$out"
      return 0
    fi
    if grep -q "HTTP 404" "$err"; then return 4; fi
    cat "$err" >&2
    [ "$attempt" = 5 ] || sleep $((15 * attempt))
  done
  echo "::error::API GitHub injoignable : liste des fichiers de la release $tag inconnue" >&2
  return 1
}

status=0
id=$(api "repos/{owner}/{repo}/releases/tags/$tag" --jq .id) || status=$?
case $status in
  0) ;;
  4) exit 0 ;;
  *) exit 1 ;;
esac
# Paged: the data release holds hundreds of road tiles.
api --paginate "repos/{owner}/{repo}/releases/$id/assets?per_page=100" --jq "$fields"
