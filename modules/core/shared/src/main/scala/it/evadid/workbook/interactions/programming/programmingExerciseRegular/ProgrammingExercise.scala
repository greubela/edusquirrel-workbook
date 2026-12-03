package it.evadid.workbook.interactions.programming.programmingExerciseRegular
import it.evadid.workbook.interactions.programming.{ProgramTraceAnnotator, ProgramTransformationsAnnotator}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.core.util.io.Serializer
import it.evadid.vm.BeProgram
import it.evadid.vm.test.BeTestSuite
import it.evadid.workbook.abstractions.{WorkbookElement, *}
import it.evadid.workbook.interactions.programming.AdditionalProgrammingTestInfo
import it.evadid.workbook.interactions.programming.state.snap.ProgrammingEditorPalette
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.workbook.history.InteractionHistory
import upickle.default.*

import it.evadid.workbook.interactions.programming.state.ProgrammingStateSnapScalaModel
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*
import scala.util.Try

import it.evadid.core.util.io.serializer.DefaultSerializer.given
case class ProgrammingExercise(
                                override val elementId: String,
                                testSuite: Option[BeTestSuite] = None,
                                editorPalette: ProgrammingEditorPalette = ProgrammingEditorPalette.Default,

                                /** Optional Python turtle program whose drawing is the target for geometric matching. */
                                referencePython: Option[String] = None,
                                dependencies: Set[BeDependency] = KnownDependencies.libraries
                              ) extends WorkbookInteractionElement[ProgrammingExerciseFormat.type]
    derives upickle.default.ReadWriter {
  override val associatedFactory = ProgrammingExercise.factory

  /** A small Snap project, depending on the exercise's libraries (every library by default). */
  override val defaultValue: ProgrammingState = ProgrammingStateSnapScalaModel.mini.withDependencies(dependencies)
  override val gradingElements = testSuite.toList.flatMap(_.graders)
  override val annotationElements = List(ProgramTraceAnnotator(), ProgramTransformationsAnnotator())
  override def withShownEditsCommitted(value: InteractionStateType) = ProgrammingState.withShownEditsCommitted(value)

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()

}

object ProgrammingExercise {

  val factory: WorkbookElementFactory[ProgrammingExercise] = new WorkbookElementFactory[ProgrammingExercise]() {
    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[String] = Set()

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[String, WorkbookElement]): ProgrammingExercise = {
      ProgrammingExercise(
        element.elementId,
        element.getOptionalElementAs[Option[BeTestSuite]]("testSuite", None),
        element.getOptionalElementAs[ProgrammingEditorPalette]("editorPalette", ProgrammingEditorPalette.Default),
        element.getOptionalElementAs[Option[String]]("referencePython", None),
        element.getOptionalElementAs[Set[BeDependency]]("dependencies", KnownDependencies.libraries)
      )
    }

    override def toSerializableElement(element: ProgrammingExercise): WorkbookElementSerializable =
      val serialized = toFactoryBase(element)
        .withElementAddedAs("testSuite", element.testSuite)
        .withElementAddedAs("editorPalette", element.editorPalette)
        .withElementAddedAs("referencePython", element.referencePython)
      if element.dependencies == KnownDependencies.libraries then serialized else serialized.withElementAddedAs("dependencies", element.dependencies)
  }

}
