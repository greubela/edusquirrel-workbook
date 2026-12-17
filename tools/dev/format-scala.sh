#!/bin/sh
# Formats Scala and sbt files exactly like IntelliJ IDEA's Reformat Code with the repository's .editorconfig, using a
# headless IntelliJ IDEA with the Scala plugin, downloaded once into ignored tmp/work/tooling/intellij (about 1.6 GB).
# Usage: tools/dev/format-scala.sh [file...]
# Without files it formats the Scala/sbt files changed against origin/dev (or origin/main where there is no dev),
# committed or not.
set -eu
root=$(git rev-parse --show-toplevel)
cd "$root"
build=253.28294.334
tools=$root/tmp/work/tooling/intellij
idea=$tools/idea-IU-$build/bin/idea
if [ ! -x "$idea" ]; then
  mkdir -p "$tools/plugins"
  curl -sSL https://download.jetbrains.com/idea/idea-2025.3.tar.gz | tar xz -C "$tools"
  curl -sSL -o "$tools/scala.zip" "https://plugins.jetbrains.com/pluginManager?action=download&id=org.intellij.scala&build=IU-$build"
  (cd "$tools/plugins" && unzip -q ../scala.zip) && rm "$tools/scala.zip"
  printf 'idea.config.path=%s/config\nidea.system.path=%s/system\nidea.plugins.path=%s/plugins\nidea.log.path=%s/log\n' \
    "$tools" "$tools" "$tools" "$tools" > "$tools/idea.properties"
fi
list=$(mktemp)
if [ $# -gt 0 ]; then
  printf '%s\n' "$@" > "$list"
else
  base=$(git merge-base HEAD origin/dev 2>/dev/null || git merge-base HEAD origin/main)
  { git diff --name-only --diff-filter=d "$base" -- '*.scala' '*.sbt'; git ls-files -o --exclude-standard -- '*.scala' '*.sbt'; } |
    sort -u > "$list"
fi
[ -s "$list" ] || { echo "No Scala files to format."; exit 0; }
# The command-line formatter opens no project, so IntelliJ would read the files as Scala 2 and break Scala 3 syntax
# (given clauses, for example). It reads files inside a Scala 3 library's sources jar as Scala 3, so the files are
# formatted in a directory named like one and copied back.
work="$(mktemp -d)/scala-library-3.10.1-sources.jar!/repo"
mkdir -p "$work"
cp .editorconfig "$work/"
tar cf - -T "$list" | (cd "$work" && tar xf -)
(cd "$work" && IDEA_PROPERTIES="$tools/idea.properties" "$idea" format -allowDefaults -r -m '*.scala,*.sbt' . 2>&1 |
  grep -E 'file\(s\) (scanned|formatted)')
(cd "$work" && tar cf - -T "$list") | tar xf -
