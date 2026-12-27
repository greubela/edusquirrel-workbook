package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import upickle.default.*
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured}

/** A design made in TurtleStitch, outside the workbook, with stitches (the embroidery workbook's masterpiece): the answer
  * is the uploaded project, a Snap state read by the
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
    override protected val constructorFieldOrder = List("elementId")

    override def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: TurtleStitchRecreateShapeInteractionLegacy): WorkbookElementSerializable =
      baseElement

    override def finishDeserialization(serialized: WorkbookElementSerializable): TurtleStitchRecreateShapeInteractionLegacy =
      TurtleStitchRecreateShapeInteractionLegacy(serialized.elementId)
  }
}

case class TurtleStitchRecreateShapeInteractionLegacy(override val elementId: ElementId) extends WorkbookInteractionElement[TurtleProjectFormat.type] {
  override val associatedFactory = TurtleStitchRecreateShapeInteractionLegacy.factory

  /** Until a project is uploaded, the empty Snap project, which renderers show as no upload. */
  override val defaultValue: ProgrammingState = TurtleStitchRecreateShapeInteractionLegacy.noUpload

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()

}
