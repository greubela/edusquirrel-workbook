#!/bin/sh
# Checks out the worksheets of other repositories (Git submodules under resources/programs/) at the newest revision
# of their default branch: the site publishes their current state, so the revisions recorded here do not matter
# (`ignore = all` in .gitmodules). Their own submodules (e.g. Bootstrap in the PRIMM repository) stay at the
# revisions those repositories record.
set -eu
cd "$(dirname "$0")/../.."
git submodule update --init --remote
git submodule foreach --quiet 'git submodule update --init --recursive'
