#!/usr/bin/env bash
# PreToolUse hook (Bash): blocks a git push to main on the author's repository unless the
# command carries ZENITH_PUBLIER=oui. A push to main publishes a release (AGENTS.md, rule 2).
# Exit 2 blocks the command and shows the message to the agent; anything else lets it through.

cmd=$(jq -r '.tool_input.command // empty' 2>/dev/null) || exit 0
[ -n "$cmd" ] || exit 0
[[ $cmd == *push* ]] || exit 0
[[ $cmd == *ZENITH_PUBLIER=oui* ]] && exit 0

origin=$(git remote get-url origin 2>/dev/null | tr '[:upper:]' '[:lower:]')
[[ $origin == *lightzirconite/zenith* ]] || exit 0
branch=$(git rev-parse --abbrev-ref HEAD 2>/dev/null)

push='^([A-Za-z_][A-Za-z0-9_]*=[^ ]* +)*git( +-[cC] +[^ ]+| +--?[A-Za-z-]+(=[^ ]+)?)* +push( |$)'
main='(^|[ :/+])main( |$)'
all=' --(all|mirror)( |$)'
refspec=' [^ -][^ ]* +[^ -]'   # a remote followed by an explicit branch

blocked=0
while IFS= read -r part; do
  part="${part#"${part%%[![:space:]]*}"}"
  [[ $part =~ $push ]] || continue
  if [[ $part =~ $main || $part =~ $all ]]; then blocked=1; fi
  if [[ $branch == main && ! ${part#*push} =~ $refspec ]]; then blocked=1; fi
done < <(printf '%s\n' "$cmd" | sed -E 's/(&&|\|\||;|\|)/\n/g')

[ "$blocked" = 1 ] || exit 0
cat >&2 <<'MSG'
Push vers main bloqué (AGENTS.md, règle 2) : un push sur main publie une version que les téléphones installent seuls.
Ne le fais que si l'auteur a écrit dans cette conversation qu'il veut publier (« publie », « envoie la release »).
Si c'est le cas, relance la même commande précédée de ZENITH_PUBLIER=oui. Sinon, pousse seulement la branche de travail et dis-lui ce qui est prêt.
MSG
exit 2
