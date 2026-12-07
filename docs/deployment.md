# Deployment

[deploy.sh](../deployment/deploy.sh) first fetches and fast-forwards the current branch (`--no-pull` skips
this; a failed pull stops the run), then builds what the selected steps need and runs the three
deployment scripts in order: database check, backend, website. The pull runs from a temporary copy
of the script, because Git for Windows cannot replace a script a running shell holds open. Each
script also runs on its own. The backend needs `buildServerDeploy`, the website `buildClientDeploy buildWorkerDeploy`. MathWorld
is not built for the deployment; its `dist/` is uploaded with `resources/` only if it was built separately.

```sh
deployment/deploy.sh                       # pull + build + database check + server + client
deployment/deploy.sh --skip-build          # deploy already built artifacts
deployment/deploy.sh --only=client -- --dry-run
deployment/deploy.sh --database=setup      # create the schema (asks before re-creating tables)
```

Every run is also logged to ignored `tmp/work/deployment/logs/`. On Windows, run it in Git Bash,
or from PowerShell through Git's bash (a plain `.\deployment\deploy.sh` opens a separate window, so `>`
captures nothing); a window opened just for the script stays open until Enter is pressed:

```powershell
& "$env:ProgramFiles\Git\bin\bash.exe" deployment/deploy.sh
```

Requirements on the deploying machine: Bash, OpenSSH 8.4+ (`ssh`, `ssh-agent`), curl (server
health check), Node.js with npm (website upload; `npm ci` installs the locked FTP client), and sbt
for the build. MySQL clients run in Docker on the backend server,
so no local MySQL or Docker is needed (`DATABASE_TOOLS_HOST=local` uses local Docker instead).

## Secrets

`deployment/secrets/` holds three files that Git ignores; copy each `*.example` template
and fill it in. Values are read literally; single-quote values containing `$`, quotes or spaces.
The files are authoritative: exported shell variables (such as development `SQL_*`) are ignored.
`EDUSQUIRREL_SECRETS_DIR` selects another directory, for example for a staging target.

| File | Content |
| --- | --- |
| `local.env` | SSH host/user/key/passphrase and remote directory, FTP login and webspace root, database tool host and reference MySQL image |
| `server.env` | The backend's Compose `.env` (`SERVER_SECRET`, `SQL_*`, `OPENAI_*`, …); the single source of the database connection, also used by `deploy-database.sh` |
| `client.env` | Client runtime configuration, published as `deployment/client/.env`; **public**, so credential-like keys are refused |

An encrypted SSH key is unlocked once through a private `ssh-agent` that is stopped on exit.

## Database

[deploy-database.sh](../deployment/database/deploy-database.sh) `check | setup`
targets only `SQL_DATABASE` from `server.env`; [setup.sql](../deployment/database/setup.sql) remains the
single schema source (see the [database guide](database/README.md)).

- `check` (default) creates the tables of `setup.sql` in an empty database. It then builds a
  reference schema from `setup.sql` in a throwaway MySQL container and diffs tables, columns,
  indexes, foreign keys, routines and the seed row with the live database. If they differ, it asks
  at the terminal `[y/N]` whether to run `setup` now (`--yes` never answers this question).
- `setup` runs `setup.sql`, then `check`. If tables of `setup.sql` already exist, it lists them and
  asks `[y/N]` (`--yes` answers yes); on yes it dumps them to ignored
  `tmp/work/deployment/database-backups/` (unless `--no-backup`), drops them and creates them again.
  Tables that `setup.sql` does not create are never dropped: they stop the setup before any change,
  because `setup.sql` itself refuses a non-empty database.

## Backend server

[deploy-server.sh](../deployment/server/deploy-server.sh) uploads `artifacts/newest/server.jar`,
[docker-compose.yml](../deployment/server/docker-compose.yml), `server.env` (plus
`SERVER_VERSION` from `git describe`) and [update-docker.sh](../deployment/server/update-docker.sh)
as `*.upload` files. `SERVER_REMOTE_DIR` mirrors the repository root: the jar goes to
`artifacts/newest/`, the other files to `deployment/server/`, where Compose runs. `update-docker.sh` keeps the active files as
`*.previous`, activates the uploads, runs `docker compose down` / `up -d` and waits for the
container health check. If the backend stays unhealthy, it keeps the new files as `*.failed`
and restores the previous version; `sh update-docker.sh --rollback` does this manually.
Finally `SERVER_HEALTH_URL` must report the deployed version.

Compose names the project after its directory (`server`), so a backend previously started from
`deployment/server/` is replaced in place; one started elsewhere must be stopped first
(`docker compose down` there), or ports 80/443 stay taken.

## Local backend

