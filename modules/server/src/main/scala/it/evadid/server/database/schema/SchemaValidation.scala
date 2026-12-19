package it.evadid.server.database.schema

import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.server.BlockingExecution
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.server.database.Database
import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
import scala.concurrent.duration.*
import scala.concurrent.{Await, Future}

/** Validates each database's schema once and remembers the successful result. A failed or incompatible check is
  * not kept: it is repeated by the next request, so a database that comes up later or is repaired becomes usable.
  * Schemas changed while the server runs are therefore detected only after a restart.
  */
final class SchemaValidation {

  import SchemaValidation.*

  private val logger = ConsoleLogger("SchemaValidation")

  private val validated = EvaDataCache[Requirement, DatabaseSchemaInspector.Report](logger, AsyncCacheFunction(requirement =>
    BlockingExecution {
      val report = Database.withConnection(requirement.database, "inspecting the database schema", logger) { connection =>
        DatabaseSchemaInspector.inspect(connection, requirement.tables)
      }
      require(report.valid, s"Database schema is incompatible: ${report.describe}")
      report
    }))

  /** Fails with the inspection's diagnostics unless the database holds the `requirement`'s tables as scripted. */
  def requireValid(requirement: Requirement): Unit = Await.result(validate(requirement), checkTimeout)

  def validate(requirement: Requirement): Future[DatabaseSchemaInspector.Report] =
    validated.loadAsFuture(requirement)(using BlockingExecution.context)
}

object SchemaValidation {
  private val checkTimeout = 30.seconds

  /** The `tables` of the script that `database` must hold; empty requires every table. */
  final case class Requirement(database: DatabaseConfigWithCredentials, tables: Set[String]) {
    override def toString: String = s"Requirement(${database.withoutCredentials}, ${tables.toSeq.sorted.mkString(",")})"
  }
}
