package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{TranslationCoverage, TranslationStatus}
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon

/** One flag per offered human language. A partly translated language stays selectable but is greyed out and names its
  * coverage; one without any translation is not offered (see [[TranslationCoverage]]). `onChosen` runs after a choice
  * (the rail's language menu closes then).
  */
private[homepage] case class LanguageSelectionLine(fullInfo: FullInfo, onChosen: () => Unit = () => ()) extends HtmlAppElement {

  private def createDomForLanguageSelectionFlag(language: HumanLanguage, coverage: TranslationCoverage): Element = {
    val partlyTranslated = coverage.status == TranslationStatus.Partial
    LanguageSelectionLine.flagChoice(language, fullInfo.signals.currentLanguage.map(_ == language), () => {
      fullInfo.displayControl.changeHumanLanguage(language)
      onChosen()
    }).amend(
      cls("select-language-line__partly-translated") := partlyTranslated,
      Option.when(partlyTranslated)(title <-- fullInfo.signals.textSignal(WorkbookLabel.LanguageFlags("PartlyTranslated"), Seq(coverage.percent.toString))))
  }

  private val domElement = div(
    cls := "select-language-line",
    children <-- fullInfo.signals.availableLanguages.combineWith(fullInfo.signals.translationCoverage).map((languages, coverage) =>
      languages.map(language => language -> coverage(language)).collect {
        case (language, languageCoverage) if languageCoverage.status != TranslationStatus.Unsupported =>
          createDomForLanguageSelectionFlag(language, languageCoverage)
      })
  )

  override def getDomElement(): L.Element = domElement

}

object LanguageSelectionLine {

  /** One choice among others in a line (`framed-choice`), framed while `chosen`; the language lines and the settings
    * page ([[SettingsPage]]) build theirs with it.
    */
  def choice(name: Signal[String], chosen: Signal[Boolean], choose: () => Unit, content: Modifier[HtmlElement]*): HtmlElement =
    button(typ := "button", cls := "framed-choice", aria.label <-- name,
      cls("framed-choice--chosen") <-- chosen, aria.pressed <-- chosen.map(_.toString),
      onClick --> (_ => choose()), content)

  /** The choice of `language`, shown by its flag. */
  def flagChoice(language: HumanLanguage, chosen: Signal[Boolean], choose: () => Unit): HtmlElement =
    choice(Val(language.name), chosen, choose, flag(language).element)

  /** The flag that stands for each human language. */
  val flag: Map[HumanLanguage, UiIcon] = Map(
    AppLanguage.German -> UiIcon.FlagGerman,
    AppLanguage.English -> UiIcon.FlagEnglish,
    AppLanguage.Spanish -> UiIcon.FlagSpanish,
    AppLanguage.Danish -> UiIcon.FlagDanish,
    AppLanguage.Russian -> UiIcon.FlagRussian,
    AppLanguage.Ukrainian -> UiIcon.FlagUkrainian,
    AppLanguage.Turkish -> UiIcon.FlagTurkish,
    AppLanguage.French -> UiIcon.FlagFrench
  )
}
