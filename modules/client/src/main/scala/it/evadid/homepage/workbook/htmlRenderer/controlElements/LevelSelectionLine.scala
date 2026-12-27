package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.elements.structure.WorkbookLevel

/** The workbook's level, chosen in the rail's level menu beside the programming language (decision N1): one button per
  * level the workbook offers, by its name. It sets the page's level (`HomepageControl.level`), whose variant every task
  * offered per level shows. A workbook without levels shows no line. `onChosen` runs after a choice.
  */
private[homepage] case class LevelSelectionLine(fullInfo: FullInfo, onChosen: () => Unit = () => ()) extends HtmlAppElement {
  private val selected = fullInfo.homepage.level

  private def choice(level: WorkbookLevel): Element =
    LevelSelectionLine.choice(fullInfo, level, selected.signal.map(_ == level), () => {
      selected.set(level)
      onChosen()
    })

  private val domElement = div(cls := "select-level-line", role := "group",
    aria.label <-- fullInfo.signals.textSignal(WorkbookLabel.Levels("Level")),
    hidden <-- fullInfo.signals.availableLevels.map(_.isEmpty),
    children <-- fullInfo.signals.availableLevels.map(_.map(choice)))

  override def getDomElement(): L.Element = domElement
}

object LevelSelectionLine {
  /** The choice of `level`, shown by its name ([[LanguageSelectionLine.choice]]). */
  def choice(fullInfo: FullInfo, level: WorkbookLevel, chosen: Signal[Boolean], choose: () => Unit): HtmlElement = {
    val name = fullInfo.signals.textSignal(level.label)
    LanguageSelectionLine.choice(name, chosen, choose, cls := "select-level-line__choice", span(child.text <-- name))
  }
}
