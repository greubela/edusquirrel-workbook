package it.evadid.homepage.webElements.editor.code.component

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.state.ProgrammingStateTextBased

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** An automatic commit while the code editor still holds typed text would write the committed text back into the editor
  * and drop what was typed since, with the cursor: it waits for the typed text instead.
  */
class CodeComponentCommitsTypingSpec extends UiDomSuite {
  private val commitDelay = 50

  private def later(milliseconds: Int): Future[Unit] = {
    val done = Promise[Unit]()
    js.timers.setTimeout(milliseconds)(done.success(()))
    done.future
  }

  test("no automatic commit while typed text waits to be written; the next draft commits once it is written") {
    val answer = Var(ProgrammingStateTextBased.fromRaw("x = 1\n", Python))
    val state = Var(CodeComponentEditorState.of(answer.now()))
    val typing = Var(true)
    val commits = CodeComponentCommits(state, answer, None, None, EventStream.empty, commitDelay, typing = () => typing.now())
    mountedAsync(div(commits.binders)) { _ =>
      state.update(_.withText("x = 2\n"))
      later(commitDelay * 6).flatMap { _ =>
        assertEquals(answer.now().moduleTexts.head.trim, "x = 1", "typed text still waits: nothing is committed")
        typing.set(false)
        state.update(_.withText("x = 23\n"))
        later(commitDelay * 6).map { _ =>
          assertEquals(answer.now().moduleTexts.head.trim, "x = 23", "written, the typed text commits after its pause")
        }
      }
    }
  }
}
