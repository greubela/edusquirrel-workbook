package it.evadid.homepage.webElements.editor.code.component

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.state.ProgrammingStateTextBased

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** Drafts commit as soon as they change; a commit computed while the code editor holds typed text it has not written
  * yet is dropped (written, it would replace what the editor shows and drop what was typed since, with the cursor).
  */
class CodeComponentCommitsTypingSpec extends UiDomSuite {
  /** Long enough for a commit computed in a Future to be written. */
  private val settle = 300

  private def later(milliseconds: Int): Future[Unit] = {
    val done = Promise[Unit]()
    js.timers.setTimeout(milliseconds)(done.success(()))
    done.future
  }

  test("a commit computed while typed text waits is dropped; the next draft commits at once") {
    val answer = Var(ProgrammingStateTextBased.fromRaw("x = 1\n", Python))
    val state = Var(CodeComponentEditorState.of(answer.now()))
    val typing = Var(true)
    val commits = CodeComponentCommits(state, answer, None, None, EventStream.empty, typing = () => typing.now())
    mountedAsync(div(commits.binders)) { _ =>
      state.update(_.withText("x = 2\n"))
      later(settle).flatMap { _ =>
        assertEquals(answer.now().moduleTexts.head.trim, "x = 1", "typed text still waits: nothing is committed")
        typing.set(false)
        state.update(_.withText("x = 23\n"))
        later(settle).map { _ =>
          assertEquals(answer.now().moduleTexts.head.trim, "x = 23", "written, the typed text commits without a further pause")
        }
      }
    }
  }
}
