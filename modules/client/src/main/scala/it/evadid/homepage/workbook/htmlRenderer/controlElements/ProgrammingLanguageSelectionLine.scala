package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement

/** The programming languages the open workbook offers; choosing one shows its code everywhere in the workbook. */
private case class ProgrammingLanguageSelectionLine(fullInfo: FullInfo, languages: Seq[ProgrammingLanguage]) extends HtmlAppElement {

  private def option(language: ProgrammingLanguage): Element = {
    val selected = fullInfo.signals.programmingLanguage.map(_ == language)
    button(
      typ := "button",
      cls := "programming-language-option",
      cls("programming-language-option--selected") <-- selected,
      aria.pressed <-- selected.map(_.toString),
      onClick --> { _ => fullInfo.displayControl.changeProgrammingLanguage(language) },
      language.name
    )
  }

  private val domElement = div(cls := "select-programming-language-line", role := "group", languages.map(option))

  override def getDomElement(): L.Element = domElement
}
