# Database setup and connections

[setup.sql](../../deployment/database/setup.sql) is the single schema source for MySQL (`MYSQL_IMAGE` of [common.sh](../../deployment/lib/common.sh)): account and login-token
tables, workbook shares ([workbook shares](workbook-shares.md)), command/sync/LLM-feedback/submission logs, both history layouts (they can share one database) and the anonymous
logging identity. History storage: [interaction histories](history-storage-and-synchronization.md), including the
[timestamp representation](history-storage-and-synchronization.md#timestamp-representation).

## Set up an existing empty database

```sh
mysql --host=HOST --user=USER --password --database=YOUR_EMPTY_DATABASE < deployment/database/setup.sql
```

The script neither creates nor selects a database (it needs table and temporary-table privileges, not
`CREATE DATABASE`) and runs only on an empty one: any existing table or view fails it with
`setup_requires_empty_database` before application DDL. It never alters, drops, migrates or completes existing tables.
Run it as a normal batch, without `--force` or an option that continues after errors, so the guard leaves existing data
untouched. MySQL DDL is not transactional: a failure during creation can leave a partial schema, which setup then
refuses.

For disposable development data, recreate the database (deleting rows is not enough), then run setup again:

```sql
DROP DATABASE IF EXISTS edusquirrel_dev;
CREATE DATABASE edusquirrel_dev CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
```

The deployed database is checked or recreated by [deploy-database.sh](../../deployment/database/deploy-database.sh)
([deployment](../workflow/deployment.md#database)); other schema changes to a live database are separately reviewed operations.

## Inspection and initialization

[`database.schema`](../../modules/server/src/main/scala/it/evadid/server/database/schema) parses the packaged script
(`DatabaseSqlScripts`), reads JDBC metadata (`DatabaseSchemaMetadata`: columns grouped by exact table name, never LIKE
patterns) and compares both in a pure, database-free step (`DatabaseSchemaComparison`, `DatabaseSchemaInspector`).
`SchemaValidation` caches successful checks per database and table set and repeats failed ones;
[`HistoryDatabase`](../../modules/server/src/main/scala/it/evadid/server/database/history/HistoryDatabase.scala)
requires the selected layout's schema.

Inspection reads metadata, never application rows. `DatabaseSchemaSetup.setupIfEmpty` (MySQL integration test sources) needs a dedicated auto-commit
connection, parses all definitions first and rechecks emptiness under an advisory lock. Startup and deployment never
initialize or repair a database: the server refuses to start on an incompatible schema and warns when the database is
unreachable.

`DatabaseHistoryFormat` selects `BlobFormat` or `RelationalFormat`; configuring another layout changes the destination
and migrates nothing. History user IDs are logical references; account log and token tables reference `user`.

## Connection configuration

Backend defaults come from `SQL_HOST`, `SQL_PORT`, `SQL_DATABASE`, `SQL_USER`, `SQL_PW` and optional `DB_FORMAT`
(default `mysql`). A history request carries one `DatabaseConfiguration`:

| Configuration | Resolution |
| --- | --- |
| `BackendDatabase` | The receiving backend's environment; default presets contain no server credentials |
| `DatabaseConfig` | Public address fields; backend credentials only when the target matches the backend's defaults |
| `DatabaseConfigWithCredentials` | Address and credentials as supplied, never merged with defaults |

`UserConfig.defaultSyncDestinations(isLocalAccount)` is the one default for `SyncDestinationDefinition`s: browser
IndexedDB keeping the whole history for every account, plus both backend layouts for online accounts (local accounts
cannot sign in to the backend). What each receives: [interaction histories](history-storage-and-synchronization.md#strategies).

`AllUserInfo.credentials` holds session tokens and optional database and `LlmConfiguration` overrides, edited in the
user menu's **Session connections** form (menu opened with Shift); where they are kept and never written:
[authentication](authentication.md#contracts). An LLM request's `Some(config)` is used as-is; `None` selects the
server's `OPENAI_API_URL`, `OPENAI_MODEL`, `OPENAI_API_KEY` and `OPENAI_MAX_TOKENS` (defaults in
[`ServerConfig`](../../modules/server/src/main/scala/it/evadid/server/ServerConfig.scala)) for every kind of request.
`OPENAI_MODEL` lists models separated by commas (a plain value is a list of one, brackets are optional); each is tried only when the request to the one before it failed
(`LlmCompletion.firstCompletion`).
Redirects are not followed; API keys and provider error bodies never enter command logs, nor prompts text logs.

## Logging and proxy addresses

`ExecutionCommandFactory.storeLogIntoTable` takes a
[`CommandLog`](../../modules/core/shared/src/main/scala/it/evadid/distribution/command/CommandLog.scala), whose case fixes the columns:

- `Audit` (`commandLog`; history commands `syncedLog`): the command's `commandLogFilter` copy, else the privacy-filtered
  command, and the verified account's ID, else `user-unknown` (Anonymous; it grants no authorization). Custom audit
  tables need the same columns.
- `FeedbackLlmAudit` (`feedbackLlmLog`, for `feedback-llm-request`): the request without its API key, the user it names
  (`userIdInRequest`, also a local one, so no foreign key) and the provider's token counts. The row is inserted before
  the provider is called (`RequestContext.logRow`), so a failed or interrupted request stays logged; the counts are
  added once the provider answers.
- `SessionSubmission` (`submissionLog`): time, address, user and the credential-free `SessionData` JSON.

`None` disables database logging; a logging failure warns and never stops the command.

`origin` and `ipAddress` are Play's resolved connection address. In the Compose deployment
([docker-compose.yml](../../deployment/server/docker-compose.yml)) Caddy is the only public entry, replaces client
forwarding headers with its validated peer address and is the one trusted proxy besides loopback (its fixed address is
reserved outside the containers' automatic range). Change network, Caddy address and trusted proxy together, then
recreate the services; an additional proxy or NAT needs its own explicit trust, never arbitrary `X-Forwarded-For`
values or all private networks. HTTP integration tests cover trusted IPv4/IPv6 forwarding and spoof rejection.

## Failure diagnostics

Parsing errors name the request or history entity with a bounded, privacy-filtered preview. Command pools report the
handlers tried and the last failure. SQL failures and their redaction: [backend server](backend-server.md#contracts).
Unsupported formats and incompatible schemas fail explicitly, without fallback readers or automatic repair.
