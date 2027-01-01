package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.clustering

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.clustering.PointPlot
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.clustering.NearestNeighbours

/** k-nearest neighbours on `example` for one `k` ([[NearestNeighbours.drawing]]), and in words the group they assign the
  * new point to, or that they tie.
  */
object NeighbourFigure {
  def apply(example: NearestNeighbours, k: Int, name: Signal[String], text: LanguageMapContentId => Signal[String]): Element = {
    val figure = PointPlot(Val(example.drawing(k))).amend(svg.role := "img", svg.svgAttr("aria-label", StringAsIsCodec, None) <-- name)
    div(cls := "step-panel",
      div(cls := "step-panel__frame", figure),
      p(cls := "step-panel__caption", child.text <-- caption(example, k, text)))
  }

  /** How many of the `k` nearest points each group has, and what that assigns. */
  private def caption(example: NearestNeighbours, k: Int, text: LanguageMapContentId => Signal[String]): Signal[String] = {
    val names = Signal.combineSeq(example.groups.map(group => text(group.name)))

    def votes(names: Seq[String]): String = names.zip(example.votes(k)).map((name, count) => s"$count × $name").mkString(", ")

    example.winners(k) match {
      case Seq(winner) => text(InteractionEditorLabel.Neighbours("Assigned")).combineWith(names)
        .map((template, names) => template.filledIn(Seq(k.toString, votes(names)) ++ names.lift(winner)))
      case _ => text(InteractionEditorLabel.Neighbours("Tie")).combineWith(names).map((template, names) => template.filledIn(Seq(k.toString, votes(names))))
    }
  }
}
