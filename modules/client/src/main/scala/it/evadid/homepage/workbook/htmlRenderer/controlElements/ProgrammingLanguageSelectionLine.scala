package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingLanguageTab
import it.evadid.workbook.abstractions.WorkbookLabel

/** The workbook's programming language, chosen in the rail's programming language menu: one button per language the workbook offers, with
  * the language's logo and name. It sets the page's one programming language (`HomepageControl.programmingLanguage`),
  * which every program preview shows and every editor follows; the previews themselves offer no choice. A workbook
  * without programming languages shows no line. `onChosen` runs after a choice (the rail's menu closes then).
  */
private[homepage] case class ProgrammingLanguageSelectionLine(fullInfo: FullInfo, onChosen: () => Unit = () => ()) extends HtmlAppElement {
  private val selected = fullInfo.homepage.programmingLanguage

  private def choice(language: ProgrammingLanguage): Element =
    ProgrammingLanguageSelectionLine.choice(language, selected.signal.map(_ == language), () => {
      selected.set(language)
      onChosen()
    })

  private val domElement = div(cls := "select-programming-language-line", role := "group",
    aria.label <-- fullInfo.signals.textSignal(WorkbookLabel.LanguageFlags("ProgrammingLanguage")),
    hidden <-- fullInfo.signals.availableProgrammingLanguages.map(_.isEmpty),
    children <-- fullInfo.signals.availableProgrammingLanguages.map(_.map(choice)))

  override def getDomElement(): L.Element = domElement
}

object ProgrammingLanguageSelectionLine {
  /** The choice of `language`, shown by its logo and name ([[LanguageSelectionLine.choice]]). */
  def choice(language: ProgrammingLanguage, chosen: Signal[Boolean], choose: () => Unit): HtmlElement =
    LanguageSelectionLine.choice(Val(ProgrammingLanguageTab.name(language)), chosen, choose,
      cls := "select-programming-language-line__choice", ProgrammingLanguageTab.icon(language).element,
      span(ProgrammingLanguageTab.name(language)))
}
