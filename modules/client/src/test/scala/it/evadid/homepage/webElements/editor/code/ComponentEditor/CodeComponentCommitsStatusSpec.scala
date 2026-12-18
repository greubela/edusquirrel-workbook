package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentCommits.Status
import it.evadid.homepage.webElements.editor.code.EvaEditor.CommitPreview
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

/** Which commit button the component editor shows: normalizing only while nothing waits to be committed. */
class CodeComponentCommitsStatusSpec extends FunSuite {
  private def preview(pending: Boolean) =
    CommitPreview(pending, analysed = true, ProgrammingState.fromRaw("print(1)", Python), Seq.empty, switchesView = false)

  test("a committed program that reading and writing changes offers normalizing") {
    assertEquals(Status.of(preview(pending = false), normalizable = true), Status.Normalize)
    assertEquals(Status.of(preview(pending = false)), Status.Committed)
  }

  test("pending drafts are committed before anything is normalized") {
    assertEquals(Status.of(preview(pending = true), normalizable = true), Status.Ready)
  }
}
