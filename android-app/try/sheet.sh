#!/bin/bash
# Puts the pictures of a walk together and prints them into the log, for places that can only read text. sheet.sh DIR
cd "${1:?}" 2>/dev/null || exit 0
ls *.jpg >/dev/null 2>&1 || exit 0
N=0; set -- *.jpg
while [ $# -gt 0 ]; do
  N=$((N + 1)); montage "${@:1:6}" -tile 6x -geometry +6+6 -background '#777' -quality 78 "sheet-$N.jpeg"
  echo "[sheet $N begin]"; base64 -w 900 "sheet-$N.jpeg"; echo "[sheet $N end]"
  shift $(( $# > 6 ? 6 : $# ))
done
