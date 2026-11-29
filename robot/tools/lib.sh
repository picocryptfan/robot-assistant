# Shared by the build and fetch scripts, which source it from their own folder (the source bundle ships it with them).
# Not run on its own.

# A copy goes to a new file renamed into place, never written into the old one: a hard link to the old file elsewhere
# (a worktree made by wt-local.sh) keeps its bytes, and a failed copy leaves the old file. cp_new SRC... DEST (a file, or
# a folder that exists).
cp_new() {
  local d="${!#}" s t tmp
  for s in "${@:1:$#-1}"; do
    t=$d; [ -d "$d" ] && t="$d/${s##*/}"
    # A hidden name (.NAME.new.PID): one left by a run cut short is never packaged (AGP skips dotfiles).
    [[ $t == */* ]] && tmp="${t%/*}/.${t##*/}.new.$$" || tmp=".$t.new.$$"
    cp -- "$s" "$tmp" || { rm -f -- "$tmp"; return 1; }
    mv -f -- "$tmp" "$t" || return 1
  done
}

# sha FILE: its SHA-256 in hex. check FILE SHA256: stop unless they match.
sha() { sha256sum "$1" | cut -d' ' -f1; }
check() { # file sha256
  local got; got=$(sha "$1")
  [ "$got" = "$2" ] || { echo "SHA-256 MISMATCH $1: $got != $2" >&2; exit 1; }
  echo "ok  $(basename "$1")"
}
