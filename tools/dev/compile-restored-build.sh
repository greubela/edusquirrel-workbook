#!/bin/sh
# Runs the given sbt compile tasks on top of an incremental build CI restored from another commit's cache. Classes of
# sources deleted since can outlive Zinc's invalidation and break the compile; then every project (dependencies such as
# core included) is cleaned once and the tasks run from scratch, so only a real compile error fails.
# Usage: tools/dev/compile-restored-build.sh coreJVM/Test/compile server/Test/compile
set -u
sbt="sbt -batch -J-Xmx4G -Dsbt.supershell=false"
# sbt 2 runs as a client of its server, which reads all arguments as one command line: separate tasks with ';'.
# The server is shut down afterwards, so the next CI step starts one with that step's environment (SQL_PORT).
tasks=$(printf ' ; %s' "$@")
tasks=${tasks# ; }
$sbt "$tasks ; shutdown" && exit 0
echo "::warning::Compiling on the restored build failed; cleaning and compiling again."
exec $sbt "coreJVM/clean ; coreJS/clean ; server/clean ; client/clean ; worker/clean ; $tasks ; shutdown"
