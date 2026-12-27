# SQL editor

[`SqlCommandExercise`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/sql/SqlCommandExercise.scala)
saves a SQL string as the answer and names the exercise's database with a `SqlDatabaseConfig`; credentials never appear
in definitions or answers.

```scala
import it.evadid.workbook.interactions.sql.*

SqlCommandExercise(
  elementId = ElementId("sql-students"),
  databaseConfig = SqlDatabaseConfig("school_exercises"),
  initialSql = "SELECT id, name FROM students;"
)
```

The editor ([`editor/sql`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/sql/SqlEditor.scala))
works on the bound answer; its renderer `HtmlSqlCommandExerciseRenderer` (`interactionRenderer/sql`) binds it and
places the editor fullscreen. Wire types are in [`SqlEditorCommands`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/sql/SqlEditorCommands.scala),
the JDBC handler is the server's [`SqlEditorExecution`](../../modules/server/src/main/scala/it/evadid/server/sqlEditor/SqlEditorExecution.scala).

## Editing and execution

- The text tab is `CodeMirrorEditor` with MySQL syntax. The block tab has its own clause palette
  ([`SqlBlocks`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/sqlblocks/SqlBlocks.scala)), since
  turtle and VM blocks do not represent SQL; arbitrary SQL stays raw clause content, so comments, quoted strings and
  nested queries survive. Switching tabs never converts SQL through Python or the VM.
- Run executes one statement (multi-query execution is disabled). Results show column labels, SQL NULL and affected row
  counts; they are bounded, with truncation reported, and execution and connections have deadlines.
- The connection status tells unavailable database, missing server configuration and missing backend access apart; a
  syntax error keeps it connected. The diagram below the results shows tables, columns, primary keys and foreign keys
  from JDBC metadata, refreshed after each run; schema lookup errors are reported separately.

## Server configuration

The command requires the backend login and reuses the server's `SQL_HOST` and `SQL_PORT`:

- `SQL_EDITOR_DATABASES`: comma-separated allow-list of exercise databases. Other names, or names with characters other
  than letters, digits and underscores, are rejected.
- `SQL_EDITOR_USER`, `SQL_EDITOR_PW`: a teaching account with privileges **only on the exercise databases**; MySQL's
  grants, not the editor, protect qualified table names and database switches. Learner SQL never runs with the account
  or synchronization credentials, and missing teaching credentials never fall back to them.

Teaching data must already exist. Changes commit by MySQL's autocommit; exercises sharing a database share its
contents.

## Test workbook sample

The test workbook's **SQL editor** section (`homepage/workbook/design/`) joins `students` and `teachers`, filters grades
10 and above and sorts by name. Load
[sql-editor-demo.sql](../../resources/workbookresources/TestWorkbook/sql-editor-demo.sql) with a provisioning account
(creates `school_exercises`; repeated imports keep rows), allow-list `school_exercises`, configure the teaching
credentials and sign in: the query returns Lina and Sam with their teachers. Without a database the sample still edits
and shows the configuration status. Another dataset needs only provisioning, the allow-list and the exercise's
`SqlDatabaseConfig` and `initialSql`.

## Validation

```sh
sbt 'client/testOnly *SqlBlocksSpec'
sbt 'coreJVM/testOnly *SqlCommandExerciseSpec'
sbt 'server/testOnly *SqlEditor*Spec'
```

They cover lossless editing of nested, quoted and commented SQL, clause order, serialization, the allow-list, SQL NULL,
result-set cleanup, row limits and metadata wildcard escaping.
