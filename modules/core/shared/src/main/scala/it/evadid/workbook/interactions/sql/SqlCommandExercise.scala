package it.evadid.workbook.interactions.sql

import it.evadid.workbook.abstractions.InteractionFormat.SqlCommandExerciseFormat
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*

/** A database name resolved against the backend's exercise database configuration.
  * Connection credentials deliberately never travel in workbook JSON.
  */
final case class SqlDatabaseConfig(databaseName: String) derives ReadWriter

/** An SQL query against an exercise database, saved as its text under a format of its own: a query is no
  * `ProgrammingState`. To do (docs/project/interaction-consolidation.md): it is shown only in the design workbook and has no
  * grader yet.
  */
final case class SqlCommandExercise(
    override val elementId: ElementId,
    databaseConfig: SqlDatabaseConfig,
    initialSql: String = "SELECT * FROM table_name;"
) extends WorkbookInteractionElement[SqlCommandExerciseFormat.type] {

  override val associatedFactory = SqlCommandExercise.factory
  override val defaultValue: String = initialSql

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil

}

object SqlCommandExercise {

  val factory: WorkbookElementFactory[SqlCommandExercise] = new WorkbookElementFactory[SqlCommandExercise] {
    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[ElementId] = Set.empty

    override def fromSerializedElement(element: WorkbookElementSerializable, parsed: Map[ElementId, WorkbookElement]): SqlCommandExercise =
      SqlCommandExercise(element.elementId, element.getElementAs[SqlDatabaseConfig]("databaseConfig"),
        element.getOptionalElementAs[String]("initialSql", "SELECT * FROM table_name;"))

    override def toSerializableElement(element: SqlCommandExercise): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs("databaseConfig", element.databaseConfig)
        .withElementAddedAs("initialSql", element.initialSql)
  }
}
