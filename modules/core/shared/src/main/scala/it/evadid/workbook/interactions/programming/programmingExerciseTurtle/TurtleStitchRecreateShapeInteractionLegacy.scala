package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.core.util.io.Serializer
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import upickle.default.*
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateSnapStructured}

import it.evadid.core.util.io.serializer.DefaultSerializer.given
/** A shape to recreate in TurtleStitch, outside the workbook: the answer is the uploaded project, a Snap state read by the
  * convert pipeline ([[it.evadid.vm.conversion.ProgrammingStateConverter.convert]]) with every library an exercise can
  * give ([[dependencies]]); nothing grades it.
  */
object TurtleStitchRecreateShapeInteractionLegacy {
  /** The libraries an uploaded project is read with: every library an exercise can give, as TurtleStitch projects may
    * use any of them.
    */
  val dependencies: Set[BeDependency] = KnownDependencies.libraries

  /** The answer before an upload: the empty project. */
  lazy val noUpload: ProgrammingState = ProgrammingStateSnapStructured.empty.updateDependencies(_ ++ dependencies)

  val factory = new SimpleWorkbookElementFactory[TurtleStitchRecreateShapeInteractionLegacy]() {
    override protected val constructorFieldOrder = List("elementId", "filenameRelToResources")


    override def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: TurtleStitchRecreateShapeInteractionLegacy): WorkbookElementSerializable = {
      baseElement.withElementAdded("filenameRelToResources", infoElement.filenameRelToResources)
    }

    override def finishDeserialization(serialized: WorkbookElementSerializable): TurtleStitchRecreateShapeInteractionLegacy = {
      TurtleStitchRecreateShapeInteractionLegacy(serialized.elementId, serialized.getElementAs("filenameRelToResources"))
    }
  }
}

case class TurtleStitchRecreateShapeInteractionLegacy(
                                                 override val elementId: String,
                                                 val filenameRelToResources: String
                                               ) extends WorkbookInteractionElement[TurtleProjectFormat.type] {
  override val associatedFactory = TurtleStitchRecreateShapeInteractionLegacy.factory

  /** Until a project is uploaded, the empty Snap project, which renderers show as no upload. */
  override val defaultValue: ProgrammingState = TurtleStitchRecreateShapeInteractionLegacy.noUpload

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()

}
