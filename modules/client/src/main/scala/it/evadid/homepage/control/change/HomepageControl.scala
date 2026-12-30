package it.evadid.homepage.control.change

import it.evadid.workbook.elements.structure.WorkbookLevel
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageSelection
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.workbook.session.user.{AllUserInfo, EvacuationEditorConfig, FractionalCodeEditorConfig, UserConfig, UserCredentials}
import it.evadid.homepage.control.model.{AllDisplayInfo, HomepageInfo}
import it.evadid.core.util.logging.Logger
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}

import scala.util.Try

/** Every change of the page state: user, workbook, display, language and language maps. Each change is a
  * transition of the current state, so changes made in one Airstream transaction compose.
  */
final class HomepageControl(homepageInfoVar: Var[HomepageInfo], logger: Logger) {
  def now(): HomepageInfo = homepageInfoVar.now()

  def signal: StrictSignal[HomepageInfo] = homepageInfoVar.signal

  /** Applies `transition` and passes the changed page to `andThen` in the same step, so it sees exactly that page even
    * when several changes are queued in one Airstream transaction.
    */
  def change(transition: HomepageInfo => HomepageInfo, andThen: HomepageInfo => Unit = _ => ()): Unit =
    homepageInfoVar.update { current =>
      val next = transition(current)
      Try(andThen(next)).failed.foreach(error => logger.logExceptionWarn("Could not follow a page change", error))
      next
    }

  def setWorkbook(workbook: Option[AllWorkbookInfo]): Unit = change(HomepageControl.withWorkbook(workbook))

  /** The page user's configuration of Eva's structure editors ([[UserConfig.structureEditorConfig]]) as a view of
    * the page state; without a user it is the default, and writing it changes nothing. [[UserSessionControl]] saves
    * its changes.
    */
  lazy val structureEditorConfig: Var[FractionalCodeEditorConfig] = homepageInfoVar.zoomLazy(
    _.userInfo.fold(FractionalCodeEditorConfig.Default)(_.config.structureEditorConfig))((info, editors) =>
    info.copy(userInfo = info.userInfo.map(user => user.copy(config = user.config.copy(structureEditorConfig = editors)))))

  /** The page user's configuration of the evacuation simulators ([[UserConfig.evacuationConfig]]), a view of the page
    * state like [[structureEditorConfig]].
    */
  lazy val evacuationConfig: Var[EvacuationEditorConfig] = homepageInfoVar.zoomLazy(
    _.userInfo.fold(EvacuationEditorConfig.Default)(_.config.evacuationConfig))((info, evacuation) =>
    info.copy(userInfo = info.userInfo.map(user => user.copy(config = user.config.copy(evacuationConfig = evacuation)))))

  def updateWorkbookConfig(transition: WorkbookConfig => WorkbookConfig): Unit =
    change(info => info.copy(workbookInfo = info.workbookInfo.map(workbook => workbook.copy(config = transition(workbook.config)))))

  def updateDisplay(transition: AllDisplayInfo => AllDisplayInfo): Unit = change(info => info.copy(displayInfo = transition(info.displayInfo)))

  /** The selected programming language as a view of the page state; code views, editors and the header read and
    * set it, and setting it changes only that language.
    */
  lazy val programmingLanguage: Var[ProgrammingLanguage] = homepageInfoVar.zoomLazy(_.languageSelection.programming)(
    (info, language) => info.copy(languageSelection = info.languageSelection.withProgramming(language)))

  /** The open workbook's chosen level as a view of the page state; the navigation and the settings set it. */
  lazy val level: Var[WorkbookLevel] = homepageInfoVar.zoomLazy(_.level)((info, level) => info.copy(level = level))

  def updateLanguageSelection(transition: LanguageSelection => LanguageSelection): Unit =
    change(info => info.copy(languageSelection = transition(info.languageSelection)))

  def updateLanguageMaps(transition: LanguageMapStorage => LanguageMapStorage): Unit =
    change(info => info.copy(languageMapStore = transition(info.languageMapStore)))
}

object HomepageControl {
  /** Another user signs in (or out); a user who signs in reads in the language and level they prefer where the open
    * workbook offers it ([[preferring]]), as on the pages that open their workbook before the login is restored.
    */
  def withUser(user: Option[AllUserInfo]): HomepageInfo => HomepageInfo = info => {
    val next = info.copy(userInfo = user)
    user.filter(signing => !info.userInfo.exists(_.user.id == signing.user.id)).fold(next)(signing =>
      preferring(signing.config.preferredHumanLanguage, signing.config.preferredProgrammingLanguage, signing.config.preferredLevel)(next))
  }

  def withCredentials(credentials: UserCredentials): HomepageInfo => HomepageInfo =
    info => info.copy(userInfo = info.userInfo.map(_.copy(credentials = credentials)))

  def withWorkbook(workbook: Option[AllWorkbookInfo]): HomepageInfo => HomepageInfo = _.copy(workbookInfo = workbook)

  /** The user's configuration changed by `transition`; a newly preferred language or level the open workbook offers is
    * selected at once, any other selection stays.
    */
  def withConfig(transition: UserConfig => UserConfig): HomepageInfo => HomepageInfo = info => info.userInfo.fold(info) { user =>
    val config = transition(user.config)

    def changed[L](preference: UserConfig => Option[L]): Option[L] = preference(config).filter(_ => preference(config) != preference(user.config))

    preferring(changed(_.preferredHumanLanguage), changed(_.preferredProgrammingLanguage), changed(_.preferredLevel))(
      info.copy(userInfo = Some(user.copy(config = config))))
  }

  /** `info` with each given language and level selected where the open workbook offers it; any other selection stays. */
  private def preferring(human: Option[HumanLanguage], programming: Option[ProgrammingLanguage], level: Option[WorkbookLevel])(
      info: HomepageInfo): HomepageInfo = {
    val offered = info.workbookInfo.map(_.loadedWorkbook.metadata.languages)
    val offeredLevels = info.workbookInfo.fold(Nil)(_.loadedWorkbook.metadata.levels.available)
    val selection = info.languageSelection
    info.copy(level = level.filter(offeredLevels.contains).getOrElse(info.level),
      languageSelection = LanguageSelection(
        human.filter(language => offered.exists(_.availableHumanLanguages.contains(language))).getOrElse(selection.human),
        programming.filter(language => offered.exists(_.availableProgrammingLanguages.contains(language))).getOrElse(selection.programming)))
  }

  /** Another workbook opens in its languages and level, preferring the user's ([[LanguageConfig.selectionOpening]],
    * [[it.evadid.workbook.elements.structure.LevelConfig.opening]]).
    */
  def openingWorkbook(workbook: Option[AllWorkbookInfo]): HomepageInfo => HomepageInfo = info => {
    val config = info.userInfo.map(_.config)
    withWorkbook(workbook)(info).copy(
      languageSelection = workbook.fold(info.languageSelection)(_.loadedWorkbook.metadata.languages
        .selectionOpening(info.languageSelection, config.flatMap(_.preferredHumanLanguage), config.flatMap(_.preferredProgrammingLanguage))),
      level = workbook.fold(info.level)(_.loadedWorkbook.metadata.levels.opening(info.level, config.flatMap(_.preferredLevel))))
  }
}
