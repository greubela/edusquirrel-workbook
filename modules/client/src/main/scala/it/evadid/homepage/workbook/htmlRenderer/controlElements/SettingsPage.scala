package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.elements.structure.WorkbookLevel
import com.raquo.laminar.api.L.*
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.vm.execution.ProgramEngine
import it.evadid.workbook.session.user.UserConfig
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.eva.CodeView
import it.evadid.homepage.webElements.editor.code.eva.program.ProgrammingExecutionLabels
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.{flowchartShownVar, privateMembersShownVar, runnerVar, silentWarningsShownVar, structureButtonsShownVar, unusedLibraryMembersShownVar}
import it.evadid.evacuation.core.graphic.spritemap.SpriteMapResourceIdentifier
import it.evadid.homepage.webElements.editor.config.EvacuationEditorConfigVars.{loopVar, playbackSpeedVar, spriteMapVar, strategyVar}
import it.evadid.homepage.webElements.editor.abstractions.EditorSettings
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.session.user.{EvacuationEditorConfig, FractionalCodeEditorConfig}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition

/** The user's settings, all of their [[UserConfig]] in one page, opened from the user menu ([[DropdownMenuControl]])
  * or from a failed run in Eva: the preferred languages, which apply where a workbook offers them; Eva's structure
  * editors and how programs run; the evacuation simulators; where answers are saved ([[SyncDestinationDefinition.standard]]; the server ones
  * only with an online account); the study mode; and, for confirmed teachers, the teacher mode. Every change applies at once: the languages through [[HomepageState.updateConfig]],
  * which reconnects the answers to changed destinations, the editors' settings through their view of the user
  * ([[HomepageControl.structureEditorConfig]], [[HomepageControl.evacuationConfig]]). An editor's Settings tab shows the
  * sections of the editor's settings alone ([[sectionsOf]]). Choices look like the rail's language choices ([[LanguageSelectionLine]]),
  * switches like a checkbox task.
  */
