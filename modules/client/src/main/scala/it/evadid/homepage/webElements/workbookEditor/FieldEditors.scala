package it.evadid.homepage.webElements.workbookEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.vm.conversion.{LanguageProfile, ProgramView}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage, SnapLanguage}
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.authoring.{AuthoringField, TextKind, WorkbookDraft, WorkbookEdits}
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

  /** The editor of text `id`: its kind where several are allowed, then one area per workbook language (one for all for
    * an image). A language without its text is marked.
    */
  def text(draft: Signal[WorkbookDraft], id: LanguageMapContentId, kinds: Seq[TextKind]): Element = div(
    cls := "workbook-editor__text",
    div(cls := "workbook-editor__text-id", id.fullId,
      Option.when(kinds.size > 1)(select(
        cls := "workbook-editor__kind",
        kinds.map(kind => option(value := kind.toString, child.text <-- textOf(Labels(s"Kind-$kind")))),
        controlled(value <-- draft.map(_.textKind(id).toString), onChange.mapToValue --> (chosen =>
          state.change(WorkbookEdits.setTextKind(_, id, TextKind.valueOf(chosen)))))))),
    children <-- draft.map(current => current.textKind(id) -> current.languages.availableHumanLanguages).distinct.map { (kind, languages) =>
      val scopes: Seq[(Option[HumanLanguage], LanguageScope[HumanLanguage])] =
        if kind.universal then Seq(None -> LanguageScope.AllLanguages) else languages.map(language => Some(language) -> LanguageScope.Only(language))
      scopes.map { (language, scope) =>
        val current = draft.map(_.content(id, scope).map(_.asString))
        languageLine(language, liveArea(current.map(_.getOrElse("")), text =>
          state.change(WorkbookEdits.setText(_, id, scope, Some(kind.content(text)))),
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
    case AuthoringField.Flag(_, current, set) => label(cls := "workbook-editor__field workbook-editor__choice",
      input(typ := "checkbox", checked := current,
        onChange.mapToChecked --> (value => state.edit(d => set(value).flatMap(WorkbookEdits.update(d, _))))),
      span(cls := "workbook-editor__field-label", child.text <-- textOf(Labels.field(field))))
    case _ => div(
      cls := "workbook-editor__field",
      span(cls := "workbook-editor__field-label", child.text <-- textOf(Labels.field(field))),
      field match {
        case AuthoringField.Text(_, id, kinds) => text(draft, id, kinds)
        case AuthoringField.Code(_, id) => code(draft, id)
        case AuthoringField.Flag(_, _, _) => emptyNode
        case AuthoringField.Languages(_, chosen, offered, set) => div(cls := "workbook-editor__choices", offered.map(language =>
          label(cls := "workbook-editor__choice", input(typ := "checkbox", checked := chosen.contains(language),
            onChange.mapToChecked --> (on => state.edit(d => set(if on then (chosen :+ language).distinct else chosen.filterNot(_ == language))
              .flatMap(WorkbookEdits.update(d, _))))), UiIcon.of(language).element, LanguageProfile.displayName(language))))
        case AuthoringField.Program(_, None, _) => p(cls := "workbook-editor__note", child.text <-- textOf(Labels("ProgramNotText")))
        case AuthoringField.Program(_, Some((language, text)), set) => program(language, text, set)
      })
  }

  /** A start program: its language and its text, written into the exercise when it is left; a program that cannot be
    * read keeps its text here and shows why.
    */
  private def program(language: ProgrammingLanguage, text: String, set: (ProgrammingLanguage, String) => Either[String, WorkbookElement]): Element = {
    val chosen = Var(language)
    val written = Var(text)

    def commit(): Unit = state.edit(current => set(chosen.now(), written.now()).flatMap(WorkbookEdits.update(current, _)))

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
