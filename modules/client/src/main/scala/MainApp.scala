
import it.evadid.homepage.control.startup.SitePages

import org.scalajs.dom

import scala.scalajs.js


@main
def mainApp(): Unit = {
  if (js.typeOf(js.Dynamic.global.selectDynamic("document")) == "undefined") {
    println("MainApp skipped: no document (worker/module import context).")
  } else if (dom.document.readyState == "loading") {
    dom.document.addEventListener("DOMContentLoaded", (_: dom.Event) => SitePages.start())
  } else SitePages.start()
}