final case class SettingsPage(fullInfo: FullInfo) {
  private def text(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  private val config: Signal[Option[UserConfig]] = fullInfo.signals.user.map(_.map(_.config))

  private def update(transition: UserConfig => UserConfig): Unit = fullInfo.state.updateConfig(transition)


  /** A group of settings: on the page a section under `heading`, in an editor's Settings tab a card titled so. */
  private case class Section(heading: LanguageMapContentId, scope: Option[LanguageMapContentId], rows: Modifier[HtmlElement]*) {
    def onPage: Element = sectionTag(cls := "settings-page__section",
      h3(child.text <-- text(heading), scope.map(note => small(child.text <-- text(note)))), rows)

    def asCard: Element = ElementCard(fullInfo, WorkbookContent(heading), div(cls := "settings-page__section",
      scope.map(note => small(cls := "settings-page__scope", child.text <-- text(note))), rows), collapsible = true).getDomElement()
  }

  private def row(title: Signal[String], hint: Option[Signal[String]], control: Modifier[HtmlElement]): Element =
    div(cls := "settings-page__row",
      div(cls := "settings-page__text", span(child.text <-- title), hint.map(note => small(child.text <-- note))), control)

  /** A setting that takes one of `values`, each a choice like the rail's language choices, named by `caption`; side by
    * side, or `stacked` one below the other where the captions are long.
    */
  private def choices[A](values: Seq[A], chosen: Var[A], caption: A => Signal[String], stacked: Boolean = false): Element = div(
    cls := "select-programming-language-line", cls("select-programming-language-line--stacked") := stacked,
    values.map(choice => LanguageSelectionLine.choice(caption(choice), chosen.signal.map(_ == choice), () => chosen.set(choice),
      cls := "select-programming-language-line__choice", child.text <-- caption(choice))))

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

  private def languages: Section = {
    val human = config.map(_.flatMap(_.preferredHumanLanguage))
    val programming = config.map(_.flatMap(_.preferredProgrammingLanguage))

    def preferHuman(language: Option[AppLanguage.HumanLanguage]): Unit = update(_.copy(preferredHumanLanguage = language))

    def preferProgramming(language: Option[AppLanguage.ProgrammingLanguage]): Unit = update(_.copy(preferredProgrammingLanguage = language))

    val level = config.map(_.flatMap(_.preferredLevel))

    def preferLevel(choice: Option[WorkbookLevel]): Unit = update(_.copy(preferredLevel = choice))

    Section(WorkbookLabel.Settings("Language"), None,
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

  private def editorSettings(editors: Var[FractionalCodeEditorConfig]): Section = {

    def shown(title: Signal[String], hint: Option[Signal[String]], value: Var[Boolean]) = switch(title, hint, value.signal, value.set)

    Section(WorkbookLabel.Settings("Editor"), Some(WorkbookLabel.Settings("EditorScope")),
      shown(text(InteractionEditorLabel.CodeComponentEditor("FlowchartGutter")), Some(text(WorkbookLabel.Settings("FlowchartHint"))), editors.flowchartShownVar),
      shown(text(InteractionEditorLabel.CodeComponentEditor("SilentWarnings")), Some(text(WorkbookLabel.Settings("SilentWarningsHint"))), editors.silentWarningsShownVar),
      shown(text(InteractionEditorLabel.ClassDiagram("PrivateMembers")), None, editors.privateMembersShownVar),
      shown(text(InteractionEditorLabel.ClassDiagram("UnusedLibraryMembers")), Some(text(WorkbookLabel.Settings("UnusedLibraryMembersHint"))), editors.unusedLibraryMembersShownVar),
      shown(text(InteractionEditorLabel.ClassDiagram("StructureButtons")), None, editors.structureButtonsShownVar))
  }

  private def running(editors: Var[FractionalCodeEditorConfig]): Section = {
    val labels = ProgrammingExecutionLabels.fromContent(id => fullInfo.signals.textSignal(id), fullInfo.signals.messages)
    val runner = editors.runnerVar
    Section(InteractionEditorLabel.ProgramExecution("Runner"), None,
      row(text(WorkbookLabel.Settings("Runner")), Some(text(WorkbookLabel.Settings("RunnerHint"))), choices(ProgramEngine.values.toSeq, runner, labels.runnerOf)))
  }

  private def saving: Section = {
    val online = config.map(_.exists(_.isOnlineAccount))
    Section(WorkbookLabel.Settings("Saving"), Some(WorkbookLabel.Settings("SavingScope")),
      SyncDestinationDefinition.standard.map { destination =>
        val available = online.map(_ || !destination.isRemote)
        switch(text(destination.title), Some(available.flatMapSwitch(if _ then text(destination.hint) else text(WorkbookLabel.Settings("OnlineOnly")))),
          config.map(_.exists(_.syncsTo(destination))), on => update(_.withSyncTo(destination, on)), available)
      },
      child.maybe <-- config.map(_.exists(_.syncDestinations.isEmpty)).distinct.map(nowhere =>
        Option.when(nowhere)(p(cls := "settings-page__warning", role := "status", child.text <-- text(WorkbookLabel.Settings("NothingSaved"))))))
  }

  /** The teacher mode, which only a confirmed teacher can use and so only sees here. */
  private def teaching: Section =
    Section(WorkbookLabel.Settings("Teaching"), None,
      switch(text(WorkbookLabel.Settings("TeacherMode")), Some(text(WorkbookLabel.Settings("TeacherModeHint"))),
        config.map(_.exists(_.teacherMode)), on => update(_.copy(teacherMode = on))))

  /** The study mode, for every user. */
  private def study: Section =
    Section(WorkbookLabel.Settings("Study"), None,
      switch(text(WorkbookLabel.Settings("StudyMode")), Some(text(WorkbookLabel.Settings("StudyModeHint"))),
        config.map(_.exists(_.studyMode)), on => update(_.copy(studyMode = on))))

  /** The layouts of the workbook's floors ([[EvacuationFloorPlan.spriteMaps]]) with their label. */
  private val spriteMapLayouts = List("default" -> WorkbookLabel.Settings("SpriteMapDefault"), "topdown" -> WorkbookLabel.Settings("SpriteMapTopdown"))

  /** The evacuation simulators: how fast they play, whether the flow player starts over, its first strategy, and the grid's
    * sprite map per layout, automatic or one of the layout's.
    */
  private def evacuation(simulators: Var[EvacuationEditorConfig]): Section = {
    val speed = simulators.playbackSpeedVar
    val strategy = simulators.strategyVar
    Section(WorkbookLabel.Settings("Evacuation"), Some(WorkbookLabel.Settings("EvacuationScope")),
      row(text(WorkbookLabel.Settings("PlaybackSpeed")), None, choices(EvacuationEditorConfig.speeds, speed, factor => Val(s"$factor×"))),
      switch(text(WorkbookLabel.Settings("Loop")), None, simulators.loopVar.signal, simulators.loopVar.set),
      row(text(WorkbookLabel.Settings("FlowStrategy")), None,
        choices(EvacuationFlowStrategy.values.toSeq, strategy, option => text(DigitalWorkbooks(option.textKey)), stacked = true)),
      spriteMapLayouts.map((layout, label) =>
        row(text(label), Some(text(WorkbookLabel.Settings("SpriteMapHint"))),
          choices(None +: SpriteMapResourceIdentifier.ofLayout(layout).map(Some(_)), simulators.spriteMapVar(layout),
            _.fold(text(WorkbookLabel.Settings("SpriteMapAuto")))(spriteMap => Val(spriteMap.description)), stacked = true))))
  }

  /** The sections of `settings` as cards, as an editor's Settings tab shows them ([[SettingsSideTab]]), on the editor's Var. */
  def sectionsOf(settings: EditorSettings): Element = div(cls := "settings-page settings-page--editor",
    div(cls := "settings-page__sections", (settings match {
      case EditorSettings.Programming(editors) => Seq(editorSettings(editors), running(editors))
      case EditorSettings.Evacuation(simulators) => Seq(evacuation(simulators))
    }).map(_.asCard)))

  def element: Element = {
    val editors = fullInfo.homepage.structureEditorConfig
    div(cls := "settings-page",
      h2(cls := "settings-page__title", child.text <-- fullInfo.signals.textSignal(WorkbookLabel.UserMenu("Settings"))),
      div(cls := "settings-page__sections", Seq(languages, editorSettings(editors), running(editors),
        evacuation(fullInfo.homepage.evacuationConfig), saving, study).map(_.onPage),
        child.maybe <-- fullInfo.signals.verifiedTeacher.map(Option.when(_)(teaching.onPage))))
  }
}
