package it.evadid.workbook.elements.structure

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookStructureElement, WorkbookStructuringType}
import it.evadid.workbook.abstractions.WorkbookStructuringType.LEVEL_VARIANTS
import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

/** A task offered in one variant per level of the workbook (decision E4), e.g. ordering lines for beginners and writing
  * the code for advanced learners. Only the chosen level's variant is shown and counted; it has no answer of its own,
  * and each variant keeps its own answers and histories (N2). It is one task with one number
  * ([[WorkbookSection.tasks]]). See [the design](docs/project/workbook-levels/design.md).
  */
final case class LevelVariants(override val elementId: ElementId, variants: Seq[LevelVariants.Variant])
    extends WorkbookStructureElement[WorkbookElement] {
  require(variants.nonEmpty, s"Level variants $elementId offer no variant.")
  require(variants.map(_.level).distinct.size == variants.size, s"Level variants $elementId offer a level twice.")

  override val associatedFactory = LevelVariants.factory

  override lazy val structureType: WorkbookStructuringType = LEVEL_VARIANTS

  override def groupElements: Seq[WorkbookElement] = variants.map(_.element)

  def levels: Seq[WorkbookLevel] = variants.map(_.level)

  /** The variant shown at `level`; the first where none is for it (validated away in a workbook that offers levels). */
  def variant(level: WorkbookLevel): WorkbookElement = variants.find(_.level == level).getOrElse(variants.head).element
}

object LevelVariants {
  /** One level's form of the task. */
  final case class Variant(level: WorkbookLevel, element: WorkbookElement)

  val factory: WorkbookElementFactory[LevelVariants] = new WorkbookElementFactory[LevelVariants] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "levels", "variants")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementsAs[WorkbookElementReference]("variants").map(_.map(_.referencedId).toSet)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, LevelVariants] =
      for {
        levels <- element.getElementsAs[WorkbookLevel]("levels")
        elements <- element.getAndResolveWorkbookElements[WorkbookElement]("variants", parsedElements)
        _ <- Either.cond(levels.size == elements.size, (),
          SerializedException(s"Level variants ${element.elementId} have ${levels.size} levels for ${elements.size} variants."))
      } yield LevelVariants(element.elementId, levels.zip(elements).map(Variant.apply))

    override def toSerializableElement(element: LevelVariants): WorkbookElementSerializable =
      toFactoryBase(element)
        .withElementsAddedAs("levels", element.levels)
        .withElementsAddedAs[WorkbookElementReference]("variants", element.variants.map(_.element.asRef))
  }
}
