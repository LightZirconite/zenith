#!/usr/bin/env bash
# Our Lufop base lives on the public "data" release, encrypted (AES-256, key in secret LUFOP_DB_KEY),
# in two copies: lufop.json.enc.bak is uploaded first, then lufop.json.enc. An upload that fails half
# way (gh --clobber deletes the old asset before sending the new one) always leaves a copy at least
# as new as the other: fetch takes the backup when the main asset is missing or unreadable.
#   lufop_db.sh fetch   <lufop.json>   download + decrypt; nothing if the release has no base yet. A copy
#                                      is kept beside it (<lufop.json>.fetched, never uploaded) for publish.
#   lufop_db.sh publish <lufop.json>   encrypt + upload both copies, then drop any old plaintext copy.
#                                      A base under 90 % of the published radars (Lufop answering empty
#                                      lists?) is not published: the published one is kept, in <lufop.json>
#                                      too, with the new call log (those calls were spent all the same).
#                                      When the published base cannot be read back, the copy fetched at
#                                      the start of the job stands for it: it is the one online (only
#                                      radars.yml publishes the base, one run at a time), and stopping
#                                      would lose this run's call log (next runs would overspend the quota).
# Needs GH_TOKEN and LUFOP_DB_KEY. A base that exists must be read: any failure stops the job,
# otherwise the harvest would restart from zero (its call log lost: quota overspent) and overwrite
# the accumulated base.
set -euo pipefail

mode=$1 path=$2
enc=lufop.json.enc
bak=$enc.bak
crypt() { openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -md sha256 -salt -pass env:LUFOP_DB_KEY "$@"; }
need_key() { [ -n "${LUFOP_DB_KEY:-}" ] || { echo "::error::secret LUFOP_DB_KEY manquant"; exit 1; }; }
radars() { python3 -c 'import json, sys; print(len(json.load(open(sys.argv[1]))["radars"]))' "$1"; }

# Fatal when the release cannot be listed: an empty answer is never taken for "no base yet".
assets=$("$(dirname "$0")/../scripts/release_assets.sh" data)
has() { grep -qx "$1" <<< "$assets"; }
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# Downloads and decrypts one copy into $2, written only once it reads whole.
read_copy() {
  local name=$1 out=$2 attempt
  for attempt in 1 2 3; do
    rm -f "$tmp/$name"
    if gh release download data -p "$name" -D "$tmp" && crypt -d -in "$tmp/$name" -out "$out.part" \
        && radars "$out.part" >/dev/null; then
      mv "$out.part" "$out"
      return 0
    fi
    [ "$attempt" = 3 ] || sleep $((20 * attempt))
  done
  rm -f "$out.part"
  return 1
}

# The published base into $1 (the main copy, else the backup); returns 1 when the release has none,
# 2 when one is listed but none can be read.
published() {
  local out=$1 name
  for name in "$enc" "$bak"; do
    has "$name" || continue
    need_key
    if read_copy "$name" "$out"; then
      [ "$name" = "$enc" ] || echo "::warning::$enc absent ou illisible : copie de secours $bak reprise"
      return 0
    fi
    echo "::warning::$name illisible"
  done
  if has "$enc" || has "$bak"; then return 2; fi
  return 1
}
unreadable() { echo "::error::base Lufop présente sur la release mais illisible : rien n'est touché"; exit 1; }

upload() {
  local attempt
  for attempt in 1 2 3; do
    gh release upload data "$1" --clobber && return 0
    [ "$attempt" = 3 ] || sleep $((20 * attempt))
  done
  echo "::error::envoi de $(basename "$1") impossible"
  exit 1
}

case $mode in
  fetch)
    status=0
    published "$path" || status=$?
    if [ "$status" = 2 ]; then unreadable; fi
    if [ "$status" = 0 ]; then
      cp "$path" "$path.fetched"
      echo "base Lufop : $(radars "$path") radars"
    elif has lufop.json; then
      # Migration from the former plaintext base.
      gh release download data -p lufop.json -D "$tmp"
      mv "$tmp/lufop.json" "$path"
    else
      echo "pas encore de base Lufop"
    fi
    ;;
  publish)
    need_key
    [ -f "$path" ] || { echo "pas de base Lufop à publier"; exit 0; }
    count=$(radars "$path")
    status=0
    published "$tmp/published.json" || status=$?
    if [ "$status" = 2 ]; then
      [ -f "$path.fetched" ] || unreadable
      echo "::warning::base publiée illisible : comparée à celle lue au début du job"
      cp "$path.fetched" "$tmp/published.json"
      status=0
    fi
    if [ "$status" = 0 ]; then
      before=$(radars "$tmp/published.json")
      if [ $((count * 10)) -lt $((before * 9)) ]; then
        echo "::warning::la base Lufop passerait de $before à $count radars (moins de 90 %) : radars publiés gardés"
        python3 - "$tmp/published.json" "$path" <<'PY'
import json, sys
kept, new = (json.load(open(p)) for p in sys.argv[1:3])
kept["calls"] = new.get("calls", [])
with open(sys.argv[2], "w", encoding="utf-8") as f:
    json.dump(kept, f, separators=(",", ":"), ensure_ascii=False)
PY
        count=$before
      fi
    fi
    mkdir "$tmp/up"
    crypt -in "$path" -out "$tmp/up/$enc"
    cp "$tmp/up/$enc" "$tmp/up/$bak"
    upload "$tmp/up/$bak"
    upload "$tmp/up/$enc"
    if has lufop.json; then gh release delete-asset data lufop.json -y; fi
    echo "base Lufop publiée : $count radars"
    ;;
  *)
    echo "usage: $0 fetch|publish <lufop.json>" >&2; exit 2 ;;
esac
