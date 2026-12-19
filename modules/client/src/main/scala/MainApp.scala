
<<<<<<< HEAD
import it.evadid.homepage.control.startup.{EvaEditorPageStartup, HomepageStartupLogic, SubmissionReviewStartup}
=======
import it.evadid.homepage.control.startup.{HomepageStartupLogic, SubmissionReviewStartup, WorkbookEditorStartup}
>>>>>>> origin/main
import it.evadid.homepage.ultrichdemo.UltrichDemoStartup

import org.scalajs.dom

import scala.scalajs.js


@main
def mainApp(): Unit = {
  if (js.typeOf(js.Dynamic.global.selectDynamic("document")) == "undefined") {
    println("MainApp skipped: no document (worker/module import context).")
  } else if (dom.document.readyState == "loading") {
    dom.document.addEventListener("DOMContentLoaded", (_: dom.Event) => startBrowserApp())
  } else startBrowserApp()
}

private def startBrowserApp(): Unit = {
  HomepageStartupLogic.preheat()
  if (UltrichDemoStartup.isThisPage) {
    UltrichDemoStartup.init()
  } else if (EvaEditorPageStartup.isThisPage) {
    EvaEditorPageStartup.init()
  } else if (SubmissionReviewStartup.isThisPage) {
    SubmissionReviewStartup.init()
  } else if (WorkbookEditorStartup.isThisPage) {
    WorkbookEditorStartup.init()
  } else {
    HomepageStartupLogic.initHomepage()
  }
}
