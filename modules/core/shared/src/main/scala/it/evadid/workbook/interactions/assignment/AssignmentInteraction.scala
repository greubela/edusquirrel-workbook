package it.evadid.workbook.interactions.assignment

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.AssignmentInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import upickle.default.ReadWriter
import upickle.implicits.key

/** One item to assign. `wrongFeedback` is shown when the item is assigned wrongly, `reasonPrompt` asks for its reason
  * when the flow asks for reasons, and `explanation` says why its category is right once every item is assigned
  * correctly ([[AssignmentGrader]]).
  */
case class AssignmentItem(content: WorkbookContent, wrongFeedback: Option[LanguageMapContentId] = None,
    reasonPrompt: Option[LanguageMapContentId] = None, explanation: Option[LanguageMapContentId] = None) derives ReadWriter

/** How an assignment proceeds: graded on request or after every change (`immediateFeedback`), and whether each item
  * needs a reason before it is assigned (`reasons`).
  */
case class AssignmentFlow(immediateFeedback: Boolean = false, reasons: Boolean = false) derives ReadWriter

/** How an assignment looks, independent of its flow. */
enum AssignmentLayout derives ReadWriter {
  /** Items and categories in two columns, connected by lines. */
  @key("Lines") case Lines
  /** Categories as fields that items are placed on one after another, in fullscreen opened by `openButtonLabel`. */
  @key("Board") case Board(openButtonLabel: LanguageMapContentId)
  /** Every item rated on the same scale of categories. */
  @key("Scale") case Scale
}

/** Assigns each item one of the categories. A category may take several items or none, so categories can be
  * distractors. With `expected` (the correct category of every item) an [[AssignmentGrader]] grades it; without, it
  * is ungraded, as a survey. The companion's methods build the common configurations.
  * To do (docs/project/interaction-consolidation.md): an item in several categories (n:m).
  */
case class AssignmentInteraction(override val elementId: ElementId, instruction: Option[LanguageMapContentId],
    items: Seq[AssignmentItem], categories: Seq[WorkbookContent], expected: Option[Seq[Int]],
    flow: AssignmentFlow = AssignmentFlow(), layout: AssignmentLayout = AssignmentLayout.Lines)
  extends WorkbookInteractionElement[AssignmentInteractionFormat.type] {

  require(items.nonEmpty && categories.nonEmpty, "An assignment needs items and categories")
  require(expected.forall(answers => answers.size == items.size && answers.forall(categories.indices.contains)),
    "Every item needs exactly one existing expected category")
  require(!flow.immediateFeedback || expected.nonEmpty, "Immediate feedback needs expected categories")
  // To do (docs/project/interaction-consolidation.md): only the board asks for reasons so far.
  require(!flow.reasons || layout.isInstanceOf[AssignmentLayout.Board], "Only a board asks for reasons")

  override val associatedFactory = AssignmentInteraction.factory

  override def shownContents: Seq[WorkbookContent] = items.map(_.content) ++ categories

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val defaultValue: AssignmentState = AssignmentState.empty(items.size, flow.reasons)
  override val gradingElements = expected.map(answers => AssignmentGrader(answers, categories.size, flow.immediateFeedback,
    items.zipWithIndex.flatMap((item, index) => item.explanation.map(index -> _)).toMap)).toSeq

  private def clean(state: AssignmentState) = state.sanitized(items.size, categories.size, flow.reasons)

  override def validateState(state: AssignmentState): Unit =
    require(state == clean(state), "Stored assignment does not belong to this exercise")

  /** Indices of the items assigned to a wrong category, as the grader judges them. */
  override def wrongParts(state: AssignmentState): Set[Int] =
    expected.fold(Set.empty[Int])(AssignmentGrader.wrongAssignments(_, categories.size, state))

  /** The wrong feedback of the `marked` items (as [[wrongParts]] marks them), in item order. */
  def wrongFeedback(marked: Set[Int]): Seq[LanguageMapContentId] = items.indices.filter(marked).flatMap(items(_).wrongFeedback)

  /** The category of every item in `state`. */
  def categoriesOf(state: AssignmentState): Seq[Option[Int]] = clean(state).categoryByItem

  /** The items `state` assigns to `category`, in item order. */
  def itemsIn(state: AssignmentState, category: Int): Seq[Int] =
    categoriesOf(state).zipWithIndex.collect { case (Some(`category`), item) => item }

  /** The items `state` assigns to no category yet, in item order. */
  def unassignedItems(state: AssignmentState): Seq[Int] = categoriesOf(state).zipWithIndex.collect { case (None, item) => item }

  /** The category of `item` in `state`. */
  def categoryOf(state: AssignmentState, item: Int): Option[Int] = categoriesOf(state).lift(item).flatten

  /** The reason of `item` in `state`, empty without one. */
  def reasonOf(state: AssignmentState, item: Int): String = clean(state).reasons.lift(item).getOrElse("")

  /** Whether `item` may be assigned: always, or once it has a reason where the flow asks for reasons. */
  def canAssign(state: AssignmentState, item: Int): Boolean =
    !flow.reasons || clean(state).reasons.lift(item).exists(_.trim.nonEmpty)

  /** `state` with `item` assigned to `category` (or unassigned with `None`); unchanged where it may not be assigned. */
  def assign(state: AssignmentState, item: Int, category: Option[Int]): AssignmentState = {
    val current = clean(state)
    if !items.indices.contains(item) || !canAssign(current, item) || category.exists(!categories.indices.contains(_)) then current
    else current.copy(categoryByItem = current.categoryByItem.updated(item, category))
  }

  /** `state` with `reason` as the reason of `item`, where the flow asks for reasons. */
  def withReason(state: AssignmentState, item: Int, reason: String): AssignmentState = {
    val current = clean(state)
    if !flow.reasons || !items.indices.contains(item) then current else current.copy(reasons = current.reasons.updated(item, reason))
  }

  /** The first item not yet assigned, which a board offers next. */
  def nextItem(state: AssignmentState): Option[Int] = unassignedItems(state).headOption
}

