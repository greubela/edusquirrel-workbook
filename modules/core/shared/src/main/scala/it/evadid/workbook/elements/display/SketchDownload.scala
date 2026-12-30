package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import upickle.default.ReadWriter
import upickle.implicits.key

/** A button that downloads an Arduino sketch as the file `name` (with the ending `.ino`, dated like every download)
  * once the part it names is solved (decision P4): the learner's own program of a stage, or a fixed reference sketch. It has no answer.
  * See [the design](docs/project/plant-workshop-stages/design.md).
  */
final case class SketchDownload(override val elementId: ElementId, label: LanguageMapContentId, name: String,
    source: SketchDownload.Source) extends WorkbookDisplayElement {
  require(name.nonEmpty && !name.exists("/.".contains(_)), s"Sketch download $elementId needs a file name without folder or ending.")

  override val associatedFactory = SketchDownload.factory
}

object SketchDownload {
  /** What the button downloads, and the part whose solution enables it ([[solvedBy]]). */
  enum Source derives ReadWriter {
    /** The program of the stage `stage` ([[it.evadid.workbook.interactions.programming.ProgrammingExerciseStage]]):
      * its shared exercise's current answer as Arduino C, once the stage is solved.
      */
    @key("OwnProgram")
    case OwnProgram(stage: ElementId)
    /** The fixed `sketch`, once the graded part `part` is solved (P3: the ordering of a beginner's variant). */
    @key("Reference")
    case Reference(sketch: String, part: ElementId)

    /** The element whose solution enables the button. */
    def solvedBy: ElementId = this match {
      case OwnProgram(stage) => stage
      case Reference(_, solved) => solved
    }
  }

  val factory = new SimpleWorkbookElementFactory[SketchDownload]() {
    override protected val constructorFieldOrder = List("elementId", "label", "name", "source")

    override def finishSerialization(base: WorkbookElementSerializable, element: SketchDownload): WorkbookElementSerializable =
      base.withElementAddedAs("label", element.label).withElementAdded("name", element.name)
        .withElementAddedAs("source", element.source)

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, SketchDownload] =
      for {
        label <- element.getElementAs[LanguageMapContentId]("label")
        name <- element.getElementAs[String]("name")
        source <- element.getElementAs[Source]("source")
      } yield SketchDownload(element.elementId, label, name, source)
  }
}
