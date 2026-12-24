#!/usr/bin/env bash
# Wraps gomobile: drops the NaiveProxy and Tailscale build tags and adds gVisor.
REAL="$(dirname "$0")/gomobile.real"
fixtags() {
  echo "$1" | tr ',' '\n' | grep -v -E '^(with_tailscale|with_naive_outbound|)$' | { cat; echo with_gvisor; } | sort -u | paste -sd, -
}
out=()
while [ $# -gt 0 ]; do
  a="$1"; shift
  if [ "$a" = "-tags" ] && [ $# -gt 0 ]; then
    out+=("-tags" "$(fixtags "$1")"); shift
  elif [[ "$a" == -tags=* ]]; then
    out+=("-tags=$(fixtags "${a#-tags=}")")
  else
    out+=("$a")
  fi
done
echo "gomobile ${out[*]}" >&2
exec "$REAL" "${out[@]}"