object AssignmentInteraction {

  /** Each statement rated on the same categories, graded where `expected` is given. */
  def scale(elementId: ElementId, statements: Seq[WorkbookContent], categories: Seq[WorkbookContent],
      expected: Option[Seq[Int]]): AssignmentInteraction =
    AssignmentInteraction(elementId, None, statements.map(AssignmentItem(_)), categories, expected, layout = AssignmentLayout.Scale)

  /** Statements connected with categories by lines, graded on request. */
  def matching(elementId: ElementId, instruction: Option[LanguageMapContentId], items: Seq[WorkbookContent],
      categories: Seq[WorkbookContent], expected: Option[Seq[Int]]): AssignmentInteraction =
    AssignmentInteraction(elementId, instruction, items.map(AssignmentItem(_)), categories, expected)

  /** An ungraded survey: every statement rated on `scale`. */
  def likert(elementId: ElementId, instruction: Option[LanguageMapContentId], statements: Seq[LanguageMapContentId],
      scale: Seq[LanguageMapContentId]): AssignmentInteraction = {
    require(scale.size >= 2, "A scale needs at least two points")
    AssignmentInteraction(elementId, instruction, statements.map(id => AssignmentItem(WorkbookContent(id))),
      scale.map(WorkbookContent(_)), None, layout = AssignmentLayout.Scale)
  }

  /** Items placed on fields one after another, each judged at once; a wrong one shows its `wrongFeedback`. */
  def sortingImmediateFeedback(elementId: ElementId, fields: Seq[WorkbookContent], items: Seq[(WorkbookContent, Int, LanguageMapContentId)],
      openButtonLabel: LanguageMapContentId = InteractionEditorLabel.SortingEditor("Start")): AssignmentInteraction =
    AssignmentInteraction(elementId, None, items.map((content, _, wrong) => AssignmentItem(content, Some(wrong))), fields,
      Some(items.map(_._2)), AssignmentFlow(immediateFeedback = true), AssignmentLayout.Board(openButtonLabel))

  /** Items placed on fields, each with its expected field, where each item needs a reason before it is placed: judged at
    * once as in [[sortingImmediateFeedback]], or with `immediateFeedback` off all together on the learner's check.
    */
  def sortingWithReason(elementId: ElementId, fields: Seq[WorkbookContent], items: Seq[(AssignmentItem, Int)],
      immediateFeedback: Boolean = true,
      openButtonLabel: LanguageMapContentId = InteractionEditorLabel.SortingReasonEditor("Start")): AssignmentInteraction =
    AssignmentInteraction(elementId, None, items.map(_._1), fields, Some(items.map(_._2)),
      AssignmentFlow(immediateFeedback, reasons = true), AssignmentLayout.Board(openButtonLabel))

  val factory: SimpleWorkbookElementFactory[AssignmentInteraction] = new SimpleWorkbookElementFactory[AssignmentInteraction] {
    override protected val constructorFieldOrder = List("elementId", "instruction", "items", "categories", "expected", "flow", "layout")

    override def finishSerialization(base: WorkbookElementSerializable, e: AssignmentInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("instruction", e.instruction)
        .withElementAddedAs("items", e.items)
        .withElementAddedAs("categories", e.categories)
        .withElementAddedAs("expected", e.expected)
        .withElementAddedAs("flow", e.flow)
        .withElementAddedAs("layout", e.layout)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, AssignmentInteraction] =
      for {
        instruction <- e.getElementAs[Option[LanguageMapContentId]]("instruction")
        items <- e.getElementAs[Seq[AssignmentItem]]("items")
        categories <- e.getElementAs[Seq[WorkbookContent]]("categories")
        expected <- e.getElementAs[Option[Seq[Int]]]("expected")
        flow <- e.getElementAs[AssignmentFlow]("flow")
        layout <- e.getElementAs[AssignmentLayout]("layout")
      } yield AssignmentInteraction(e.elementId, instruction, items, categories, expected, flow, layout)
  }
}
