package it.evadid.homepage.control.info

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.core.datastructures.user.AllUserInfo
import it.evadid.homepage.control.model.*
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

  /** Empty without an open workbook, so no programming language can be chosen there. */
  lazy val availableProgrammingLanguages: StrictSignal[Seq[ProgrammingLanguage]] =
    baseSignal.mapLazy(_.workbookInfo.fold(Nil)(_.loadedWorkbook.metadata.languages.availableProgrammingLanguages))

  lazy val languageSelection: StrictSignal[LanguageSelection] = baseSignal.mapLazy(_.languageSelection)

  lazy val currentLanguage: StrictSignal[HumanLanguage] = languageSelection.mapLazy(_.human)

  lazy val programmingLanguage: StrictSignal[ProgrammingLanguage] = languageSelection.mapLazy(_.programming)

  /** The language map, or its loading placeholder; owned by whoever observes it, so mounts release it. */
  def ensuredLanguageMapSignal(languageMapId: LanguageMapContentId): Signal[LanguageMap[HumanAndProgrammingLanguage]] =
    baseSignal.map(_.languageMapStore.languageMaps.getOrElse(languageMapId, LanguageMapStorage.languageMapLoading(languageMapId))).distinct

  /** The content of `languageMapId` for the current selection. */
  def contentSignal(languageMapId: LanguageMapContentId): Signal[Option[LanguageMapContent]] =
    Signal.combine(ensuredLanguageMapSignal(languageMapId), languageSelection).map((map, selection) => map.resolve(selection)).distinct

  def stringFromLanguageMap[K](languageMap: LanguageMap[K]): StrictSignal[String] =
    languageSelection.mapLazy(languageMap.resolveText)

  def stringFromLanguageMapId(languageMapId: LanguageMapContentId): Signal[String] =
    Signal.combine(ensuredLanguageMapSignal(languageMapId), languageSelection).map((map, selection) => map.resolveText(selection))

  def stringFromMapWithFallback[K](base: Signal[Option[LanguageMap[K]]], fallback: Signal[LanguageMap[HumanAndProgrammingLanguage]]): Signal[String] =
    Signal.combine(base, fallback, languageSelection).map((baseMap, fallbackMap, selection) =>
      baseMap.fold(fallbackMap.resolveText(selection))(_.resolveText(selection)))

}
