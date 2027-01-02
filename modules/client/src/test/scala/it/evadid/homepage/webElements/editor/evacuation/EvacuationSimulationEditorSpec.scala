package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.webElements.editor.code.CanvasDomSuite
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.content.SimulatorMode
import it.evadid.workbook.interactions.evacuation.{EvacuationExperiment, EvacuationFloorPlan, EvacuationSimulationInteraction}
import it.evadid.workbook.session.user.{AllUserInfo, EvacuationEditorConfig, User, UserConfig, UserCredentials}
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future}

class EvacuationSimulationEditorSpec extends CanvasDomSuite {
  private given ExecutionContext = ExecutionContext.global

  override protected def jsdomGlobals: List[String] = super.jsdomGlobals ++ List("Comment", "Event", "HTMLCanvasElement", "HTMLImageElement")

  test("a run that plays over again can be recorded from its first end on") {
    // The playback settings belong to the page's user.
    val before = pageInfo.homepage.now().userInfo
    val settings = UserConfig.defaults(isLocalAccount = true).copy(evacuationConfig = EvacuationEditorConfig(playbackSpeed = 10, loop = true))
    pageInfo.homepage.change(_.copy(userInfo = Some(AllUserInfo(User.createAnonymous(), UserCredentials(signedBackendToken = None), settings))))
    val experiment = EvacuationExperiment(EvacuationFloorPlan.sketched("P...E"))
    val answer = Var(experiment)
    val interaction = EvacuationSimulationInteraction(ElementId("looped"), experiment)
    val editor = EvacuationSimulationEditor(pageInfo, interaction, answer, Some(SimulatorMode.Simulate))
    val page = div(editor.getDomElement(), div(children <-- editor.sideTabs.map(_.map(_.content(()).getDomElement()))))

    def words(key: String): String = EvacuationTab.textOf(pageInfo, key).observe(using unsafeWindowOwner).now()
    def button(key: String): dom.HTMLButtonElement = {
      val buttons = page.ref.querySelectorAll("button")
      (0 until buttons.length).map(buttons(_).asInstanceOf[dom.HTMLButtonElement])
        .find(found => found.title == words(key) || found.textContent == words(key)).getOrElse(fail(s"no button $key: ${page.ref.textContent}"))
    }
    def record = button("evacuationRecord")

    inOpenWorkbookAsync(interaction)(for {
      _ <- Future(mount(page))
      _ <- pollUntil(!button("evacuationPlay").disabled, page.ref.textContent)
      label = page.ref.querySelector("input[maxlength='80']").asInstanceOf[dom.HTMLInputElement]
      _ = label.value = "looped"
      _ = label.dispatchEvent(new dom.Event("input", new dom.EventInit { bubbles = true }))
      _ = assert(record.disabled, "nothing to record before the run was shown to its end")
      _ = button("evacuationPlay").click()
      _ <- pollUntil(button("evacuationNext").disabled, "the end")
      _ <- pollUntil(!button("evacuationNext").disabled, "the run plays over again")
      _ = assert(!record.disabled, "the run stays recordable while it plays again")
      _ = record.click()
      _ = assertEquals(answer.now().measurements.map(run => (run.label, run.steps)), Vector("looped" -> 4))
    } yield ()).andThen(_ => pageInfo.homepage.change(_.copy(userInfo = before)))
  }
}
