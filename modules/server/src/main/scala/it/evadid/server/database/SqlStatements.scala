package it.evadid.server.database

import it.evadid.core.util.io.ParsingContext
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.io.serializer.DefaultSerializer
import java.sql.{Connection, PreparedStatement, ResultSet, SQLException, Statement}
import java.time.Instant
import scala.util.Using

/** Prepared statements with typed bindings on a caller-owned connection.
  * SQL texts are constants: every value, including optional filters, is bound as a parameter.
  * Each statement and result set is closed once used; failures pass through [[SqlFailure]],
  * so neither diagnostics nor logs contain bound values.
  */
final class SqlStatements(connection: Connection, logger: Logger) {

  import SqlStatements.*

  def update(sql: String, values: Value*): Int = prepared(sql, values)(_.executeUpdate())

  /** Runs an INSERT or UPDATE unless it would duplicate a unique key; returns whether a row was written or matched. */
  def updateUnlessDuplicate(sql: String, values: Value*): Boolean = prepared(sql, values) { statement =>
    try statement.executeUpdate() > 0
    catch case error: SQLException if error.getErrorCode == duplicateKeyErrorCode => false
  }

  /** Runs an INSERT into a table with an auto-increment key; returns the generated key of the written row. */
  def insertReturningKey(sql: String, values: Value*): Option[Long] =
    prepared(sql, values, connection.prepareStatement(_, Statement.RETURN_GENERATED_KEYS)) { statement =>
      if statement.executeUpdate() > 0 then rows(statement.getGeneratedKeys)(_.getLong(1)).headOption else None
    }

  def query[A](sql: String, values: Value*)(read: ResultSet => A): Seq[A] =
    prepared(sql, values)(statement => rows(statement.executeQuery())(read))

  private def prepared[A](sql: String, values: Seq[Value], prepare: String => PreparedStatement = connection.prepareStatement)
                         (run: PreparedStatement => A): A =
    SqlFailure(s"executing SQL ${ParsingContext.preview(sql)}", logger) {
      require(values.forall(_ != null), "SQL parameters must not be null")
      Using.resource(prepare(sql)) { statement =>
        values.zipWithIndex.foreach((value, index) => bind(statement, index + 1, value))
        run(statement)
      }
    }
}

object SqlStatements {
  type Value = String | Long | Instant

  /** Database times are [[DefaultSerializer.instantText]]: UTC with nine fractional digits, which MySQL's
    * `DATETIME` (six at most) cannot hold.
    */
  def instant(text: String): Instant = {
    val parsed = Instant.parse(text)
    require(DefaultSerializer.instantText(parsed) == text, "Database times must be canonical ISO 8601 UTC text with nine fractional digits")
    parsed
  }

  /** MySQL `ER_DUP_ENTRY`. */
  private val duplicateKeyErrorCode = 1062

  /** Binds an optional filter as two parameters for `(? = 0 OR column = ?)`: a flag and a placeholder-safe value. */
  def optionalFilter(value: Option[String]): Seq[Value] = Seq(if value.isDefined then 1L else 0L, value.getOrElse(""))

  /** Reads every row of `resultSet`, starting at the first, and closes it. */
  def rows[A](resultSet: ResultSet)(read: ResultSet => A): Seq[A] =
    Using.resource(resultSet)(rs => Iterator.continually(rs.next()).takeWhile(identity).map(_ => read(rs)).toList)

  private def bind(statement: PreparedStatement, position: Int, value: Value): Unit = value match {
    case number: Long => statement.setLong(position, number)
    case text: String => statement.setString(position, text)
    case instant: Instant => statement.setString(position, DefaultSerializer.instantText(instant))
  }
}
