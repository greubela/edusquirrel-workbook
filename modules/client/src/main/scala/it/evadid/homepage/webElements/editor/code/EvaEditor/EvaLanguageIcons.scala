package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcons
import it.evadid.facades.BrowserLoading
import org.scalajs.dom

/** The languages' own logos, shipped as workbook assets: tabs remain usable without third-party image hosts.
  * Other icons are drawn inline by [[it.evadid.homepage.webElements.basic.UiIcons]].
  */
object EvaLanguageIcons {
  private def asset(path: String): UiIcons.Icon = svg.svg(
    svg.cls := "ui-icon", svg.viewBox := "0 0 24 24",
    svg.image(svg.xlinkHref := new dom.URL(path, BrowserLoading.siteRoot).href, svg.width := "24", svg.height := "24"))

  def python: UiIcons.Icon = asset("resources/icons/python.svg")
  def snap: UiIcons.Icon = asset("resources/icons/snap.svg")
}
