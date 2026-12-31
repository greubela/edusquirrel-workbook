package it.evadid.homepage.webElements.workbookEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.vm.conversion.{LanguageProfile, ProgramView}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage, SnapLanguage}
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.core.datastructures.language.serialization.abstractions.LanguageMapEntry
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.authoring.{AuthoringField, TextKind, WorkbookDraft, WorkbookEditProblem, WorkbookEdits}
import it.evadid.homepage.webElements.workbookEditor.WorkbookEditorState.Labels

/** One control per kind of [[AuthoringField]], used for every element (and for the workbook's and sections' titles). */
final class FieldEditors(fullInfo: FullInfo, state: WorkbookEditorState) {

  private def textOf(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** A text input committing its value when it is left or Enter is pressed; it shows `value` while not focused. */
  def committedInput(current: Signal[String], commit: String => Unit, mods: Modifier[Input]*): Input = input(
    typ := "text", cls := "workbook-editor__input",
    value <-- current,
    onBlur.mapToValue --> commit,
    onKeyDown.filter(_.key == "Enter").mapToValue --> commit,
    mods)

  /** A text area writing each change at once (texts cannot be refused). */
  private def liveArea(current: Signal[String], write: String => Unit, mods: Modifier[TextArea]*): TextArea = textArea(
    cls := "workbook-editor__area",
    controlled(value <-- current, onInput.mapToValue --> write),
    mods)

  private def languageLine(language: Option[HumanLanguage], control: Element): Element = div(
    cls := "workbook-editor__translation",
    language.fold(span(cls := "workbook-editor__translation-all"))(human =>
      span(cls := "workbook-editor__translation-flag", title := human.name, LanguageSelectionLine.flag.get(human).map(_.element))),
    control)

  /** The editor of text `id`: its kind where several are allowed, then one area per language it is written in
    * ([[WorkbookDraft.textScopes]]). A language without its text is marked.
    */
  def text(draft: Signal[WorkbookDraft], id: LanguageMapContentId, kinds: Seq[TextKind]): Element = div(
    cls := "workbook-editor__text",
    div(cls := "workbook-editor__text-id", id.fullId,
      Option.when(kinds.size > 1)(select(
        cls := "workbook-editor__kind",
        kinds.map(kind => option(value := kind.toString, child.text <-- textOf(Labels(s"Kind-$kind")))),
        controlled(value <-- draft.map(_.textKind(id).toString), onChange.mapToValue --> (chosen =>
          state.change(WorkbookEdits.setTextKind(_, id, TextKind.valueOf(chosen)))))))),
    children <-- draft.map(current => current.textKind(id) -> current.textScopes(id)).distinct.map { (kind, scopes) =>
      scopes.map { scope =>
        val language = scope match {
          case LanguageScope.Only(human) => Some(human)
          case LanguageScope.AllLanguages => None
        }
        val current = draft.map(_.content(id, scope).map(_.asString))
        languageLine(language, liveArea(current.map(_.getOrElse("")), text =>
          state.change(written => WorkbookEdits.setText(written, id, scope, Some(kind.content(text, written.content(id, scope))))),
          rows := (if kind == TextKind.Plain then 1 else 4),
          cls("workbook-editor__area--missing") <-- current.map(_.forall(_.isEmpty)),
          placeholder <-- textOf(Labels("MissingTranslation"))))
      }
    })

  /** Code shown in a display: one area per programming language that the workbook offers or the code has. */
  def code(draft: Signal[WorkbookDraft], id: LanguageMapContentId): Element = div(
    cls := "workbook-editor__text",
    div(cls := "workbook-editor__text-id", id.fullId),
    children <-- draft.map { current =>
      val written = current.entries(id).map(_.content).collect { case code: LanguageMapContent.Code => code.programmingLanguage }
      (current.languages.availableProgrammingLanguages ++ written).distinct
    }.distinct.map(_.map { language =>
      val current = draft.map(_.entries(id).map(_.content).collectFirst { case code: LanguageMapContent.Code if code.programmingLanguage == language => code.code })
      div(cls := "workbook-editor__translation", span(cls := "workbook-editor__translation-flag", UiIcon.of(language).element),
        liveArea(current.map(_.getOrElse("")), text => state.change(WorkbookEdits.setCode(_, id, language, Option.when(text.nonEmpty)(text))),
          rows := 5, cls := "workbook-editor__area--code"))
    }))

  /** The control of `field`, which belongs to an element of `draft`. */
  def field(draft: Signal[WorkbookDraft], field: AuthoringField): Element = field match {
    case AuthoringField.Flag(_, current, set, warning) => label(cls := "workbook-editor__field workbook-editor__choice",
      // Controlled: a refused change shows the value kept.
      input(typ := "checkbox", controlled(checked <-- Val(current), onClick.mapToChecked --> (value => commitElement(set(value))))),
      span(cls := "workbook-editor__field-label", child.text <-- textOf(Labels.field(field))),
      Option.when(warning)(span(cls := "workbook-editor__warning", title <-- textOf(Labels.fieldWarning(field)),
        aria.label <-- textOf(Labels.fieldWarning(field)), UiIcon.Warning.element)))
    case AuthoringField.Note(_) => p(cls := "workbook-editor__note", child.text <-- textOf(Labels.field(field)))
    case AuthoringField.OptionalText(_, None, _, add, _) => div(cls := "workbook-editor__field",
      addButton(textOf(Labels.field(field)), () => commitWithTexts(add)))
    case AuthoringField.OptionalText(_, Some(id), kinds, _, remove) => div(cls := "workbook-editor__field",
      div(cls := "workbook-editor__field-head", span(cls := "workbook-editor__field-label", child.text <-- textOf(Labels.field(field))),
        iconButton(UiIcon.Close, "Remove", () => commitElement(remove))),
      text(draft, id, kinds))
    case _ => div(
      cls := "workbook-editor__field",
      span(cls := "workbook-editor__field-label", child.text <-- textOf(Labels.field(field))),
      field match {
        case AuthoringField.Text(_, id, kinds) => text(draft, id, kinds)
        case AuthoringField.Code(_, id) => code(draft, id)
        case AuthoringField.Flag(_, _, _, _) | AuthoringField.Note(_) | AuthoringField.OptionalText(_, _, _, _, _) => emptyNode
        case AuthoringField.Languages(_, chosen, offered, set) => div(cls := "workbook-editor__choices", offered.map(language =>
          label(cls := "workbook-editor__choice", input(typ := "checkbox", controlled(checked <-- Val(chosen.contains(language)),
            onClick.mapToChecked --> (on => commitElement(set(if on then (chosen :+ language).distinct else chosen.filterNot(_ == language)))))),
            UiIcon.of(language).element, LanguageProfile.displayName(language))))
        case AuthoringField.Program(_, None, _) => p(cls := "workbook-editor__note", child.text <-- textOf(Labels.fieldNotText(field)))
        case AuthoringField.Program(_, Some((language, text)), set) => program(language, text, set)
        case AuthoringField.Lines(_, None, _) => p(cls := "workbook-editor__note", child.text <-- textOf(Labels.fieldNotText(field)))
        case AuthoringField.Lines(_, Some(lines), set) => committedLines(lines, set)
        case AuthoringField.Parts(_, parts, add, remove, move) => partsList(draft, parts, add, remove, move)
      })
  }

  private def commitElement(set: => Either[WorkbookEditProblem, WorkbookElement]): Unit =
    state.edit(current => set.flatMap(WorkbookEdits.update(current, _)))

  /** Writes an element that comes with new texts (a part or text added with its placeholders). */
  private def commitWithTexts(add: WorkbookDraft => Either[WorkbookEditProblem, (WorkbookElement, Set[LanguageMapEntry])]): Unit =
    state.edit(current => add(current).flatMap((element, texts) => WorkbookEdits.update(current, element, texts)))

  /** "+ `caption`": the one look of adding a part or an optional text. */
  private def addButton(caption: Signal[String], action: () => Unit): Button = button(typ := "button", cls := "workbook-editor__button workbook-editor__button--add",
    span("+ ", child.text <-- caption), onClick --> (_ => action()))

  /** A button showing `icon`, named by the editor's label `caption`: the one look of the editor's actions on a row,
    * element or part (moving, removing, undoing).
    */
  def iconButton(icon: UiIcon, caption: String, action: () => Unit, enabled: Signal[Boolean] = Val(true)): Button = button(typ := "button",
    cls := "workbook-editor__button", disabled <-- enabled.map(!_), title <-- textOf(Labels(caption)), aria.label <-- textOf(Labels(caption)),
    icon.element, onClick --> (_ => action()))

  /** Lines written into the element when the area is left, like [[committedInput]]; blank lines are dropped. */
  private def committedLines(lines: Seq[String], set: Seq[String] => Either[WorkbookEditProblem, WorkbookElement]): TextArea =
    textArea(cls := "workbook-editor__area", rows := (lines.size + 1).max(3), spellCheck := false,
      value := lines.mkString("\n"),
      onBlur.mapToValue --> (text => commitElement(set(text.split("\n").toSeq))))

  /** Each part numbered, with its fields and buttons to move or remove it, then a button adding one. */
  private def partsList(draft: Signal[WorkbookDraft], parts: Seq[Seq[AuthoringField]],
      add: WorkbookDraft => Either[WorkbookEditProblem, (WorkbookElement, Set[LanguageMapEntry])],
      remove: Int => Either[WorkbookEditProblem, WorkbookElement], move: (Int, Int) => Either[WorkbookEditProblem, WorkbookElement]): Element =
    div(cls := "workbook-editor__parts",
      parts.zipWithIndex.map((fields, index) => div(cls := "workbook-editor__part",
        div(cls := "workbook-editor__actions",
          span(cls := "workbook-editor__part-number", s"${index + 1}."),
          iconButton(UiIcon.ArrowUp, "MoveUp", () => commitElement(move(index, -1))),
          iconButton(UiIcon.ArrowDown, "MoveDown", () => commitElement(move(index, 1))),
          iconButton(UiIcon.Close, "Remove", () => commitElement(remove(index)))),
        fields.map(field(draft, _)))),
      addButton(textOf(Labels("Add")), () => commitWithTexts(add)))

  /** A start program: its language and its text, written into the exercise when it is left; a program that cannot be
    * read keeps its text here and shows why.
    */
  private def program(language: ProgrammingLanguage, text: String, set: (ProgrammingLanguage, String) => Either[WorkbookEditProblem, WorkbookElement]): Element = {
    val chosen = Var(language)
    val written = Var(text)

    def commit(): Unit = commitElement(set(chosen.now(), written.now()))

    div(cls := "workbook-editor__program",
      select(cls := "workbook-editor__kind",
        AuthoringField.ExerciseLanguages.filter(LanguageProfile.view(_) == ProgramView.Text)
          .map(language => option(value := language.name, LanguageProfile.displayName(language))),
        controlled(value <-- chosen.signal.map(_.name), onChange.mapToValue --> (name =>
          AuthoringField.ExerciseLanguages.find(_.name == name).foreach { picked =>
            chosen.set(picked)
            commit()
          }))),
      textArea(cls := "workbook-editor__area workbook-editor__area--code", rows := 8, spellCheck := false,
        controlled(value <-- written.signal, onInput.mapToValue --> written.writer),
        onBlur --> (_ => commit())))
  }
}
