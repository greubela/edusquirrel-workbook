package it.evadid.homepage.webElements.editor

import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.workbook.abstractions.ElementId

import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.sync.UpdateImportance.{DEFAULT, MAJOR, MINOR}

import com.raquo.airstream.ownership.ManualOwner

import scala.concurrent.{ExecutionContext, Future, Promise}

/** A text field's draft and its commits into the answer. */
class TextDraftEditorSpec extends UiDomSuite {
  private given ExecutionContext = ExecutionContext.global

  /** Answers of the same millisecond are ordered by their random IDs ([[it.evadid.workbook.history.InteractionHistory.latest]]),
    * so each step that must come later waits for the clock. */
  private def nextMillisecond(): Future[Unit] = {
    val waited = Promise[Unit]()
    scala.scalajs.js.timers.setTimeout(2)(waited.success(()))
    waited.future
  }

  test("typing stays a draft until a pause commits it as a step; leaving the field, a commit request and unmounting commit a MAJOR answer; typed text wins over an outside change of its line; the settled text follows commits and outside changes, not keystrokes") {
    val essay = TextInteraction(ElementId("draft-essay"))
    inOpenWorkbookAsync(essay) {
      val answers = pageInfo.interactions

      def answer = answers.currentState(essay)

      val editor = TextDraftEditor(pageInfo, TextDraft.ofAnswer(pageInfo.interactions, essay, identity, (_, typed) => typed))
      val unmount = mount(editor.element)
      val area = editor.field.ref
      val owner = new ManualOwner
      val settled = editor.draft.settled.observe(using owner)
      typeInto(area, "Ein")
      assertEquals((answer.value, answer.updateImportance), ("", DEFAULT), "typing records nothing")
      assertEquals(settled.now(), "", "typing does not settle")
      pollUntil(answer.value == "Ein", "a pause commits the draft").map { _ =>
        assertEquals(answer.updateImportance, MINOR)
        assertEquals(settled.now(), "Ein", "the pause settles what was typed")
        dispatch(area, "blur")
        assertEquals((answer.value, answer.updateImportance), ("Ein", MAJOR), "leaving the field upgrades the automatic commit")
      }.flatMap(_ => nextMillisecond()).map { _ =>
        typeInto(area, "Ein Satz")
        assert(answers.requestCommit(essay), "a commit request writes the draft")
        assertEquals((answer.value, answer.updateImportance), ("Ein Satz", MAJOR))
      }.flatMap(_ => nextMillisecond()).map { _ =>
        typeInto(area, "Entwurf")
        answers.setStateFromUserInteraction(essay, "von außen", MAJOR)
        assertEquals(area.value, "Entwurf", "typed text wins over an outside change of the same line")
      }.flatMap(_ => nextMillisecond()).map { _ =>
        dispatch(area, "blur")
        assertEquals(answer.value, "Entwurf")
      }.flatMap(_ => nextMillisecond()).map { _ =>
        answers.setStateFromUserInteraction(essay, "noch einmal", MAJOR)
        assertEquals(area.value, "noch einmal", "without a draft the field follows the answer")
        assertEquals(settled.now(), "noch einmal", "an outside change settles at once")
      }.andThen(_ => owner.killSubscriptions()).flatMap(_ => nextMillisecond()).map { _ =>
        typeInto(area, "mein Entwurf")
        unmount()
        assertEquals((answer.value, answer.updateImportance), ("mein Entwurf", MAJOR), "unmounting commits the draft")
        val reopened = TextDraftEditor(pageInfo, TextDraft.ofAnswer(pageInfo.interactions, essay, identity, (_, typed) => typed))
        mounted(reopened.element) { _ =>
          answers.setStateFromUserInteraction(essay, "zurückgesetzt", MAJOR)
          assertEquals(reopened.field.ref.value, "zurückgesetzt", "without a draft the field follows the answer")
        }
      }
    }
  }
}
