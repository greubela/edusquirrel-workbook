package it.evadid.workbook.interactions.reorderExercise

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.workbook.abstractions.InteractionFormat.ReorderInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import upickle.implicits.key
import upickle.default.ReadWriter

/** What a [[ReorderInteraction]] orders, listed in the correct order. */
enum ReorderItems derives ReadWriter {
  /** Lines of a program in `language`, shown as code. */
  @key("CodeLines") case CodeLines(lines: Seq[String], language: ProgrammingLanguage)
  /** Texts of the language maps. */
  @key("Texts") case Texts(ids: Seq[LanguageMapContentId])

  def size: Int = this match {
    case CodeLines(lines, _) => lines.size
    case Texts(ids) => ids.size
  }
}

/** Learners bring `items` into order by dragging; they start shuffled by `seed`. Without `orderConstraints` only the
  * listed order is correct, with them every order that keeps each pair's first item before its second
  * ([[ReorderGrader]]). `hints` are shown under the items of the same index.
  */
case class ReorderInteraction(override val elementId: ElementId, items: ReorderItems, seed: Long = 0,
    hints: Seq[LanguageMapContentId] = Nil, orderConstraints: Seq[(Int, Int)] = Nil)
  extends WorkbookInteractionElement[ReorderInteractionFormat.type] {

  override val associatedFactory = ReorderInteraction.factory
  require(orderConstraints.forall((first, second) => first != second && Seq(first, second).forall((0 until items.size).contains)),
    "Order constraints must reference distinct existing items")
  override val gradingElements = Seq(ReorderGrader(items.size, orderConstraints))

  override def validateState(state: ReorderInteractionState): Unit =
    require(state.sanitized(items.size) == state.order, "Stored order is no permutation of the exercise's items")

  override val defaultValue: ReorderInteractionState = ReorderInteractionState.shuffled(items.size, seed)

  /** Indices of the items to move, see [[ReorderGrading.misplaced]]. */
  override def wrongParts(state: ReorderInteractionState): Set[Int] =
    ReorderGrading.misplaced(state.sanitized(items.size), orderConstraints)

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
}

object ReorderInteraction {

  def codeLines(elementId: ElementId, lines: Seq[String], language: ProgrammingLanguage, seed: Long = 0,
      hints: Seq[LanguageMapContentId] = Nil, orderConstraints: Seq[(Int, Int)] = Nil): ReorderInteraction =
    ReorderInteraction(elementId, ReorderItems.CodeLines(lines, language), seed, hints, orderConstraints)

  def texts(elementId: ElementId, ids: Seq[LanguageMapContentId], seed: Long = 0): ReorderInteraction =
    ReorderInteraction(elementId, ReorderItems.Texts(ids), seed)

  val factory: SimpleWorkbookElementFactory[ReorderInteraction] = new SimpleWorkbookElementFactory[ReorderInteraction] {
    override protected val constructorFieldOrder = List("elementId", "items", "seed", "hints", "orderConstraints")

    override def finishSerialization(base: WorkbookElementSerializable, element: ReorderInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("items", element.items)
        .withElementAdded("seed", element.seed.toString)
        .withElementAddedAs("hints", element.hints)
        .withElementAddedAs("orderConstraints", element.orderConstraints)

    override def finishDeserialization(element: WorkbookElementSerializable): ReorderInteraction =
      ReorderInteraction(element.elementId, element.getElementAs[ReorderItems]("items"),
        element.getOptionalElementAs("seed", "0").toLongOption.getOrElse(0),
        element.getOptionalElementAs[Seq[LanguageMapContentId]]("hints", Nil),
        element.getOptionalElementAs[Seq[(Int, Int)]]("orderConstraints", Nil))
  }
}
