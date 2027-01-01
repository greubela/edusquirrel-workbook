package it.evadid.homepage.control.info

import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.session.user.{AccountStatus, AllUserInfo, LearnedAction}
import it.evadid.homepage.control.model.*
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}
import it.evadid.workbook.elements.structure.WorkbookSection

import java.time.Instant

case class HomepageSignalInfo(fullInfo: FullInfo) {

  private def baseSignal: StrictSignal[HomepageInfo] = fullInfo.homepage.signal

  lazy val activeSection: StrictSignal[Option[WorkbookSection]] =
    baseSignal.mapLazy(_.workbookInfo.flatMap(_.config.activeSection))

  lazy val display: StrictSignal[AllDisplayInfo] = baseSignal.mapLazy(_.displayInfo)

  lazy val workbook: StrictSignal[Option[AllWorkbookInfo]] = baseSignal.mapLazy(_.workbookInfo)

  lazy val user: StrictSignal[Option[AllUserInfo]] = baseSignal.mapLazy(_.userInfo)

  /** Whether the user has learned `action` ([[it.evadid.workbook.session.user.UserConfig.learned]]). */
  def learned(action: LearnedAction): Signal[Boolean] = user.map(_.exists(_.config.learned(action))).distinct

  /** Whether the signed-in account is a confirmed teacher ([[AccountStatus.isVerifiedTeacher]]), who has a
    * class overview and may use the teacher mode. Evaluated when the user's information changes, as on the account page, not
    * when a login token expires during work.
    */
  lazy val verifiedTeacher: Signal[Boolean] =
    user.map(_.exists(AccountStatus.isVerifiedTeacher(_, Instant.now()))).distinct

  /** Whether the workbook shows its material for teachers ([[AccountStatus.usesTeacherMode]]); evaluated like
    * [[verifiedTeacher]].
    */
  lazy val teacherMode: Signal[Boolean] =
    user.map(_.exists(AccountStatus.usesTeacherMode(_, Instant.now()))).distinct

  /** Whether the workbook asks the study mode's questions after each task ([[it.evadid.workbook.session.user.UserConfig.studyMode]]). */
  lazy val studyMode: Signal[Boolean] = user.map(_.exists(_.config.studyMode)).distinct

  /** The languages the open workbook offers; the default human languages without a workbook. */
  lazy val languageConfig: StrictSignal[LanguageConfig] = baseSignal.mapLazy(_.workbookInfo.fold(
    LanguageConfig(fullInfo.defaults.defaultLanguagesAvailable))(_.loadedWorkbook.metadata.languages))

  lazy val availableLanguages: StrictSignal[Seq[HumanLanguage]] = languageConfig.mapLazy(_.availableHumanLanguages)

  /** How completely each human language is translated in the language maps the page shows: the workbook chrome's,
    * the editors', the login's and the open workbook's own (that of its title).
    */
  lazy val translationCoverage: Signal[Map[HumanLanguage, TranslationCoverage]] =
    baseSignal.map(info => (info.languageMapStore.parsedTriples, info.workbookInfo.map(_.loadedWorkbook.metadata.workbookTitle.languageMapId)))
      .distinctByFn { case ((triples, area), (otherTriples, otherArea)) => (triples eq otherTriples) && area == otherArea }
      .map((triples, area) => TranslationCoverage.of(triples, Set(WorkbookLabel.languageMapId, InteractionEditorLabel.languageMapId, "login") ++ area))

  /** Empty without an open workbook, so no programming language can be chosen there. */
  lazy val availableProgrammingLanguages: StrictSignal[Seq[ProgrammingLanguage]] =
    baseSignal.mapLazy(_.workbookInfo.fold(Nil)(_.loadedWorkbook.metadata.languages.availableProgrammingLanguages))

  lazy val languageSelection: StrictSignal[LanguageSelection] = baseSignal.mapLazy(_.languageSelection)

  /** The open workbook's chosen level, which tasks offered per level show; changes only when it does. */
  lazy val level: Signal[WorkbookLevel] = baseSignal.map(_.level).distinct

  /** Empty without an open workbook or for one offering none, so no level can be chosen there. */
  lazy val availableLevels: StrictSignal[Seq[WorkbookLevel]] =
    baseSignal.mapLazy(_.workbookInfo.fold(Nil)(_.loadedWorkbook.metadata.levels.available))

  /** Whether the reader shows the flowchart gutter ([[it.evadid.workbook.session.user.FractionalCodeEditorConfig.showFlowchartGutter]]):
    * the editors' setting, which code previews follow.
    */
  lazy val flowchartShown: Signal[Boolean] = fullInfo.homepage.structureEditorConfig.signal.map(_.showFlowchartGutter).distinct

  /** Changes only with the human language, not with the programming language. */
  lazy val currentLanguage: Signal[HumanLanguage] = languageSelection.map(_.human).distinct

  /** The loaded language maps for the current languages: the one lookup of language-map texts, which every other
    * accessor here reads ([language-map texts](../../../../../../../../docs/architecture/language-map-texts.md)).
    */
  lazy val texts: StrictSignal[LanguageTexts] =
    baseSignal.mapLazy(info => new LanguageTexts(info.languageMapStore.languageMaps.get, info.languageSelection))

  /** The content of `id` for the current languages: the entry's text or code, a placeholder while its map loads. */
  def contentSignal(id: LanguageMapContentId): Signal[LanguageMapContent] = texts.map(_.content(id)).distinct

  /** The text of `id`; see [[contentSignal]]. */
  def textSignal(id: LanguageMapContentId): Signal[String] = contentSignal(id).map(_.asString)

  /** The text of `id` with a template's places filled in with `values` in order. */
  def textSignal(id: LanguageMapContentId, values: Seq[String]): Signal[String] = textSignal(id, Signal.fromValue(values))

  /** The text of `id` with a template's places filled in with the current `values` in order. */
  def textSignal(id: LanguageMapContentId, values: Signal[Seq[String]]): Signal[String] =
    Signal.combine(contentSignal(id), values).map {
      case (text: LanguageMapContent.Text, filled) => text.filledIn(filled)
      case (other, _) => other.asString
    }

  /** `message` in words for the current languages ([[LanguageTexts.message]]). */
  def messageSignal(message: MessageText): Signal[String] = texts.map(_.message(message)).distinct

  /** Core's texts in words for the current languages, for views that show several ([[LanguageTexts.message]]). */
  lazy val messages: Signal[MessageText => String] = texts.map(current => current.message)

  /** The content of workbook content ([[LanguageTexts.content]]). */
  def contentSignal(content: WorkbookContent): Signal[LanguageMapContent] = texts.map(content.content).distinct

  /** The text of workbook content; see [[contentSignal]]. */
  def textSignal(content: WorkbookContent): Signal[String] = contentSignal(content).map(_.asString)

}
