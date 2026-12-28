package it.evadid.server.database

import it.evadid.core.util.logging.Logger
import java.sql.SQLException

/** What kind of failure a JDBC error is, by its SQLState class; [[advice]] tells an operator what to check. */
enum SqlFailureKind(val advice: String) {
  case Connection extends SqlFailureKind("Could not connect to or communicate with the database; check availability and connection settings.")
  case Credentials extends SqlFailureKind("The database rejected the credentials; check the configured database user and password.")
  case Constraint extends SqlFailureKind("A database constraint rejected the data; check unique keys and referenced records.")
  case ValueOutOfRange extends SqlFailureKind("A value exceeds the column limits or has an unsupported database format.")
  case Conflict extends SqlFailureKind("The transaction conflicted with another operation; retry the request.")
  case Query extends SqlFailureKind("The database rejected the query; check table/column names and database permissions.")
  case Other extends SqlFailureKind("The database could not complete the operation; check the server database logs.")
}

object SqlFailureKind {
  /** The kind of `error`, by the class (first two characters) of its SQLState. */
  def of(error: SQLException): SqlFailureKind = Option(error.getSQLState).map(_.take(2)) match {
    case Some("08") => Connection
    case Some("28") => Credentials
    case Some("23") => Constraint
    case Some("22") => ValueOutOfRange
    case Some("40") => Conflict
    case Some("42") => Query
    case _ => Other
  }
}

/** A JDBC failure while `operation` ran, of `kind`, keeping the SQL state and code but not the vendor's message, which
  * may contain credentials or answer data.
  */
final class SqlFailureException(val operation: String, val kind: SqlFailureKind, state: String, code: Int)
  extends SQLException(s"SQL error while $operation: ${kind.advice} (SQLState=${Option(state).getOrElse("unknown")}, errorCode=$code)",
    state, code)

/** SQL diagnostics never include prepared-statement bindings in transport errors. */
object SqlFailure {
  def apply[A](operation: String, logger: Logger)(run: => A): A =
    try run
    catch {
      case contextual: SqlFailureException => throw contextual
      case error: SQLException =>
        // Vendor exceptions may contain credentials or answer data. Retain them in
        // server logs, not the cause chain serialized into the browser response.
        logger.logExceptionWarn(s"SQL failure while $operation", error)
        throw SqlFailureException(operation, SqlFailureKind.of(error), error.getSQLState, error.getErrorCode)
    }
}
