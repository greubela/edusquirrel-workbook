# Database setup and connections

[setup.sql](../../deployment/database/setup.sql) is the single schema source for
MySQL 8.4: account/login-token tables, command/sync/LLM-feedback/submission logs, relational event tables,
blob histories and the anonymous logging identity. Both history layouts can share
one database. See [history storage](interaction-history.md) for their architecture and
the [timestamp decision](interaction-history.md#timestamp-representation) for exact
ISO 8601 storage and range-query behavior.

## Set up an existing empty database

Select an existing database in your SQL client before executing the script, or use:

```sh
mysql --host=HOST --user=USER --password --database=YOUR_EMPTY_DATABASE < deployment/database/setup.sql
```

The script **does not create or switch databases**. The target must already exist;
it needs table and temporary-table creation privileges, not `CREATE DATABASE`.

| Target state | Setup behavior |
| --- | --- |
| Selected database is empty | Creates all application tables and the seed row in that database |
| Any table or view exists | Fails `setup_requires_empty_database` before application DDL, regardless of names, structure or existing rows |
| No database selected / database missing | Fails; it does not choose or create a target |
| Partial schema from an interrupted run | Refuses to continue; it does not repair or complete existing schemas |

Run as a normal batch **without `--force` or an importer option that continues
after errors**. The guard leaves existing tables and data untouched when execution
stops on its error. The script never alters, drops or migrates existing tables.
MySQL DDL is not transactional across tables: a permissions, connection or disk
failure during initial creation can leave a partial schema.

For disposable development data, remove all tables/views or recreate the dedicated
database separately, then select it and rerun setup. Deleting rows is insufficient.
For example, the following permanently removes and recreates a development database;
these administrative commands are separate from `setup.sql`:

```sql
DROP DATABASE IF EXISTS edusquirrel_dev;
CREATE DATABASE edusquirrel_dev CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
```

Then import with `--database=edusquirrel_dev`. For the deployed database,
[deploy-database.sh](../../deployment/database/deploy-database.sh) checks the live schema
against this script or recreates it; see the [deployment guide](../deployment.md#database). On a live database, keep the guard
and stop-on-error behavior; schema changes require a separately reviewed operation.

## Inspection and initialization

| Class | Responsibility |
| --- | --- |
| [DatabaseSqlScripts](../../modules/server/src/main/scala/it/evadid/server/database/schema/DatabaseSqlScripts.scala) | Parses the packaged schema and exposes application table definitions |
| [DatabaseSchemaInspector](../../modules/server/src/main/scala/it/evadid/server/database/schema/DatabaseSchemaInspector.scala) | Reads metadata and compares it with the SQL script through pure schema comparison |
| [DatabaseSchemaMetadata](../../modules/server/src/main/scala/it/evadid/server/database/schema/DatabaseSchemaMetadata.scala) | Reads JDBC/MySQL metadata into named column, key and table values; columns are grouped by exact table name, never matched by LIKE patterns |
| [DatabaseSchemaComparison](../../modules/server/src/main/scala/it/evadid/server/database/schema/DatabaseSchemaComparison.scala) | Pure comparison and diagnostics, independently testable without a database |
| [DatabaseSchemaSetup](../../modules/server/src/main/scala/it/evadid/server/database/schema/DatabaseSchemaSetup.scala) | Explicit initialization, guarded against any existing tables, views or routines |
| [SchemaValidation](../../modules/server/src/main/scala/it/evadid/server/database/schema/SchemaValidation.scala) | Caches successful schema checks per database and table set; failed checks are repeated |
| [HistoryDatabase](../../modules/server/src/main/scala/it/evadid/server/database/history/HistoryDatabase.scala) | Resolves a request's database and requires the selected layout's schema |

Inspection reads metadata, not application rows. `setupIfEmpty` requires a dedicated
auto-commit connection, parses all definitions before creation and rechecks emptiness
under an advisory lock. It reads the application section of the same script without
creating or selecting another database. Startup and deployment never initialize or repair databases: the server refuses to start on an
incompatible backend schema and warns when the database is unreachable. Existing tables/views prevent initialization.

`DatabaseHistoryFormat` selects `BlobFormat` or `RelationalFormat` and exposes
`DatabaseTable`/`DatabaseColumn`/`MySqlType` metadata. Configuring another layout
changes the destination; it does not migrate existing data. History user IDs are
logical references; account log/token tables reference the account `user` table.

## Connection configuration

Backend defaults come from `SQL_HOST`, `SQL_PORT`, `SQL_DATABASE`, `SQL_USER`,
`SQL_PW` and optional `DB_FORMAT` (default `mysql`). History requests carry one
`DatabaseConfiguration`, resolved as follows:

| Configuration | Resolution |
| --- | --- |
| `BackendDatabase` | The receiving backend's environment configuration; default presets contain no server credentials |
| `DatabaseConfig` | Public address fields; uses backend credentials only when the target matches backend defaults |
| `DatabaseConfigWithCredentials` | Explicit address and credentials, used as supplied without per-field merging or consulting defaults |

`SyncDestinationDefinition` declares destinations; `UserConfig.defaultSyncDestinations(isLocalAccount)`
is their one default: browser IndexedDB with `SYNC_LAST` for every account, plus both
backend layouts with `SYNC_MAJOR` for online accounts. Local accounts cannot sign in to
the backend and sync only to the browser. The [synchronization guide](interaction-history.md) explains transmission
versus retention and per-context batching.

`AllUserInfo.credentials: UserCredentials` holds session tokens, an optional database
connection and optional `LlmConfiguration`. The user menu's **Session connections**
form (hidden unless the menu is opened with Shift) edits these; request construction chooses session configuration or the destination
definition directly. Credentials survive reload in the browser's IndexedDB login cache,
with backend-token validation, and logout removes them. Account rows, localStorage
`SavedUserPreferences`, exports and command logs exclude credentials, including
credentials attached to a destination. See [authentication](../authentication.md).

LLM requests carry `llmConfiguration: Option[LlmConfiguration]`. `Some(config)` is
used as-is, including an absent API key or token limit. `None` selects server defaults:
`OPENAI_API_URL` (default `https://api.openai.com/v1/chat/completions`), `OPENAI_MODEL`
(default `gpt-4o-mini`), `OPENAI_API_KEY` and optional `OPENAI_MAX_TOKENS`. Programming
hints use `OPENAI_PROGRAMMING_HINT_MODEL` (default `gpt-6.2-sol`). Redirects
are not followed. Local services may omit an API key; provider error bodies and API keys
are excluded from command logs, and prompts from text logs.

## Logging and proxy addresses

`ExecutionCommandFactory.storeLogIntoTable` takes a [`CommandLog`](../../modules/core/shared/src/main/scala/it/evadid/sql/CommandLog.scala),
whose case fixes the written columns. `Audit` tables (default `commandLog`; history commands
select `syncedLog`) store the command's `commandLogFilter` copy, else the privacy-filtered
command, and the verified account's ID, else `user-unknown` (Anonymous), as `userid`; custom
audit tables need the same writable columns. `feedback-llm-request` uses `FeedbackLlmAudit`
(`feedbackLlmLog`): the audit columns, with the full request without the LLM API key as payload,
plus `userIdInRequest` (the account the request names, also a local one without a `user` row, so no
foreign key) and the provider-reported `inputTokenForRequest`/`outputTokenForRequest`. The row is
inserted on arrival and the provider is called only after that insert finished or failed
(`RequestContext.logRow`), so a request stays logged if handling fails or the server stops; the token
counts are added by an update once the provider answered and stay NULL otherwise. Text logs keep only
the prompt lengths. `SessionSubmission` (`submissionLog`) stores `timestamp`, `ipAddress`,
`userid` and the submitted `SessionData` without credentials as `sessionDataSerialized` JSON.
`None` disables database logging. Logging failure warns without preventing commands from
executing. Anonymous logging grants no authorization.

Both `origin` and `ipAddress` use Play's resolved connection address. In the supplied
Compose deployment, Caddy is the public entry point and the backend port is not
published. Play trusts loopback and Caddy at `172.30.0.2`; automatic container addresses
start at `172.30.0.128/25` within `172.30.0.0/24`, keeping Caddy's address reserved.
If that subnet conflicts locally, update the network, Caddy address and trusted-proxy
configuration together, then recreate services with `docker compose down` / `up -d`.

Caddy replaces client forwarding headers with its validated peer address. An additional
proxy/NAT needs an explicit trust arrangement at that hop; never trust arbitrary
`X-Forwarded-For` values or all private networks. HTTP integration tests cover trusted
IPv4/IPv6 forwarding and spoof rejection.

## Failure diagnostics

Parsing errors identify the request/history entity and include a bounded, privacy-filtered
preview and parser reason. Command pools report attempted handlers and their last failure.
Server SQL runs through `SqlStatements`, which binds typed values, closes every statement and
result set, and wraps failures in `SqlFailure`: an operation, SQLState explanation and vendor error code. Original
JDBC errors stay in server logs; their cause chains are omitted from browser responses
because they can contain bound values or credentials. Unsupported formats and incompatible
schemas fail explicitly, without fallback readers or automatic repair.
