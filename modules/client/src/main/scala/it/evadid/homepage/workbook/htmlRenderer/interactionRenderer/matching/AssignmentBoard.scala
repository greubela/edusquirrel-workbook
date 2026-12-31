package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{LabelSelection, PointerDrag}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.workbook.htmlRenderer.AnswerBinding
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentPreview
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentState}
import org.scalajs.dom

/** The fullscreen board of an assignment with the board layout, an editor of its answer opened beside the task's
  * checks, hints and history ([[it.evadid.homepage.workbook.htmlRenderer.workbookEditors.TaskEditorShell]]): the
  * categories as fields, the next item to place and those still to come. Items are dragged with [[PointerDrag]], or the
  * next one is placed by a click or a key on a field; a placed item can be dragged on to another field. Where the flow
  * asks for reasons, the next item is placed once its reason is confirmed. The items the last check found wrong are
  * marked until moved ([[AnswerBinding.wrongParts]]): with immediate feedback every change is checked and the wrong
  * feedback of the item just placed opens until dismissed; otherwise the learner checks in the side panel once every
  * item is placed, and the wrong feedback of every wrong item is listed.
  */
final case class AssignmentBoard(fullInfo: FullInfo, interaction: AssignmentInteraction,
    binding: AnswerBinding[AssignmentState]) extends Editor[AssignmentState] {
  override val answer: Var[AssignmentState] = binding.answer
  private val current: Signal[AssignmentState] = answer.signal
  private val wrong: Signal[Set[Int]] = binding.wrongParts
  private val drag = PointerDrag[Int]()
  /** The item placed last, whose wrong feedback opens when the check marks it. */
  private val lastPlaced = Var(Option.empty[Int])
  private val reasonDraft = Var("")

  private def text(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** The next item where it may be placed now: its reason is confirmed where the flow asks for one. */
  private def activeItem(state: AssignmentState): Option[Int] = interaction.nextItem(state).filter(interaction.canAssign(state, _))

  /** Places `item` on `field`: the next item once it may be assigned, or an item already placed. */
  private def place(item: Int, field: Option[Int]): Unit = {
    val state = answer.now()
    if interaction.categoryOf(state, item).nonEmpty || interaction.nextItem(state).contains(item) then {
      answer.update(interaction.assign(_, item, field))
      lastPlaced.set(field.map(_ => item))
    }
  }

  private def renderField(field: Int): Element = {
    val choosable = current.map(activeItem(_).nonEmpty).distinct
    // A click on a button in the field (an item's enlarge button) is the button's own.
    def choose(target: dom.EventTarget): Unit = target match {
      case element: dom.Element if element.closest("button") != null => ()
      case _ => activeItem(answer.now()).foreach(place(_, Some(field)))
    }
    AssignmentBoard.field(fullInfo, interaction, field, current, wrong, item => drag.source(item, Val(true)),
      dataAttr("field") := field.toString,
      cls("sorting-field-card--choosable") <-- choosable,
      tabIndex <-- choosable.map(if _ then 0 else -1),
      onClick --> (event => choose(event.target)),
      onKeyDown.filter(event => event.key == "Enter" || event.key == " ") --> { event =>
        event.preventDefault()
        choose(event.target)
      },
      cls("sorting-field-card--target") <-- drag.pointer.map(_.flatMap((x, y) => PointerDrag.under(x, y, "[data-field]"))
        .exists(_.getAttribute("data-field") == field.toString)))
  }

  private def renderReasonForm(item: Int): Element = div(cls := "sorting-reason-form",
    interaction.items(item).reasonPrompt.map(prompt => div(cls := "sorting-reason-form__prompt", child.text <-- text(prompt))),
    textArea(cls := "sorting-reason-form__input", controlled(value <-- reasonDraft.signal, onInput.mapToValue --> reasonDraft)),
    button(typ := "button", cls := "sorting-reason-form__confirm-button",
      child.text <-- text(InteractionEditorLabel.SortingReasonEditor("Confirm")),
      disabled <-- reasonDraft.signal.map(_.trim.isEmpty),
      onClick --> (_ => answer.update(interaction.withReason(_, item, reasonDraft.now())))))

  /** The next item, waiting for its reason where the flow asks for one, and the items still to come. */
  private val next: Signal[Option[Int]] = current.map(interaction.nextItem).distinct
  private val waiting: Signal[Option[Int]] = current.combineWith(next).map((state, item) => item.filterNot(interaction.canAssign(state, _))).distinct

  override def getDomElement(): Element = div(cls := "sorting-exercise-fullscreen",
    cls("sorting-reason-exercise-fullscreen") := interaction.flow.reasons,
    drag.documentBindings { (item, event) =>
      PointerDrag.under(event.clientX, event.clientY, "[data-field]").flatMap(_.getAttribute("data-field").toIntOption).foreach(field =>
        place(item, Some(field)))
    },
    waiting --> (item => reasonDraft.set(item.map(interaction.reasonOf(answer.now(), _)).getOrElse(""))),
    AssignmentBoard.fields(interaction, renderField),
    // Once every item is placed, nothing is left to show here.
    div(cls := "sorting-source", hidden <-- next.map(_.isEmpty),
      div(cls := "sorting-source__label", child.text <-- text(InteractionEditorLabel.SortingEditor("CurrentTerm"))),
      child.maybe <-- waiting.map(_.map(renderReasonForm)),
      div(cls := "sorting-source__items",
        children <-- current.combineWith(next).map { (state, active) =>
          interaction.categoriesOf(state).zipWithIndex.collect { case (None, item) => item }.map(item => item -> active.contains(item))
        }.split(identity) { case ((item, isNext), _, _) =>
          val movable = current.map(activeItem(_).contains(item))
          AssignmentBoard.chip(fullInfo, interaction, item, movable.map(canMove =>
            if !isNext then "sorting-item--upcoming" else if canMove then "sorting-item--active" else "sorting-item--waiting-reason"),
            drag.source(item, movable))
        })),
    Option.when(!interaction.flow.immediateFeedback)(ul(cls := "sorting-wrong-feedback",
      children <-- wrong.map(interaction.wrongFeedback).map(_.map(feedback => li(child.text <-- text(feedback)))))),
    div(cls := "sorting-error-popup",
      cls("is-visible") <-- feedbackShown.map(_.nonEmpty),
      div(cls := "sorting-error-popup__content",
        child.text <-- LabelSelection(feedbackShown, interaction.items.flatMap(_.wrongFeedback).distinct, text)(identity),
        button(typ := "button", cls := "sorting-error-popup__button",
          child.text <-- text(InteractionEditorLabel.SortingEditor("ErrorPopupOk")),
          onClick --> (_ => lastPlaced.set(None))))))

  /** The wrong feedback of the item placed last, once the check marks it; only with immediate feedback. */
  private lazy val feedbackShown: Signal[Option[LanguageMapContentId]] =
    if !interaction.flow.immediateFeedback then Val(None) else lastPlaced.signal.combineWith(wrong).map((item, marked) => interaction.wrongFeedback(item.filter(marked).toSet).headOption).distinct
}

object AssignmentBoard {
  /** The fields of `interaction`'s board in their grid, each category's built by `field`. */
  private def fields(interaction: AssignmentInteraction, field: Int => Element): Element =
    div(cls := s"sorting-fields sorting-fields--cols-${AssignmentBoardLayout.resolvedColumns(interaction.categories.size)}",
      interaction.categories.indices.map(field))

  /** The field of category `field` with the items `answer` places on it, those in `wrong` marked; `itemModifier` binds
    * each item, `modifiers` the field (the board's dragging and choosing).
    */
  private def field(fullInfo: FullInfo, interaction: AssignmentInteraction, field: Int, answer: Signal[AssignmentState],
      wrong: Signal[Set[Int]], itemModifier: Int => Modifier[HtmlElement], modifiers: Modifier[HtmlElement]*): Element = {
    val title = WorkbookContentPreview(fullInfo, interaction.categories(field))
    div(cls := "sorting-field-card", modifiers,
      title.withEnlarge(div(cls := "sorting-field-card__title", title.content)),
      div(cls := "sorting-field-card__drop",
        children <-- answer.map(interaction.categoriesOf).map(_.zipWithIndex.collect { case (Some(`field`), item) => item })
          .split(identity)((item, _, _) =>
            chip(fullInfo, interaction, item, wrong.map(marked => if marked(item) then "sorting-item--wrong" else ""), itemModifier(item)))))
  }

  /** Item `item` of `interaction`, styled by `extraClass`. */
  private def chip(fullInfo: FullInfo, interaction: AssignmentInteraction, item: Int, extraClass: Signal[String],
      modifier: Modifier[HtmlElement]): Element = {
    val view = WorkbookContentPreview(fullInfo, interaction.items(item).content)
    view.withEnlarge(div(cls := "sorting-item", cls <-- extraClass, modifier, view.content))
  }
}
