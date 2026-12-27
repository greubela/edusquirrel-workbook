package it.evadid.homepage.webElements.workbookEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.workbookEditor.WorkbookEditorState.Labels
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.structureRenderer.HtmlExerciseContainerRenderer
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.authoring.{AuthoringField, InsertionSlot, WorkbookEdits, WorkbookStructure}
import it.evadid.workbook.elements.structure.{ExerciseContainer, WorkbookSection}
import it.evadid.workbook.serialization.WorkbookElementFactory

/** The tab "Section": on the left the settings of the selected element (or of the section), on the right the section
  * as the workbook renders it, with "add" fields between its elements and, in the selected box, between the box's.
  * The preview renders the page's loaded workbook, which the editor keeps equal to the draft's.
  */
final class SectionEditorView(fullInfo: FullInfo, state: WorkbookEditorState, fields: FieldEditors) {
  private def textOf(key: String): Signal[String] = fullInfo.signals.textSignal(Labels(key))

  private def textOf(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  // ---- settings column

  private def actionButton(icon: UiIcon, caption: String, action: () => Unit): Button = button(typ := "button",
    cls := "workbook-editor__button", title <-- textOf(caption), aria.label <-- textOf(caption), icon.element, onClick --> (_ => action()))

  private def inspector(element: WorkbookElement, isSection: Boolean): Element = div(
    cls := "workbook-editor__inspector-content",
    h3(child.text <-- textOf(if isSection then "SectionSettings" else "ElementSettings")),
    div(cls := "workbook-editor__type", WorkbookElementFactory.persistedTypeOf(element)),
    // A section's id names it in the workbook's settings; an element's is mostly generated and stays folded away.
    if isSection then idField(element) else emptyNode,
    // Built once per element: a text's change must not rebuild the area being typed in.
    AuthoringField.of(element, state.history.now().present) match {
      case Seq() => Seq(p(cls := "workbook-editor__note", child.text <-- textOf("NoSettings")))
      case settings => settings.map(fields.field(state.draft, _))
    },
    Option.when(!isSection)(div(cls := "workbook-editor__actions",
      actionButton(UiIcon.ArrowUp, "MoveUp", () => state.edit(WorkbookEdits.move(_, element.elementId, -1))),
      actionButton(UiIcon.ArrowDown, "MoveDown", () => state.edit(WorkbookEdits.move(_, element.elementId, 1))),
      button(typ := "button", cls := "workbook-editor__button workbook-editor__button--danger", child.text <-- textOf("Remove"),
        onClick --> (_ => state.remove(element.elementId))))),
    Option.when(!isSection)(htmlTag("details")(cls := "workbook-editor__id",
      htmlTag("summary")(span(child.text <-- textOf("ElementId")), " ", code(element.elementId.text)),
      idField(element))),
    Option.when(!isSection)(p(cls := "workbook-editor__note", child.text <-- textOf("SelectionHint")))
  )

  private def idField(element: WorkbookElement): Element = div(cls := "workbook-editor__field",
    span(cls := "workbook-editor__field-label", child.text <-- textOf("ElementId")),
    fields.committedInput(Val(element.elementId.text), state.rename(element.elementId, _), cls := "workbook-editor__input--code"))

  /** The selected element, else the section, with whether it is the section. */
  private val inspected: Signal[Option[(WorkbookElement, Boolean)]] =
    state.draft.combineWith(state.section, state.selection.signal).map { (current, section, selected) =>
      selected.flatMap(id => WorkbookStructure.find(current.workbook, id)).map(_._1 -> false)
        .orElse(section.map(_ -> true))
    }.distinct

  // ---- preview

  private def addField(slot: InsertionSlot, small: Boolean): Element = button(
    typ := "button", cls := "workbook-editor__add", cls("workbook-editor__add--small") := small,
    if small then "+" else span("+ ", child.text <-- textOf("Add")), aria.label <-- textOf("Add"),
    onClick --> (_ => state.dialog.set(Some(slot))))

  /** `rendered` made selectable: a click selects `element` (the innermost one under the pointer). */
  private def selectable(element: WorkbookElement, rendered: Element): Element = div(
    cls := "workbook-editor__element",
    cls("workbook-editor__element--selected") <-- state.selection.signal.map(_.contains(element.elementId)),
    onClick --> { event =>
      event.stopPropagation()
      state.selection.set(Some(element.elementId))
    },
    rendered)

  /** Children with "add" fields before, between and after them, for `parent`. */
  private def withAddFields(parent: WorkbookElement, children: Seq[Element], small: Boolean): Seq[Element] =
    children.zipWithIndex.flatMap((child, index) => Seq(addField(InsertionSlot(parent.elementId, index), small), child)) :+
      addField(InsertionSlot(parent.elementId, children.size), small)

  /** A box's children, framed: selectable, with small "add" fields while the box is selected. */
  private def boxFrame(box: ExerciseContainer, boxSelected: Boolean): HtmlExerciseContainerRenderer.ChildFrame = rendered => {
    val framed = rendered.map((child, element) => selectable(child, element))
    if boxSelected then withAddFields(box, framed, small = true) else framed
  }

  private def render(element: WorkbookElement, selected: Option[ElementId]): Element = element match {
    case box: ExerciseContainer =>
      val inBox = selected.exists(id => id == box.elementId || box.allChildrenFullSubtree.exists(_.elementId == id))
      HtmlExerciseContainerRenderer.renderFramed(fullInfo, box, boxFrame(box, inBox))
    case other => HtmlRenderFactory.render(fullInfo, other).getDomElement()
  }

  /** The loaded workbook's section with the chosen id: the preview's elements must be the page's (their answers are
    * bound to it), so it waits for the draft's workbook to be loaded.
    */
  private val previewed: Signal[Option[WorkbookSection]] =
    fullInfo.signals.workbook.combineWith(state.section.map(_.map(_.elementId))).map((loaded, chosen) =>
      loaded.flatMap(info => chosen.flatMap(id => info.loadedWorkbook.sections.find(_.elementId == id))))

  /** Whether the selection lies in a box, which then shows its "add" fields; changes only then re-render the section. */
  private val selectedBox: Signal[Option[ElementId]] = previewed.combineWith(state.selection.signal).map((section, selected) =>
    section.flatMap(s => selected.flatMap(id => s.sectionContent.collectFirst {
      case box: ExerciseContainer if box.elementId == id || box.allChildrenFullSubtree.exists(_.elementId == id) => box.elementId
    }))).distinct

  private val preview: Element = div(
    cls := "workbook-editor__preview workbook-body",
    onClick --> (_ => state.selection.set(None)),
    children <-- previewed.distinct.combineWith(selectedBox).map {
      case (Some(section), box) =>
        val number = fullInfo.signals.workbook.now().flatMap(_.loadedWorkbook.sectionNumbers.get(section.elementId)).getOrElse(0)
        Seq(div(cls := "workbook-editor__section-head",
          span(cls := "workbook-editor__section-number", child.text <-- textOf("Section").map(caption => s"$caption $number")),
          h2(child.text <-- textOf(section.metadata.sectionTitle)))) ++
          withAddFields(section, section.sectionContent.map(element => selectable(element, render(element, box))), small = false)
      case (None, _) => Seq(p(cls := "workbook-editor__note", child.text <-- textOf("NoSection")))
    })

  val element: Element = div(
    cls := "workbook-editor__split",
    div(cls := "workbook-editor__inspector",
      child <-- inspected.map(_.fold(emptyNode: Node)((element, isSection) => inspector(element, isSection)))),
    preview)
}
