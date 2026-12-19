package it.evadid.homepage.webElements.workbookEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, UiIcon}
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingLanguageTab
import it.evadid.homepage.webElements.workbookEditor.WorkbookEditorState.{Labels, Tab}
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.workbook.authoring.{AuthoringField, TextKind, WorkbookDraft, WorkbookEdits}

/** The workbook editor (`homepage/editor/workbook`, design in the project's `workbook-editor/design.md`): a page bar,
  * the tabs "Workbook" (settings of the whole workbook) and "Section" (the chosen section's content), and the section
  * choice beside the tabs, shared by both.
  */
final class WorkbookEditorPage(fullInfo: FullInfo) extends HtmlAppElement {
  private val state = new WorkbookEditorState(fullInfo)
  private val fields = new FieldEditors(fullInfo, state)
  private val sectionView = new SectionEditorView(fullInfo, state, fields)
  private val draft = state.draft

  private def textOf(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  private def textOf(key: String): Signal[String] = textOf(Labels(key))

  private def iconButton(icon: UiIcon, caption: String, enabled: Signal[Boolean], action: () => Unit): Button = button(
    typ := "button", cls := "workbook-editor__button", disabled <-- enabled.map(!_), title <-- textOf(caption),
    aria.label <-- textOf(caption), icon.element, onClick --> (_ => action()))

  private def textButton(caption: String, action: () => Unit, mods: Modifier[Button]*): Button = button(
    typ := "button", cls := "workbook-editor__button", child.text <-- textOf(caption), onClick --> (_ => action()), mods)

  // ---- page bar

  private val upload = LaminarRenderHelper(fullInfo).fileUploadInput(fullInfo.loggerSystemInfo.contentControlLogger,
    ".zip,.json,application/zip,application/json", multiple = false, files => files.headOption.foreach(state.open))

  private val bar = div(
    cls := "workbook-editor__bar",
    span(cls := "workbook-editor__name", child.text <-- textOf("Title")),
    span(cls := "workbook-editor__workbook", child.text <-- draft.map(_.workbook.metadata.workbookTitle).flatMapSwitch(textOf),
      " · ", code(child.text <-- draft.map(_.workbook.elementId))),
    span(cls := "workbook-editor__spacer"),
    iconButton(UiIcon.HistoryBack, "Undo", state.history.signal.map(_.canUndo), () => state.undo()),
    iconButton(UiIcon.HistoryForward, "Redo", state.history.signal.map(_.canRedo), () => state.redo()),
    textButton("New", () => state.startNew()),
    upload,
    button(typ := "button", cls := "workbook-editor__button", UiIcon.Upload.element, span(child.text <-- textOf("Open")),
      onClick --> (_ => upload.ref.click())),
    select(cls := "workbook-editor__copy",
      option(value := "", child.text <-- textOf("OpenCopy")),
      state.catalogue.map(entry => option(value := entry.id, child.text <-- textOf(LanguageMapContentId(entry.titleKey)))),
      controlled(value <-- Val(""), onChange.mapToValue --> (id => state.catalogue.find(_.id == id).foreach(state.openCopy)))),
    button(typ := "button", cls := "workbook-editor__button workbook-editor__button--primary", UiIcon.Download.element,
      span(child.text <-- textOf("Download")), onClick --> (_ => state.download())),
    LanguageSelectionLine(fullInfo).getDomElement()
  )

  private val problem = child.maybe <-- state.problem.signal.map(_.map(reason => div(cls := "workbook-editor__problem", role := "alert",
    UiIcon.Warning.element, span(reason), button(typ := "button", cls := "workbook-editor__button", UiIcon.Close.element,
      aria.label <-- textOf("Dismiss"), onClick --> (_ => state.problem.set(None))))))

  // ---- tabs and the section choice

  private case class EditorTab(tab: Tab, icon: UiIcon) extends HtmlTabElement[Unit] {
    override def tabKey: String = tab.toString

    override def caption(context: Unit): Signal[String] = textOf(s"Tab-$tab")

    override def content(context: Unit): HtmlAppElement = HtmlAppElement(tab match {
      case Tab.Workbook => settings
      case Tab.Section => sectionView.element
    })
  }

  private val editorTabs = Seq(EditorTab(Tab.Workbook, UiIcon.Settings), EditorTab(Tab.Section, UiIcon.Task))

  private val tabbed = new HtmlTabbedElement[Unit, EditorTab](Val(editorTabs), (),
    state.tab.signal.map(current => editorTabs.find(_.tab == current)), chosen => state.tab.set(chosen.tab), textOf("Tabs"))

  private val sectionChoice = div(
    cls := "workbook-editor__sections",
    span(child.text <-- textOf("Section")),
    children <-- draft.combineWith(state.section.map(_.map(_.elementId))).map { (current, chosen) =>
      current.workbook.sections.zipWithIndex.map { (section, index) =>
        button(typ := "button", cls := "workbook-editor__chip", cls("workbook-editor__chip--chosen") := chosen.contains(section.elementId),
          aria.pressed := chosen.contains(section.elementId).toString, s"$index ",
          child.text <-- textOf(section.metadata.sectionTitle), onClick --> (_ => state.chooseSection(section.elementId)))
      }
    },
    button(typ := "button", cls := "workbook-editor__chip workbook-editor__chip--add", "+", title <-- textOf("AddSection"),
      aria.label <-- textOf("AddSection"), onClick --> (_ => state.addSection())))

  // ---- tab "Workbook"

  private def row(caption: String, control: Modifier[HtmlElement]*): Element =
    div(cls := "workbook-editor__row", span(cls := "workbook-editor__row-label", child.text <-- textOf(caption)), div(control))

  private def humanChoice(current: WorkbookDraft, language: HumanLanguage): Element = {
    val config = current.languages
    val chosen = config.availableHumanLanguages.contains(language)
    button(typ := "button", cls := "workbook-editor__chip", cls("workbook-editor__chip--chosen") := chosen,
      aria.pressed := chosen.toString, title := language.name, LanguageSelectionLine.flag.get(language).map(_.element),
      Option.when(config.defaultHumanLanguage.contains(language))(span(cls := "workbook-editor__default", child.text <-- textOf("Default"))),
      onClick --> (_ => state.edit(d => {
        val human = d.languages.availableHumanLanguages
        // A chosen language becomes the default on a second click; a chosen default is removed.
        if !human.contains(language) then WorkbookEdits.setLanguages(d, human :+ language, d.languages.defaultHumanLanguage,
          d.languages.availableProgrammingLanguages, d.languages.defaultProgrammingLanguage)
        else if !d.languages.defaultHumanLanguage.contains(language) then WorkbookEdits.setLanguages(d, human, Some(language),
          d.languages.availableProgrammingLanguages, d.languages.defaultProgrammingLanguage)
        else WorkbookEdits.setLanguages(d, human.filterNot(_ == language), None, d.languages.availableProgrammingLanguages,
          d.languages.defaultProgrammingLanguage)
      })))
  }

  private def programmingChoice(current: WorkbookDraft, language: ProgrammingLanguage): Element = {
    val config = current.languages
    val chosen = config.availableProgrammingLanguages.contains(language)
    button(typ := "button", cls := "workbook-editor__chip", cls("workbook-editor__chip--chosen") := chosen,
      aria.pressed := chosen.toString, ProgrammingLanguageTab.icon(language).element, ProgrammingLanguageTab.name(language),
      Option.when(config.defaultProgrammingLanguage.contains(language))(span(cls := "workbook-editor__default", child.text <-- textOf("Default"))),
      onClick --> (_ => state.edit(d => {
        val programming = d.languages.availableProgrammingLanguages
        if !programming.contains(language) then WorkbookEdits.setLanguages(d, d.languages.availableHumanLanguages,
          d.languages.defaultHumanLanguage, programming :+ language, d.languages.defaultProgrammingLanguage)
        else if !d.languages.defaultProgrammingLanguage.contains(language) then WorkbookEdits.setLanguages(d,
          d.languages.availableHumanLanguages, d.languages.defaultHumanLanguage, programming, Some(language))
        else WorkbookEdits.setLanguages(d, d.languages.availableHumanLanguages, d.languages.defaultHumanLanguage,
          programming.filterNot(_ == language), None)
      })))
  }

  private def dependencyChoice(sectionId: String, required: Boolean): Signal[Seq[Element]] = draft.map { current =>
    val section = current.workbook.sections.find(_.elementId == sectionId)
    val chosen = section.toSeq.flatMap(s => if required then s.metadata.sectionsRequiredBefore else s.metadata.sectionsRecommendedBefore).map(_.elementId)
    current.workbook.sections.zipWithIndex.filterNot(_._1.elementId == sectionId).map { (other, index) =>
      val on = chosen.contains(other.elementId)
      button(typ := "button", cls := "workbook-editor__chip workbook-editor__chip--small", cls("workbook-editor__chip--chosen") := on,
        aria.pressed := on.toString, index.toString, title := other.elementId, onClick --> (_ => state.edit { d =>
          d.workbook.sections.find(_.elementId == sectionId).fold(Right(d)) { s =>
            val req = s.metadata.sectionsRequiredBefore.map(_.elementId)
            val rec = s.metadata.sectionsRecommendedBefore.map(_.elementId)

            def toggled(ids: Seq[String]) = if ids.contains(other.elementId) then ids.filterNot(_ == other.elementId) else ids :+ other.elementId

            WorkbookEdits.setDependencies(d, sectionId, if required then toggled(req) else req, if required then rec else toggled(rec))
          }
        }))
    }
  }

  private lazy val settings: Element = div(
    cls := "workbook-editor__settings",
    div(cls := "workbook-editor__card",
      h3(child.text <-- textOf("General")),
      row("WorkbookId", fields.committedInput(draft.map(_.workbook.elementId), id => state.rename(state.history.now().present.workbook.elementId, id),
        cls := "workbook-editor__input--code")),
      row("TextGroup", code(child.text <-- draft.map(_.textGroup))),
      row("WorkbookTitle", child <-- draft.map(_.workbook.metadata.workbookTitle).distinct.map(fields.text(draft, _, Seq(TextKind.Plain)))),
      row("Authors", fields.committedInput(draft.map(_.workbook.metadata.author.map(_.name).filter(_.nonEmpty).toSeq.sorted.mkString(", ")),
        names => state.edit(WorkbookEdits.setAuthors(_, names.split(",").toSeq))))),
    div(cls := "workbook-editor__card",
      h3(child.text <-- textOf("Languages")),
      p(cls := "workbook-editor__note", child.text <-- textOf("LanguagesNote")),
      row("HumanLanguages", div(cls := "workbook-editor__choices",
        children <-- draft.map(current => AppLanguage.humanLanguages.map(humanChoice(current, _))))),
      row("ProgrammingLanguages", div(cls := "workbook-editor__choices",
        children <-- draft.map(current => AuthoringField.ExerciseLanguages.map(programmingChoice(current, _)))))),
    div(cls := "workbook-editor__card",
      h3(child.text <-- textOf("Sections")),
      table(cls := "workbook-editor__table",
        thead(tr(Seq("Number", "SectionId", "SectionTitle", "RequiredBefore", "RecommendedBefore", "Content", "").map(key =>
          th(if key.isEmpty then emptyNode else child.text <-- textOf(s"Column-$key"))))),
        tbody(children <-- draft.map(_.workbook.sections.zipWithIndex).distinct.map(_.map { (section, index) =>
          val id = section.elementId
          tr(
            td(index.toString),
            td(fields.committedInput(Val(id), state.rename(id, _), cls := "workbook-editor__input--code")),
            td(child.text <-- textOf(section.metadata.sectionTitle)),
            td(div(cls := "workbook-editor__choices", children <-- dependencyChoice(id, required = true))),
            td(div(cls := "workbook-editor__choices", children <-- dependencyChoice(id, required = false))),
            td(section.sectionContent.size.toString),
            td(cls := "workbook-editor__actions",
              iconButton(UiIcon.ArrowUp, "MoveUp", Val(index > 0), () => state.edit(WorkbookEdits.move(_, id, -1))),
              iconButton(UiIcon.ArrowDown, "MoveDown", Val(true), () => state.edit(WorkbookEdits.move(_, id, 1))),
              textButton("EditSection", () => state.editSection(id)),
              iconButton(UiIcon.Close, "Remove", Val(true), () => state.remove(id))))
        }))),
      button(typ := "button", cls := "workbook-editor__add workbook-editor__add--small", child.text <-- textOf("AddSection"),
        onClick --> (_ => state.addSection())))
  )

  val element: Element = div(
    cls := "workbook-editor",
    onMountCallback(context => state.start(context.owner)),
    bar,
    problem,
    tabbed.element(root = Seq(cls := "workbook-editor__tabs"), header = Seq(sectionChoice)),
    child.maybe <-- state.dialog.signal.map(_.map(slot => TemplateDialog(fullInfo, state, slot).element))
  )

  override def getDomElement(): Element = element
}
