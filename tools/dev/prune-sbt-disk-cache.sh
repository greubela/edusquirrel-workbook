#!/bin/sh
# Shrinks sbt 2's disk cache before CI saves it with the incremental build. sbt keeps compiled classes, jars and Zinc's
# analyses in that cache (~/.cache/sbt/v2: action entries in ac/, contents in cas/) and links them from target/out and
# project/target, so the build cache saves the disk cache with them; without it the links dangle and Zinc compiles
# everything again. Each run adds its outputs to the restored cache, so this removes what the run neither wrote nor
# links: action entries older than the marker file, and contents that no link and no kept action entry names. A task
# whose entry is removed runs again next time, on its restored incremental state.
# Usage: tools/dev/prune-sbt-disk-cache.sh <file touched before the build started>
set -eu
marker=$1
cache="$HOME/.cache/sbt/v2"
[ -d "$cache/cas" ] || exit 0
before=$(du -sm "$cache" | cut -f1)
find "$cache/ac" -type f ! -newer "$marker" -delete
keep=$(mktemp)
# Linked contents, then those the kept action entries name (as sha256-<hex>/<size>; the file is sha256-<hex>-<size>).
find target project -type l -exec readlink {} + | grep "^$cache/cas/" | sed 's|.*/||' > "$keep" || true
find "$cache/ac" -type f -exec grep -ohE 'sha256-[0-9a-f]{64}/[0-9]+' {} + | tr / - >> "$keep" || true
find "$cache/cas" -type f ! -newer "$marker" | while read -r file; do
  grep -qxF "${file##*/}" "$keep" || rm -f "$file"
done
rm -f "$keep"
echo "sbt disk cache: ${before} MB before pruning, $(du -sm "$cache" | cut -f1) MB after"