For development, [dev.sh](../deployment/dev.sh) builds the server, client and worker and runs
them without secrets: the backend on port 9000 against a disposable MySQL 8.4 in Docker (from
`setup.sql`, on `127.0.0.1:3307`), the pages at `http://localhost:8000/homepage/`. Mail and LLM
settings stay unset, so those commands fail. It needs sbt, Node.js, Java and a running Docker.

```sh
deployment/dev.sh                    # build + run; Ctrl-C stops and removes everything
deployment/dev.sh --skip-build       # run the artifacts that are already built
deployment/dev.sh --keep-database    # keep data in the Docker volume edusquirrel-dev-mysql-data
```

A kept database whose schema no longer matches `setup.sql` stops the server; remove it with
`docker volume rm edusquirrel-dev-mysql-data`.

[locally-test-server.sh](../deployment/client/locally-test-server.sh) serves the pages at
`http://localhost:8000` (127.0.0.1 only) and generates `deployment/client/.env` from
`client.env`; `--with-backend` also runs the local `server.jar` on port 9000 with the settings
of `server.env` (its database, real mail) and points the pages at it; `--with-dev-backend` uses
the disposable Docker database instead, which `dev.sh` passes after building.

To try client and server changes together by hand (for example workbook submissions), run the
server directly and point the local page at it:

```sh
sbt buildServerDev
SERVER_ALLOWED_ORIGINS=http://localhost:8000 SERVER_SECRET=local-dev SQL_HOST=... \
  java -jar artifacts/newest/server.jar
```

Put `EDUSQUIRREL_BACKEND_URL=http://localhost:9000` into the served (git-ignored)
`deployment/client/.env`. Keep the server's default port 9000: the pages' CSP `connect-src`
allows `http://localhost:9000` and `http://127.0.0.1:9000`. Serve the pages from a local HTTP
server, as browsers block public pages from reaching loopback addresses.
`SERVER_ALLOWED_ORIGINS` lists exact page origins (comma-separated) that receive CORS
headers; leave it unset behind Caddy, which sets them. Mail commands also need
`MAIL_EMAIL` and `MAIL_PW` and send real mail; command logging needs the `SQL_*` database.

## Website

The webspace (`CLIENT_FTP_ROOT`, served as `https://evadid.it/edusquirrel/`) mirrors the repository
layout; it is independent of the GitHub Pages build. [deploy-client.sh](../deployment/client/deploy-client.sh)
stages the published part in ignored `tmp/work/deployment/webspace/`: `homepage/`, `resources/`,
`favicon.ico`, the client and worker of `artifacts/newest/` and `artifacts/stable/`,
[artifacts.htaccess](../deployment/client/artifacts.htaccess) as `artifacts/.htaccess`, and
`client.env` as `deployment/client/.env`. The bundles keep fixed URLs, so that `.htaccess` makes
browsers revalidate them on every load: a cached client never runs with an outdated worker. Hidden
files, `node_modules` and `artifacts/history/` are never uploaded; the server receives only
`artifacts/newest/server.jar`.

Worksheets kept in other repositories are Git submodules under `resources/programs/` (for example
`20260223MaxDrostePrimm`), linked relatively like any resource. The script and the Pages build first check them out
at the newest revision of their default branch with [update-submodules.sh](../tools/dev/update-submodules.sh) (a
deployment without them would delete them from the webspace), so the site publishes their current state at every
build; the revisions recorded here do not matter and Git ignores them (`ignore = all`). The PRIMM repository's own
`index.htm` loads only its Python course; both then build its example worksheets (Caesar, grades) as `examples.htm`
beside it with [primm-examples.mjs](../tools/dev/primm-examples.mjs), an untracked output. A new revision there
goes online with the next build (a push to `main` or a manual run of the workflow).

[webspace-sync.mjs](../deployment/client/webspace-sync.mjs) uploads over FTPS with the
[basic-ftp](https://www.npmjs.com/package/basic-ftp) dev dependency, using Node's own TLS:
curl for Windows (Schannel only) made Lima-City's server abort transfers with `451`, and it
opened non-ASCII paths in the ANSI code page. The connection comes from the environment
(`CLIENT_FTP_*` from `local.env`), never from command-line arguments.

It compares SHA-256 hashes with `.deploy-manifest.sha256`, the manifest of the last deployment
stored on the webspace: only changed files are uploaded, in batches of 500 whose progress is
recorded so a rerun resumes. Every upload is checked by remote file size, because FTP servers
can confirm transfers they stored incompletely. Transient failures (`4xx` replies, lost
connections) are retried with reconnects and growing pauses; permanent ones (`5xx`) stop the
step. Only files that earlier deployments uploaded are deleted. Other webspace content is untouched.

The first deployment has no manifest and uploads everything (about 300 MB). If large parts are
already current on the webspace, mark them with `--trust resources/workbookpdfs` (repeatable);
the next change to such a file is uploaded normally. Use `--dry-run` to list the planned changes.
