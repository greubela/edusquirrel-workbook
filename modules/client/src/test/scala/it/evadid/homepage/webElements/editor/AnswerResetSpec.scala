package it.evadid.homepage.webElements.editor

import it.evadid.workbook.abstractions.ElementId

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import org.scalajs.dom

import java.time.Instant

/** An editor's Reset returns the answer to the exercise's start through its history. */
class AnswerResetSpec extends UiDomSuite {
  test("Reset restores the default as a step of the history, which «latest» undoes; it is disabled at the default") {
    val essay = TextInteraction(ElementId("reset-essay"))
    inOpenWorkbook(essay) {
      val answers = pageInfo.interactions
      mounted(AnswerReset.of(answers, essay).button(Val("Reset"))) { root =>
        val reset = root.asInstanceOf[dom.html.Button]
        assert(isDisabled(reset), "nothing to reset at the default")
        answers.setStateFromUserInteraction(essay, "geschrieben", MAJOR, Instant.now().minusSeconds(1))
        assert(!isDisabled(reset))
        click(reset)
        assertEquals(answers.currentState(essay).value, "")
        assert(isDisabled(reset))
        answers.navigate(essay, _.latest, Instant.now().plusSeconds(1))
        assertEquals(answers.currentState(essay).value, "geschrieben", "the reset is a return that «latest» undoes")
      }
    }
  }
}
