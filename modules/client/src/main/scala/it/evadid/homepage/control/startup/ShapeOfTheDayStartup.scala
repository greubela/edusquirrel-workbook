package it.evadid.homepage.control.startup

import it.evadid.core.util.time.LocalZone
import it.evadid.workbook.content.{ShapeOfTheDay, SiteEditor, SiteRoute}
import org.scalajs.dom
import org.scalajs.dom.URLSearchParams

/** The shape of the day's page (`homepage/shapeOfTheDay/`, [[ShapeOfTheDay]]) shows nothing of its own: it goes on to
  * the Eva page with the exercise of the day its query names ([[ShapeOfTheDay.addressFor]]), or with a free program
  * while no day is due. It replaces its address, so that going back skips it.
  */
object ShapeOfTheDayStartup {
  def init(): Unit = {
    val requested = Option(new URLSearchParams(dom.window.location.search).get(ShapeOfTheDay.DayParameter))
    val target = ShapeOfTheDay.addressFor(requested, LocalZone.today()).fold(SiteRoute.Editor(SiteEditor.Eva).href)(_.href)
    dom.window.location.replace(SitePages.url(target))
  }
}
