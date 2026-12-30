package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.LineResult
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** What the layers of a drawing mean, centred below its board, each beside a swatch drawn as the board draws it. It
  * lists only the layers its scene shows: a comparison in two columns, read row by row, the steps in one.
  */
object TurtleLegend {

  /** One layer: `band` draws the template beneath its swatch, `line` the class of the stroke over it, if any. */
  enum Entry(val label: LanguageMapContentId, val band: Boolean, val line: Option[String]) {
    case Correct extends Entry(InteractionEditorLabel.TurtleStitch("LegendCorrect"), true, Some("turtle-line--correct"))
    case Unexpected extends Entry(InteractionEditorLabel.TurtleStitch("LegendUnexpected"), false, Some("turtle-line--unexpected"))
    case Missing extends Entry(InteractionEditorLabel.TurtleStitch("LegendMissing"), true, Some("turtle-line--missing"))
    case Duplicate extends Entry(InteractionEditorLabel.TurtleStitch("LegendDuplicate"), false, Some("turtle-line--duplicate"))
    case WrongColor extends Entry(InteractionEditorLabel.TurtleStitch("LegendWrongColor"), true, Some("turtle-line--wrong-color"))
    case Template extends Entry(InteractionEditorLabel.TurtleSteps("LegendTemplate"), true, None)
    case Drawn extends Entry(InteractionEditorLabel.TurtleSteps("LegendDrawn"), false, Some("turtle-line--neutral"))
    case Current extends Entry(InteractionEditorLabel.TurtleSteps("LegendCurrent"), false, Some("turtle-line--current"))
    case Upcoming extends Entry(InteractionEditorLabel.TurtleSteps("LegendUpcoming"), false, Some("turtle-line--upcoming"))
  }

  private def drawn(scene: TurtleScene, result: LineResult): Boolean = scene.lines.exists(line => !line.jump && line.result == result)

  /** The comparison's layers that `scene` shows. */
  def comparison(scene: TurtleScene): Seq[Entry] = Seq(
    Entry.Correct -> drawn(scene, LineResult.Correct), Entry.Unexpected -> drawn(scene, LineResult.Unexpected),
    Entry.Missing -> drawn(scene, LineResult.Missing), Entry.Duplicate -> drawn(scene, LineResult.Duplicate),
    Entry.WrongColor -> drawn(scene, LineResult.WrongColor)).collect { case (entry, true) => entry }

  /** The step replay's layers that `scene` shows. */
  def steps(scene: TurtleScene): Seq[Entry] = Seq(
    Entry.Template -> scene.template.nonEmpty, Entry.Drawn -> drawn(scene, LineResult.Neutral),
    Entry.Current -> drawn(scene, LineResult.Current), Entry.Upcoming -> drawn(scene, LineResult.Upcoming)).collect { case (entry, true) => entry }

  /** The legend of `entries`, in two columns unless `single`. */
  def apply(entries: Signal[Seq[Entry]], label: LanguageMapContentId => Signal[String], single: Boolean): Element = {
    def item(entry: Entry): Element =
      span(cls := "turtle-legend__item",
        svg.svg(svg.cls := "turtle-legend__line", svg.viewBox := "0 0 24 12", aria.hidden := true,
          Option.when(entry.band)(svg.line(svg.x1 := "3", svg.y1 := "6", svg.x2 := "21", svg.y2 := "6",
            svg.cls := "turtle-line turtle-line--template")),
          entry.line.map(lineClass => svg.line(svg.x1 := "3", svg.y1 := "6", svg.x2 := "21", svg.y2 := "6",
            svg.cls := s"turtle-line $lineClass"))),
        span(text <-- label(entry.label)))

    // It carries the panel's class for the line colours.
    div(cls := "turtle-gradig-panel turtle-legend", cls("turtle-legend--single") := single,
      children <-- entries.distinct.map(_.map(item)))
  }
}
