#!/usr/bin/env bash
# Local development: build everything, then run the backend on port 9000 against a disposable
# MySQL 8.4 in Docker and serve the pages at http://localhost:8000/homepage/. Needs sbt, Node,
# Java and a running Docker; reads no secrets and sends no mail (mail commands fail, as in any
# backend without mail settings). Ctrl-C stops the server, the page server and the database.
#
#   deployment/dev.sh                  Build (sbt dev builds and the CodeMirror bundle), then run
#   deployment/dev.sh --skip-build     Run the artifacts that are already built
#   deployment/dev.sh --keep-database  Keep the database between runs (Docker volume edusquirrel-dev-mysql-data)
#
# Further options (--port N, --database-port N) go to client/locally-test-server.sh.
# shellcheck source=SCRIPTDIR/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"
LOG_PREFIX=dev

build=true server_args=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-build) build=false ;;
    -h|--help) sed -n '2,11p' "$0"; exit 0 ;;
    *) server_args+=("$1") ;;
  esac
  shift
done

if [[ "$build" == true ]]; then
  require_cmd sbt node
  log "building: sbt buildServerDev buildClientDev buildWorkerDev"
  (cd "$REPO_ROOT" && sbt -batch buildServerDev buildClientDev buildWorkerDev) || die "sbt build failed"
  log "building the CodeMirror bundle"
  (cd "$REPO_ROOT" && npm run --silent build:codemirror) || die "CodeMirror bundle failed (run 'npm install' first?)"
fi
bash "$DEPLOY_DIR/client/locally-test-server.sh" --with-dev-backend ${server_args[@]+"${server_args[@]}"}
