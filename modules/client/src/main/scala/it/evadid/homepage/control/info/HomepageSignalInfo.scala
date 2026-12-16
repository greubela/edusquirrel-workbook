package it.evadid.homepage.control.info

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.core.datastructures.user.AllUserInfo
import it.evadid.homepage.control.model.*
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}
import it.evadid.workbook.elements.structure.WorkbookSection

case class HomepageSignalInfo(fullInfo: FullInfo) {

  private def baseSignal: StrictSignal[HomepageInfo] = fullInfo.homepage.signal

  lazy val activeSection: StrictSignal[Option[WorkbookSection]] =
    baseSignal.mapLazy(_.workbookInfo.flatMap(_.config.activeSection))

  lazy val display: StrictSignal[AllDisplayInfo] = baseSignal.mapLazy(_.displayInfo)

  lazy val workbook: StrictSignal[Option[AllWorkbookInfo]] = baseSignal.mapLazy(_.workbookInfo)

  lazy val user: StrictSignal[Option[AllUserInfo]] = baseSignal.mapLazy(_.userInfo)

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

  /** Changes only with the human language, not with the programming language. */
  lazy val currentLanguage: Signal[HumanLanguage] = languageSelection.map(_.human).distinct

  /** The content of `id` for the current languages: the entry's text or code, a placeholder while its map loads. */
  def contentSignal(id: LanguageMapContentId): Signal[LanguageMapContent] =
    Signal.combine(languageMapSignal(id), languageSelection).map((map, selection) => resolved(id, map, selection)).distinct

  private def resolved(id: LanguageMapContentId, map: LanguageMap[HumanAndProgrammingLanguage], selection: LanguageSelection): LanguageMapContent =
    map.resolve(selection).getOrElse(LanguageMapContent.plain(s"[${id.fullId}]"))

  /** The text of any id for the current languages, as [[textSignal]] gives it: for texts used together, such as a
    * download's.
    */
  lazy val texts: StrictSignal[LanguageMapContentId => String] = baseSignal.mapLazy(info => id =>
    resolved(id, info.languageMapStore.languageMaps.getOrElse(id, LanguageMapStorage.languageMapLoading(id)), info.languageSelection).asString)

  /** All languages' entries of `id`, a placeholder while its map loads; see [[contentSignal]] for the current one. */
  def languageMapSignal(id: LanguageMapContentId): Signal[LanguageMap[HumanAndProgrammingLanguage]] =
    baseSignal.map(_.languageMapStore.languageMaps.getOrElse(id, LanguageMapStorage.languageMapLoading(id))).distinct

  /** The text of `id`; see [[contentSignal]]. */
  def textSignal(id: LanguageMapContentId): Signal[String] = contentSignal(id).map(_.asString)

  /** The text of `id` with a template's underscores filled in with `values` in order. */
  def textSignal(id: LanguageMapContentId, values: Seq[String]): Signal[String] = textSignal(id, Signal.fromValue(values))

  /** The text of `id` with a template's underscores filled in with the current `values` in order. */
  def textSignal(id: LanguageMapContentId, values: Signal[Seq[String]]): Signal[String] = Signal.combine(contentSignal(id), values).map {
    case (text: LanguageMapContent.Text, filled) => text.filledIn(filled)
    case (other, _) => other.asString
  }

  /** The content of workbook content, which names a language-map entry or holds its own translations; a program or
    * drawing gives its name's content.
    */
  def contentSignal(content: WorkbookContent): Signal[LanguageMapContent] = content match {
    case WorkbookContent.IdBasedContent(id) => contentSignal(id)
    case WorkbookContent.ProgramContent(label, _) => contentSignal(label)
    case WorkbookContent.DrawingContent(label, _) => contentSignal(label)
    case WorkbookContent.LanguageMapBasedContent(map) =>
      languageSelection.map(selection => map.resolve(selection).getOrElse(LanguageMapContent.plain(map.resolveText(selection)))).distinct
    case WorkbookContent.HardcodedContent(text) => Val(LanguageMapContent.plain(text))
    // The parts' texts one after another, in their common format (Markdown where they differ).
    case WorkbookContent.CombinedContent(parts) => Signal.combineSeq(parts.map(contentSignal)).map { contents =>
      val formats = contents.map { case text: LanguageMapContent.Text => Some(text.format); case _ => None }.distinct
      LanguageMapContent.Text(contents.map(_.asString).mkString(WorkbookContent.CombinedContent.separator),
        formats match { case Seq(Some(format)) => format; case _ => LanguageMapContent.TextFormat.Markdown })
    }.distinct
  }

  /** The text of workbook content; see [[contentSignal]]. */
  def textSignal(content: WorkbookContent): Signal[String] = contentSignal(content).map(_.asString)

}
