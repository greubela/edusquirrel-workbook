#!/bin/sh
# Runs the given sbt compile (and Scala.js link) tasks on top of an incremental build CI restored from another commit's
# cache. Classes of sources deleted since can outlive Zinc's invalidation and break the compile, and after large changes
# the restored build can compile but lack classes the Scala.js linker then misses; either way every project
# (dependencies such as core included) is cleaned once and the tasks run from scratch, so only a real error fails.
# A stale build definition (project/*.scala) can fail sbt before any task runs (NoClassDefFoundError: Settings$), so
# the retry also removes the compiled build definition, which sbt then compiles again.
# Usage: tools/dev/compile-restored-build.sh coreJVM/Test/compile server/Test/compile
set -u
sbt="sbt --server -batch -J-Xmx4G -Dsbt.supershell=false"
# --server runs sbt in this process instead of through a background server: that server would keep the environment
# of the step that started it (SQL_PORT) and give up after 300 s on a cold dependency cache. Tasks are joined with ';',
# which both modes read as one command line.
tasks=$(printf ' ; %s' "$@")
tasks=${tasks# ; }
$sbt "$tasks" && exit 0
echo "::warning::Compiling on the restored build failed; cleaning and compiling again."
rm -rf project/target project/project/target
find target/out -mindepth 3 -maxdepth 3 -type d -name '*-build' -exec rm -rf {} +
exec $sbt "coreJVM/clean ; coreJS/clean ; server/clean ; client/clean ; worker/clean ; $tasks"
