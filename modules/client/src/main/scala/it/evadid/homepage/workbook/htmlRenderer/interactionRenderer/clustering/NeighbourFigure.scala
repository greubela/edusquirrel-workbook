package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.clustering

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.clustering.PointFigure
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.clustering.NearestNeighbours

/** k-nearest neighbours on `example` for one `k`: the k nearest points, numbered by their distance and joined to the new
  * point, the circle that just holds them, and the group they assign it to, or that they tie.
  */
object NeighbourFigure {
  def apply(example: NearestNeighbours, k: Int, name: Signal[String], text: LanguageMapContentId => Signal[String]): Element = {
    val at = example.newPoint
    val neighbours = example.byDistance.take(k).map(_._1)

    def color(group: Int): Option[Int] = example.groups.lift(group).map(_.color)

    val assignedColor = example.winners(k) match {
      case Seq(winner) => color(winner).map(PointFigure.colorClass)
      case _ => None
    }
    val figure = PointFigure(at +: example.byDistance.map(_._1), svg.role := "img", svg.svgAttr("aria-label", StringAsIsCodec, None) <-- name,
      neighbours.lastOption.map(last => svg.circle(svg.cls := "point-figure__reach", svg.cx := at.x.toString, svg.cy := at.y.toString, svg.r := at.distanceTo(last).toString)),
      neighbours.map(point => svg.line(svg.cls := "point-figure__link",
        svg.x1 := at.x.toString, svg.y1 := at.y.toString, svg.x2 := point.x.toString, svg.y2 := point.y.toString)),
      example.byDistance.map((point, group) => PointFigure.point(point, Val(color(group)))),
      svg.circle(svg.cls := ("point-figure__new" +: assignedColor.toSeq).mkString(" "),
        svg.cx := at.x.toString, svg.cy := at.y.toString, svg.r := PointFigure.PointRadius.toString),
      neighbours.zipWithIndex.map((point, index) =>
        svg.text(svg.cls := "point-figure__number", svg.x := point.x.toString, svg.y := point.y.toString, (index + 1).toString)))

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
