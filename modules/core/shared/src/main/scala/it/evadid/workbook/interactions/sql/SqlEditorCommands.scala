package it.evadid.workbook.interactions.sql

import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.workbook.interactions.sql.SqlDatabaseConfig
import upickle.default.*
import upickle.implicits.key

object SqlEditorCommands {
  final case class Request(databaseConfig: SqlDatabaseConfig, sql: Option[String] = None) derives upickle.default.ReadWriter

  final case class Column(name: String, dataType: String, nullable: Boolean, primaryKey: Boolean) derives upickle.default.ReadWriter

  final case class ForeignKey(column: String, targetTable: String, targetColumn: String) derives upickle.default.ReadWriter

  final case class Table(name: String, columns: Seq[Column], foreignKeys: Seq[ForeignKey]) derives upickle.default.ReadWriter

  final case class Result(columns: Seq[String] = Nil, rows: Seq[Seq[Option[String]]] = Nil,
      affectedRows: Option[Int] = None, truncated: Boolean = false) derives upickle.default.ReadWriter

  enum Status derives upickle.default.ReadWriter {
    @key("Ready") case Ready
    @key("Unreachable") case Unreachable
    @key("ConfigurationError") case ConfigurationError
    @key("QueryError") case QueryError
  }

  final case class Response(status: Status, message: String = "", results: Seq[Result] = Nil,
      schema: Seq[Table] = Nil, schemaError: Option[String] = None) derives upickle.default.ReadWriter

  lazy val execute = ExecutionCommandFactory[Request, Response](
    "sql-editor-execute", requiresLogin = true)
}
