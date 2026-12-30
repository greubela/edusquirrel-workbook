package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{LabelSelection, PointerDrag}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentPreview
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentState}
import it.evadid.workbook.reports.GradingTexts
import it.evadid.workbook.sync.UpdateImportance.MINOR
import org.scalajs.dom

/** The fullscreen board of an assignment with the board layout: the categories as fields, the next item to place and
  * those still to come. Items are dragged with [[PointerDrag]], or the next one is placed by a click or a key on a
  * field; a placed item can be dragged on to another field. Where the flow asks for reasons, the next item is placed
  * once its reason is confirmed. With immediate feedback the grader judges each change and the wrong feedback of the
  * item just placed opens until dismissed; otherwise the learner checks once every item is placed, and the wrong
  * feedback of every wrong item is listed. Either way wrongly placed items are marked until moved, and a correct
  * answer shows the grader's feedback (the items' explanations) below the success banner.
  */
final case class AssignmentBoard(fullInfo: FullInfo, interaction: AssignmentInteraction) extends HtmlAppElement {
  private val stateVar = fullInfo.interactions.boundVar(interaction, MINOR)
  private val current: Signal[AssignmentState] = stateVar.signal
  private val grading = fullInfo.reporters.reportersFor(interaction).grading
  /** The items the grader judged wrong in the current answer, once it has judged it: after every change with immediate feedback, else on the check. */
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

  /** The next item where it may be placed now: its reason is confirmed where the flow asks for one. */
  private def activeItem(state: AssignmentState): Option[Int] = interaction.nextItem(state).filter(interaction.canAssign(state, _))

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
    val choosable = current.map(activeItem(_).nonEmpty).distinct
    // A click on a button in the field (an item's enlarge button) is the button's own.
    def choose(target: dom.EventTarget): Unit = target match {
      case element: dom.Element if element.closest("button") != null => ()
      case _ => activeItem(stateVar.now()).foreach(place(_, Some(field)))
    }
    div(cls := "sorting-field-card", dataAttr("field") := field.toString,
      cls("sorting-field-card--choosable") <-- choosable,
      tabIndex <-- choosable.map(if _ then 0 else -1),
      onClick --> (event => choose(event.target)),
      onKeyDown.filter(event => event.key == "Enter" || event.key == " ") --> { event =>
        event.preventDefault()
        choose(event.target)
      },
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
        }),
      Option.when(!interaction.flow.immediateFeedback)(button(typ := "button", cls := "sorting-exercise-fullscreen__check-button",
        child.text <-- text(WorkbookLabel.InteractionRow("Check")),
        disabled <-- next.map(_.nonEmpty),
        onClick --> (_ => grading.requestGrading())))),
    div(cls := s"sorting-fields sorting-fields--cols-$gridColumns", (0 until fieldCount).map(renderField)),
    // Once every item is placed, nothing is left to show here.
    div(cls := "sorting-source", hidden <-- next.map(_.isEmpty),
      div(cls := "sorting-source__label", child.text <-- text(InteractionEditorLabel.SortingEditor("CurrentTerm"))),
      child.maybe <-- waiting.map(_.map(renderReasonForm)),
      div(cls := "sorting-source__items",
        children <-- current.combineWith(next).map { (state, active) =>
          interaction.categoriesOf(state).zipWithIndex.collect { case (None, item) => item }.map(item => item -> active.contains(item))
        }.split(identity) { case ((item, isNext), _, _) =>
          val movable = current.map(activeItem(_).contains(item))
          chip(item, movable.map(canMove => if !isNext then "sorting-item--upcoming" else if canMove then "sorting-item--active" else "sorting-item--waiting-reason"), movable)
        })),
    Option.when(!interaction.flow.immediateFeedback)(ul(cls := "sorting-wrong-feedback",
      children <-- judged.map(_.fold(Nil)(interaction.wrongFeedback))
        .map(_.map(feedback => li(child.text <-- text(feedback)))))),
    div(cls := "sorting-success-banner",
      cls("is-visible") <-- grading.summary.map(_.status.passed),
      child.text <-- text(InteractionEditorLabel.SortingEditor("FeedbackSuccess")),
      children <-- grading.summary.map(_.entries.flatMap(GradingTexts.feedback)).combineWith(fullInfo.signals.texts)
        .map((feedback, texts) => feedback.map(entry => p(cls := "sorting-success-banner__feedback", entry.in(texts))))),
    div(cls := "sorting-error-popup",
      cls("is-visible") <-- feedbackShown.map(_.nonEmpty),
      div(cls := "sorting-error-popup__content",
        child.text <-- LabelSelection(feedbackShown, interaction.items.flatMap(_.wrongFeedback).distinct, text)(identity),
        button(typ := "button", cls := "sorting-error-popup__button",
          child.text <-- text(InteractionEditorLabel.SortingEditor("ErrorPopupOk")),
          onClick --> (_ => lastPlaced.set(None))))))

  /** The wrong feedback of the item placed last, once the grader marks it; only with immediate feedback. */
  private lazy val feedbackShown: Signal[Option[LanguageMapContentId]] =
    if !interaction.flow.immediateFeedback then Val(None) else lastPlaced.signal.combineWith(wrong).map((item, marked) => interaction.wrongFeedback(item.filter(marked).toSet).headOption).distinct
}
