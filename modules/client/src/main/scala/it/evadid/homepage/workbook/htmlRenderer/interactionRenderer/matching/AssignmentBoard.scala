package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{LabelSelection, PointerDrag}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentPreview
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentState}
import it.evadid.workbook.sync.UpdateImportance.MINOR

/** The fullscreen board of an assignment with the board layout: the categories as fields, the next item to place and
  * those still to come. Items are dragged with [[PointerDrag]]; a placed item can be dragged on to another field.
  * Where the flow asks for reasons, the next item is placed once its reason is confirmed. The grader judges each
  * change (immediate feedback): wrongly placed items are marked and stay until moved, and the wrong feedback of the
  * item just placed opens until dismissed.
  */
final case class AssignmentBoard(fullInfo: FullInfo, interaction: AssignmentInteraction) extends HtmlAppElement {
  private val stateVar = fullInfo.interactions.boundVar(interaction, MINOR)
  private val current: Signal[AssignmentState] = stateVar.signal
  private val grading = fullInfo.reporters.reportersFor(interaction).grading
  /** The items the grader judged wrong in the current answer, once it has judged it (the board grades every change). */
  private val judged: Signal[Option[Set[Int]]] = grading.summary.combineWith(current).map((summary, state) =>
    Option.when(summary.entries.exists(_.executed))(interaction.wrongParts(state))).distinct
  private val wrong: Signal[Set[Int]] = judged.map(_.getOrElse(Set.empty))
  private val fieldCount = interaction.categories.size
  private val gridColumns = AssignmentBoardLayout.resolvedColumns(fieldCount)
  private val drag = PointerDrag[Int]()
  /** The item placed last, whose wrong feedback opens when the grader marks it. */
  private val lastPlaced = Var(Option.empty[Int])
  private val reasonDraft = Var("")

  private def text(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** Places `item` on `field`: the next item once it may be assigned, or an item already placed. */
  private def place(item: Int, field: Option[Int]): Unit = {
    val state = stateVar.now()
    if interaction.categoryOf(state, item).nonEmpty || interaction.nextItem(state).contains(item) then {
      stateVar.update(interaction.assign(_, item, field))
      lastPlaced.set(field.map(_ => item))
    }
  }

  private def chip(item: Int, extraClass: Signal[String], movable: Signal[Boolean]): Element = {
    val view = WorkbookContentPreview(fullInfo, interaction.items(item).content)
    view.withEnlarge(div(cls := "sorting-item", cls <-- extraClass,
      drag.source(item, movable),
      view.content))
  }

  private def renderField(field: Int): Element = {
    val title = WorkbookContentPreview(fullInfo, interaction.categories(field))
    div(cls := "sorting-field-card", dataAttr("field") := field.toString,
      cls("sorting-field-card--full-width") := AssignmentBoardLayout.isFullWidthField(field, fieldCount),
      cls("sorting-field-card--target") <-- drag.pointer.map(_.flatMap((x, y) => PointerDrag.under(x, y, "[data-field]"))
        .exists(_.getAttribute("data-field") == field.toString)),
      title.withEnlarge(div(cls := "sorting-field-card__title", title.content)),
      div(cls := "sorting-field-card__drop",
        children <-- current.map(interaction.categoriesOf).map(_.zipWithIndex.collect { case (Some(`field`), item) => item })
          .split(identity)((item, _, _) =>
            chip(item, judged.map {
              case Some(marked) => if marked(item) then "sorting-item--wrong" else "sorting-item--correct"
              case None => ""
            }, Val(true)))))
  }

  private def renderReasonForm(item: Int): Element = div(cls := "sorting-reason-form",
    interaction.items(item).reasonPrompt.map(prompt => div(cls := "sorting-reason-form__prompt", child.text <-- text(prompt))),
    textArea(cls := "sorting-reason-form__input", controlled(value <-- reasonDraft.signal, onInput.mapToValue --> reasonDraft)),
    button(typ := "button", cls := "sorting-reason-form__confirm-button",
      child.text <-- text(InteractionEditorLabel.SortingReasonEditor("Confirm")),
      disabled <-- reasonDraft.signal.map(_.trim.isEmpty),
      onClick --> (_ => stateVar.update(interaction.withReason(_, item, reasonDraft.now())))))

  /** The next item, waiting for its reason where the flow asks for one, and the items still to come. */
  private val next: Signal[Option[Int]] = current.map(interaction.nextItem).distinct
  private val waiting: Signal[Option[Int]] = current.combineWith(next).map((state, item) => item.filterNot(interaction.canAssign(state, _))).distinct

  override def getDomElement(): Element = div(cls := "sorting-exercise-fullscreen",
    cls("sorting-reason-exercise-fullscreen") := interaction.flow.reasons,
    drag.documentBindings { (item, event) =>
      PointerDrag.under(event.clientX, event.clientY, "[data-field]").flatMap(_.getAttribute("data-field").toIntOption).foreach(field =>
        place(item, Some(field)))
    },
    waiting --> (item => reasonDraft.set(item.map(interaction.reasonOf(stateVar.now(), _)).getOrElse(""))),
    div(cls := "sorting-exercise-fullscreen__toolbar",
      button(typ := "button", cls := "sorting-exercise-fullscreen__reset-button",
        child.text <-- text(InteractionEditorLabel.SortingEditor("ResetExercise")),
        onClick --> { _ =>
          stateVar.set(interaction.defaultValue)
          lastPlaced.set(None)
        })),
    div(cls := s"sorting-fields sorting-fields--cols-$gridColumns", (0 until fieldCount).map(renderField)),
    div(cls := "sorting-source",
      div(cls := "sorting-source__label", child.text <-- text(InteractionEditorLabel.SortingEditor("CurrentTerm"))),
      child.maybe <-- waiting.map(_.map(renderReasonForm)),
      div(cls := "sorting-source__items",
        children <-- current.combineWith(next).map { (state, active) =>
          interaction.categoriesOf(state).zipWithIndex.collect { case (None, item) => item }.map(item => item -> active.contains(item))
        }.split(identity) { case ((item, isNext), _, _) =>
          val movable = current.map(state => isNext && interaction.canAssign(state, item))
          chip(item, movable.map(canMove => if !isNext then "sorting-item--upcoming" else if canMove then "sorting-item--active" else "sorting-item--waiting-reason"), movable)
        })),
    div(cls := "sorting-success-banner",
      cls("is-visible") <-- grading.summary.map(_.status.isCorrect),
      child.text <-- text(InteractionEditorLabel.SortingEditor("FeedbackSuccess"))),
    div(cls := "sorting-error-popup",
      cls("is-visible") <-- feedbackShown.map(_.nonEmpty),
      div(cls := "sorting-error-popup__content",
        child.text <-- LabelSelection(feedbackShown, interaction.items.flatMap(_.wrongFeedback).distinct, text)(identity),
        button(typ := "button", cls := "sorting-error-popup__button",
          child.text <-- text(InteractionEditorLabel.SortingEditor("ErrorPopupOk")),
          onClick --> (_ => lastPlaced.set(None))))))

  /** The wrong feedback of the item placed last, once the grader marks it. */
  private lazy val feedbackShown: Signal[Option[LanguageMapContentId]] =
    lastPlaced.signal.combineWith(wrong).map((item, marked) => item.filter(marked).flatMap(interaction.items(_).wrongFeedback)).distinct
}
