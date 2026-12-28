package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.elements.structure.WorkbookLevel
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.vm.execution.ProgramEngine
import it.evadid.workbook.session.user.UserConfig
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.eva.CodeView
import it.evadid.homepage.webElements.editor.code.eva.program.ProgrammingExecutionLabels
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.{flowchartShownVar, privateMembersShownVar, runnerVar, silentWarningsShownVar, structureButtonsShownVar}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition

/** The user's settings, all of their [[UserConfig]] in one page, opened from the user menu ([[DropdownMenuControl]])
  * or from a failed run in Eva: the preferred languages, which apply where a workbook offers them; Eva's structure
  * editors and how programs run; where answers are saved ([[SyncDestinationDefinition.standard]]; the server ones
  * only with an online account); and the teacher mode. Every change applies at once: the languages through [[HomepageState.updateConfig]],
  * which reconnects the answers to changed destinations, the editors' settings through their view of the user
  * ([[HomepageControl.structureEditorConfig]]). Choices look like the rail's language choices ([[LanguageSelectionLine]]),
  * switches like a checkbox task.
  */
final case class SettingsPage(fullInfo: FullInfo) {
  private def text(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  private val config: Signal[Option[UserConfig]] = fullInfo.signals.user.map(_.map(_.config))

  private def update(transition: UserConfig => UserConfig): Unit = fullInfo.state.updateConfig(transition)

  private val editors = fullInfo.homepage.structureEditorConfig

  private def section(heading: Signal[String], scope: Option[Signal[String]], rows: Modifier[HtmlElement]*): Element =
    sectionTag(cls := "settings-page__section",
      h3(child.text <-- heading, scope.map(note => small(child.text <-- note))), rows)

  private def row(title: Signal[String], hint: Option[Signal[String]], control: Modifier[HtmlElement]): Element =
    div(cls := "settings-page__row",
      div(cls := "settings-page__text", span(child.text <-- title), hint.map(note => small(child.text <-- note))), control)

  /** A setting that is on or off, as a checkbox task's box; `enabled` false shows it unchangeable. */
  private def switch(title: Signal[String], hint: Option[Signal[String]], on: Signal[Boolean], set: Boolean => Unit,
      enabled: Signal[Boolean] = Val(true)): Element =
    label(cls := "settings-page__row",
      input(typ := "checkbox", cls := "simple-boolean-editor__checkbox", disabled <-- enabled.map(!_),
        controlled(checked <-- on, onInput.mapToChecked --> (checked => set(checked)))),
      div(cls := "settings-page__text", span(child.text <-- title), hint.map(note => small(child.text <-- note))))

  private def none[L](preferred: Signal[Option[L]], choose: Option[L] => Unit): Element = {
    val name = text(WorkbookLabel.Settings("NoPreference"))
    LanguageSelectionLine.choice(name, preferred.map(_.isEmpty), () => choose(None), child.text <-- name)
  }

  private val languages: Element = {
    val human = config.map(_.flatMap(_.preferredHumanLanguage))
    val programming = config.map(_.flatMap(_.preferredProgrammingLanguage))

    def preferHuman(language: Option[AppLanguage.HumanLanguage]): Unit = update(_.copy(preferredHumanLanguage = language))

    def preferProgramming(language: Option[AppLanguage.ProgrammingLanguage]): Unit = update(_.copy(preferredProgrammingLanguage = language))

    val level = config.map(_.flatMap(_.preferredLevel))

    def preferLevel(choice: Option[WorkbookLevel]): Unit = update(_.copy(preferredLevel = choice))

    section(text(WorkbookLabel.Settings("Language")), None,
      row(text(WorkbookLabel.Settings("PreferredLanguage")), Some(text(WorkbookLabel.Settings("PreferredHint"))), div(cls := "select-language-line",
        none(human, preferHuman) +: AppLanguage.humanLanguages.map(language =>
          LanguageSelectionLine.flagChoice(language, human.map(_.contains(language)), () => preferHuman(Some(language)))))),
      row(text(WorkbookLabel.Settings("PreferredProgrammingLanguage")), Some(text(WorkbookLabel.Settings("PreferredHint"))), div(cls := "select-programming-language-line",
        none(programming, preferProgramming) +: CodeView.previewLanguages.map(language =>
          ProgrammingLanguageSelectionLine.choice(language, programming.map(_.contains(language)), () => preferProgramming(Some(language)))))),
      row(text(WorkbookLabel.Settings("PreferredLevel")), Some(text(WorkbookLabel.Settings("PreferredHint"))), div(cls := "select-level-line",
        none(level, preferLevel) +: WorkbookLevel.values.toSeq.map(choice =>
          LevelSelectionLine.choice(fullInfo, choice, level.map(_.contains(choice)), () => preferLevel(Some(choice)))))))
  }

  private val editorSettings: Element = {

    def shown(title: Signal[String], hint: Option[Signal[String]], value: Var[Boolean]) = switch(title, hint, value.signal, value.set)

    section(text(WorkbookLabel.Settings("Editor")), Some(text(WorkbookLabel.Settings("EditorScope"))),
      shown(text(InteractionEditorLabel.CodeComponentEditor("FlowchartGutter")), Some(text(WorkbookLabel.Settings("FlowchartHint"))), editors.flowchartShownVar),
      shown(text(InteractionEditorLabel.CodeComponentEditor("SilentWarnings")), Some(text(WorkbookLabel.Settings("SilentWarningsHint"))), editors.silentWarningsShownVar),
      shown(text(InteractionEditorLabel.ClassDiagram("PrivateMembers")), None, editors.privateMembersShownVar),
      shown(text(InteractionEditorLabel.ClassDiagram("StructureButtons")), None, editors.structureButtonsShownVar))
  }

  private val running: Element = {
    val labels = ProgrammingExecutionLabels.fromContent(id => fullInfo.signals.textSignal(id))
    val runner = editors.runnerVar
    section(labels.runner, None,
      row(text(WorkbookLabel.Settings("Runner")), Some(text(WorkbookLabel.Settings("RunnerHint"))), div(cls := "select-programming-language-line",
        ProgramEngine.values.toSeq.map(choice => LanguageSelectionLine.choice(labels.runnerOf(choice), runner.signal.map(_ == choice),
          () => runner.set(choice), cls := "select-programming-language-line__choice", child.text <-- labels.runnerOf(choice))))))
  }

  private val saving: Element = {
    /** The title and hint of `destination`. */
    def texts(destination: SyncDestinationDefinition): (LanguageMapContentId, LanguageMapContentId) = destination match {
      case SyncDestinationDefinition.defaultBrowserHistory => (WorkbookLabel.Settings("BrowserHistory"), WorkbookLabel.Settings("BrowserHistoryHint"))
      case SyncDestinationDefinition.defaultBrowserLatest => (WorkbookLabel.Settings("BrowserLatest"), WorkbookLabel.Settings("BrowserLatestHint"))
      case SyncDestinationDefinition.defaultBlobDatabase => (WorkbookLabel.Settings("BlobDatabase"), WorkbookLabel.Settings("BlobDatabaseHint"))
      case _ => (WorkbookLabel.Settings("Database"), WorkbookLabel.Settings("DatabaseHint"))
    }

    val online = config.map(_.exists(_.isOnlineAccount))
    section(text(WorkbookLabel.Settings("Saving")), Some(text(WorkbookLabel.Settings("SavingScope"))),
      SyncDestinationDefinition.standard.map { destination =>
        val available = online.map(_ || !destination.isRemote)
        val (title, hint) = texts(destination)
        switch(text(title), Some(available.flatMapSwitch(if _ then text(hint) else text(WorkbookLabel.Settings("OnlineOnly")))),
          config.map(_.exists(_.syncsTo(destination))), on => update(_.withSyncTo(destination, on)), available)
      },
      child.maybe <-- config.map(_.exists(_.syncDestinations.isEmpty)).distinct.map(nowhere =>
        Option.when(nowhere)(p(cls := "settings-page__warning", role := "status", child.text <-- text(WorkbookLabel.Settings("NothingSaved"))))))
  }

  private val teaching: Element =
    section(text(WorkbookLabel.Settings("Teaching")), None,
      switch(text(WorkbookLabel.Settings("TeacherMode")), Some(text(WorkbookLabel.Settings("TeacherModeHint"))),
        config.map(_.exists(_.teacherMode)), on => update(_.copy(teacherMode = on))))

  val element: Element = div(cls := "settings-page",
    h2(cls := "settings-page__title", child.text <-- fullInfo.signals.textSignal(WorkbookLabel.UserMenu("Settings"))),
    div(cls := "settings-page__sections", languages, editorSettings, running, saving, teaching))
}
