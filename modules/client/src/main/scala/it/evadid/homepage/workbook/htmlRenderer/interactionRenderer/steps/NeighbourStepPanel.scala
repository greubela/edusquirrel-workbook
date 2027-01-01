package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.editor.clustering.PointFigure
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.clustering.NearestNeighbours

/** k-nearest neighbours on `example`, where step k shows the k nearest points, numbered by their distance and joined to
  * the new point, the circle that just holds them, and the group they assign it to, or that they tie.
  */
final class NeighbourStepPanel(example: NearestNeighbours, name: Signal[String], text: LanguageMapContentId => Signal[String]) extends HtmlAppElement {
  private val navigator = new StepNavigator(Val(example.byDistance.size), text)
  private val names: Signal[Seq[String]] = Signal.combineSeq(example.groups.map(group => text(group.name)))

  private def color(group: Int): Option[Int] = example.groups.lift(group).map(_.color)

  /** The circle around the new point through the last of the `k` neighbours and the lines to them all. */
  private def reach(k: Int): Seq[SvgElement] = {
    val at = example.newPoint
    val neighbours = example.byDistance.take(k).map(_._1)
    neighbours.lastOption.map(last => svg.circle(svg.cls := "point-figure__reach", svg.cx := at.x.toString, svg.cy := at.y.toString,
      svg.r := at.distanceTo(last).toString)).toSeq ++ neighbours.map(point => svg.line(svg.cls := "point-figure__link",
      svg.x1 := at.x.toString, svg.y1 := at.y.toString, svg.x2 := point.x.toString, svg.y2 := point.y.toString))
  }

  private def numbers(k: Int): Seq[SvgElement] = example.byDistance.take(k).zipWithIndex.map { case ((point, _), index) =>
    svg.text(svg.cls := "point-figure__number", svg.x := point.x.toString, svg.y := point.y.toString, (index + 1).toString)
  }

  private def figure: SvgElement = PointFigure(example.newPoint +: example.byDistance.map(_._1), svg.role := "img",
    svg.svgAttr("aria-label", StringAsIsCodec, None) <-- name,
    svg.g(children <-- navigator.step.map(reach)),
    example.byDistance.map((point, group) => PointFigure.point(point, Val(color(group)))),
    svg.circle(svg.cx := example.newPoint.x.toString, svg.cy := example.newPoint.y.toString, svg.r := PointFigure.PointRadius.toString,
      svg.cls <-- navigator.step.map(k => example.winners(k) match {
        case Seq(winner) => s"point-figure__new ${color(winner).fold("")(PointFigure.colorClass)}"
        case _ => "point-figure__new"
      })),
    svg.g(children <-- navigator.step.map(numbers)))

  /** The text of step `k`: how many of the nearest points each group has, and what that assigns. */
  private def caption(k: Int, names: Seq[String]): (LanguageMapContentId, Seq[String]) = {
    def votes: String = names.zip(example.votes(k)).map((name, count) => s"$count × $name").mkString(", ")

    example.winners(k) match {
      case Seq() => InteractionEditorLabel.NeighbourSteps("Start") -> Nil
      case Seq(winner) => InteractionEditorLabel.NeighbourSteps("Assigned") -> Seq(k.toString, votes, names.lift(winner).getOrElse(""))
      case _ => InteractionEditorLabel.NeighbourSteps("Tie") -> Seq(k.toString, votes)
    }
  }

  override def getDomElement(): Element = div(cls := "step-panel",
    div(cls := "step-panel__frame", figure),
    navigator.element,
    p(cls := "step-panel__caption", aria.live := "polite", child.text <-- LabelSelection.formatted(navigator.step.combineWith(names),
      Seq("Start", "Assigned", "Tie").map(InteractionEditorLabel.NeighbourSteps(_)), text)((k, names) => Some(caption(k, names)))))
}
