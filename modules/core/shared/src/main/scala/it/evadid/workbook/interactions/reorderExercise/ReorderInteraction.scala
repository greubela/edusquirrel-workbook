package it.evadid.workbook.interactions.reorderExercise

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.ReorderInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

/** Learners bring `items`, listed in the correct order, into order by dragging; they start shuffled by `seed`. Each
  * item is content that says what it is (text, code in a language, …). Without `orderConstraints` only the listed
  * order is correct, with them every order that keeps each pair's first item before its second ([[ReorderGrader]]).
  * `hints` are shown under the items of the same index.
  */
case class ReorderInteraction(override val elementId: ElementId, items: Seq[WorkbookContent], seed: Long = 0,
    hints: Seq[LanguageMapContentId] = Nil, orderConstraints: Seq[(Int, Int)] = Nil)
  extends WorkbookInteractionElement[ReorderInteractionFormat.type] {

  override val associatedFactory = ReorderInteraction.factory
  require(orderConstraints.forall((first, second) => first != second && Seq(first, second).forall(items.indices.contains)),
    "Order constraints must reference distinct existing items")
  override val gradingElements = Seq(ReorderGrader(items.size, orderConstraints))

  override def shownContents: Seq[WorkbookContent] = items

  override def validateState(state: ReorderInteractionState): Unit =
    require(state.sanitized(items.size) == state.order, "Stored order is no permutation of the exercise's items")

  override val defaultValue: ReorderInteractionState = ReorderInteractionState.shuffled(items.size, seed)

  /** Indices of the items to move, see [[ReorderGrading.misplaced]]. */
  override def wrongParts(state: ReorderInteractionState): Set[Int] =
    ReorderGrading.misplaced(state.sanitized(items.size), orderConstraints)

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
}

object ReorderInteraction {

  /** Lines of a program in `language`, each shown as code. */
  def codeLines(elementId: ElementId, lines: Seq[String], language: ProgrammingLanguage, seed: Long = 0,
      hints: Seq[LanguageMapContentId] = Nil, orderConstraints: Seq[(Int, Int)] = Nil): ReorderInteraction =
    ReorderInteraction(elementId, lines.map(WorkbookContent.code(language, _)), seed, hints, orderConstraints)

  /** Texts of the language maps. */
  def texts(elementId: ElementId, ids: Seq[LanguageMapContentId], seed: Long = 0): ReorderInteraction =
    ReorderInteraction(elementId, ids.map(WorkbookContent(_)), seed)

  val factory: SimpleWorkbookElementFactory[ReorderInteraction] = new SimpleWorkbookElementFactory[ReorderInteraction] {
    override protected val constructorFieldOrder = List("elementId", "items", "seed", "hints", "orderConstraints")

    override def finishSerialization(base: WorkbookElementSerializable, element: ReorderInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("items", element.items)
        .withElementAdded("seed", element.seed.toString)
        .withElementAddedAs("hints", element.hints)
        .withElementAddedAs("orderConstraints", element.orderConstraints)

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, ReorderInteraction] =
      for {
        items <- element.getElementAs[Seq[WorkbookContent]]("items")
        seed <- element.getOptionalElementAs("seed", "0")
        hints <- element.getOptionalElementAs[Seq[LanguageMapContentId]]("hints", Nil)
        orderConstraints <- element.getOptionalElementAs[Seq[(Int, Int)]]("orderConstraints", Nil)
      } yield ReorderInteraction(element.elementId, items, seed.toLongOption.getOrElse(0), hints, orderConstraints)
  }
}
