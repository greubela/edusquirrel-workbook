
import it.evadid.homepage.control.startup.SitePages

import org.scalajs.dom

import scala.scalajs.js


/** Starts the site; a worker importing the module has no document and starts nothing. */
@main
def mainApp(): Unit =
  if (js.typeOf(js.Dynamic.global.selectDynamic("document")) != "undefined") {
    if (dom.document.readyState == "loading")
      dom.document.addEventListener("DOMContentLoaded", (_: dom.Event) => SitePages.start())
    else SitePages.start()
  }
