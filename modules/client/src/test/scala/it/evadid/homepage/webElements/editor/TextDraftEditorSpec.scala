package it.evadid.homepage.webElements.editor

import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.sync.UpdateImportance.{DEFAULT, MAJOR, MINOR}
import org.scalajs.dom

import scala.concurrent.ExecutionContext

/** A text field's draft and its commits into the answer. */
class TextDraftEditorSpec extends UiDomSuite {
  private given ExecutionContext = ExecutionContext.global

  test("typing stays a draft until a pause commits it as a step; leaving the field, a commit request and unmounting commit a MAJOR answer") {
    val essay = TextInteraction("draft-essay")
    inOpenWorkbookAsync(essay) {
      val answers = pageInfo.interactions
      def answer = answers.currentState(essay)
      val editor = TextDraftEditor(pageInfo, essay)
      val unmount = mount(editor.element)
      val area = editor.element.ref.asInstanceOf[dom.html.TextArea]
      typeInto(area, "Ein")
      assertEquals((answer.value, answer.updateImportance), ("", DEFAULT), "typing records nothing")
      eventually(answer.value == "Ein", "a pause commits the draft").map { _ =>
        assertEquals(answer.updateImportance, MINOR)
        dispatch(area, "blur")
        assertEquals((answer.value, answer.updateImportance), ("Ein", MAJOR), "leaving the field upgrades the automatic commit")
        typeInto(area, "Ein Satz")
        assert(answers.requestCommit(essay), "a commit request writes the draft")
        assertEquals((answer.value, answer.updateImportance), ("Ein Satz", MAJOR))
        typeInto(area, "mein Entwurf")
        answers.setStateFromUserInteraction(essay, "von außen", MAJOR)
        assertEquals(area.value, "mein Entwurf", "an outside change keeps a draft typed on the earlier answer")
        unmount()
        assertEquals((answer.value, answer.updateImportance), ("mein Entwurf", MAJOR), "unmounting commits the draft")
        val reopened = TextDraftEditor(pageInfo, essay)
        mounted(reopened.element) { root =>
          answers.setStateFromUserInteraction(essay, "zurückgesetzt", MAJOR)
          assertEquals(root.asInstanceOf[dom.html.TextArea].value, "zurückgesetzt", "without a draft the field follows the answer")
        }
      }
    }
  }
}
