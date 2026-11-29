package it.evadid.homepage.webElements.editor.code

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveSvgElement
import it.evadid.core.datastructures.language.AppLanguage.{Java, JavaScript, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.facades.BrowserLoading
import org.scalajs.dom

/** The icon and caption of each programming language, shared by every language choice. Icons are local assets, so
  * tabs remain usable without third-party image hosts.
  */
object ProgrammingLanguageIcons {
  private def asset(path: String): ReactiveSvgElement[dom.SVGSVGElement] = svg.svg(
    svg.cls := "eva-editor__language-icon", svg.viewBox := "0 0 24 24",
    svg.image(svg.xlinkHref := new dom.URL(path, BrowserLoading.siteRoot).href, svg.width := "24", svg.height := "24"))

  private def drawn(children: Modifier[ReactiveSvgElement[dom.SVGElement]]*): ReactiveSvgElement[dom.SVGSVGElement] = svg.svg(
    svg.cls := "eva-editor__language-icon", svg.viewBox := "0 0 24 24", svg.fill := "none", svg.stroke := "currentColor",
    svg.strokeWidth := "1.6", svg.strokeLineCap := "round", svg.strokeLineJoin := "round", children)

  def icon(language: ProgrammingLanguage): Option[ReactiveSvgElement[dom.SVGSVGElement]] = language match {
    case Python => Some(asset("resources/icons/python.svg"))
    case SnapLanguage => Some(asset("resources/icons/snap.svg"))
    case Java => Some(drawn(svg.path(svg.d := "M5 11h11v5a4 4 0 0 1-4 4H9a4 4 0 0 1-4-4Zm11 1h2a3 3 0 0 1 0 6h-3M4 23h14M8 8c-3-3 3-3 0-6M12 8c-3-3 3-3 0-6")))
    case JavaScript => Some(drawn(svg.rect(svg.x := "3", svg.y := "3", svg.width := "18", svg.height := "18", svg.rx := "3"),
      svg.path(svg.d := "M11 9v6.5a2 2 0 0 1-3.5 1.3M18 10.2a2.3 2.3 0 0 0-2.2-1.2c-1.2 0-2 .7-2 1.6 0 2.3 4.4 1.3 4.4 3.8 0 1-.9 1.8-2.3 1.8a2.6 2.6 0 0 1-2.4-1.3")))
    case _ => None
  }

  def label(language: ProgrammingLanguage): String = if language == SnapLanguage then "Snap!" else language.name
}
