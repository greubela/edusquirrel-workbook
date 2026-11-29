package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveSvgElement
import org.scalajs.dom

/** The icons of tabs and actions, drawn inline from embedded paths: the workbook ships their SVG code, so they need
  * no image host or asset request. They follow the text color (`currentColor`) and are sized by `.ui-icon`.
  */
object UiIcons {
  type Icon = ReactiveSvgElement[dom.SVGSVGElement]

  private def draw(fill: String, paths: String*): Icon = svg.svg(
    svg.cls := "ui-icon", svg.viewBox := "0 0 24 24", svg.fill := fill, svg.stroke := "currentColor",
    svg.strokeWidth := "1.8", svg.strokeLineCap := "round", svg.strokeLineJoin := "round", aria.hidden := true,
    paths.map(path => svg.path(svg.d := path)))

  private def outline(paths: String*): Icon = draw("none", paths*)

  // Actions
  def run: Icon = draw("currentColor", "M7 4.5v15l12-7.5Z")
  def stop: Icon = outline("M6.5 6.5h11v11h-11Z")
  def download: Icon = outline("M12 4v11", "m7 10 5 5 5-5", "M5 19h14")

  // Side panel
  def task: Icon = outline("M9 3.5h6v3H9Z", "M9 5H6v15.5h12V5h-3", "m9 13 2 2 4-4")
  def settings: Icon = outline("M4 7h9", "M17 7h3", "M4 17h3", "M11 17h9", "M15 5v4", "M9 15v4")
  def console: Icon = outline("M3.5 5h17v14h-17Z", "m7 9.5 2.5 2.5L7 14.5", "M12 15h5")

  // Languages and editing modes
  def java: Icon = outline("M5 11h11v5a4 4 0 0 1-4 4H9a4 4 0 0 1-4-4Zm11 1h2a3 3 0 0 1 0 6h-3",
    "M4 22.5h14", "M8 8c-2.5-2.5 2.5-2.5 0-5", "M12 8c-2.5-2.5 2.5-2.5 0-5")
  def blocks: Icon = outline("M4 4.5h9v5H4Z", "M8 9.5v5", "M8 14.5h12v5H8Z")
  def function: Icon = outline("M15 4.5c-2.2 0-3.1 1.1-3.5 3.2L9.6 16.3c-.4 2.1-1.3 3.2-3.6 3.2", "M8 10.5h7.5")
  def classes: Icon = outline("M4.5 4.5h15v15h-15Z", "M4.5 9h15", "M4.5 14h15")
  def source: Icon = outline("M6 3.5h8l4 4v13H6Z", "M14 3.5v4h4", "m10.5 11.5-2 2 2 2", "m13.5 11.5 2 2-2 2")
}
