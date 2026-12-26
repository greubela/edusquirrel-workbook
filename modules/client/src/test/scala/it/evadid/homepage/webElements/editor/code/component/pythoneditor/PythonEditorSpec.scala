package it.evadid.homepage.webElements.editor.code.component.pythoneditor

import it.evadid.homepage.webElements.editor.commits.{DraftCommits, TextDraft}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.homepage.webElements.editor.code.{component, EditorDomSuite}
import it.evadid.homepage.webElements.editor.code.eva.EvaTestContext

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.facades.CodeMirror
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorTab
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor
import it.evadid.workbook.session.user.{FractionalCodeEditorConfig, FractionalEditorMode}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic, UnsupportedReason}
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.project.ModuleIdPathBased
import it.evadid.vm.state.*
import org.scalajs.dom
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.timers.setTimeout
import com.raquo.airstream.ownership.ManualOwner
import scala.util.Try

/** The Python editor: one native CodeMirror instance bound to the central answer, with a plain-text fallback. */
class PythonEditorSpec extends EditorDomSuite {

  /** A native editor double recording what the Scala side asks of it. */
  private final class NativeEditor(val config: CodeMirror.EditorConfig) {
    val doc = Var(config.doc)
    val writes = Var(Vector.empty[String])
    val diagnostics = Var(Vector.empty[js.Dynamic])
    val runFlags = Var(Vector.empty[js.Dynamic])
    val destroyed = Var(false)
    /** Whether the reader can change the document: as created, then each change. */
    val readOnly = Var(Vector(config.readOnly))

    /** What the user types in the native editor. */
    def type_(text: String): Unit = {
      doc.set(text);
      config.onDocChange(text)
    }

    val handle: CodeMirror.CodeMirrorHandle = js.Dynamic.literal(
      getDoc = (() => doc.now()): js.Function0[String],
      setDoc = ((value: String) => {
        writes.update(_ :+ value);
        doc.set(value)
      }): js.Function1[String, Unit],
      setChangeMarks = ((_: js.Array[js.Object]) => ()): js.Function1[js.Array[js.Object], Unit],
      setLockedRanges = ((_: js.Array[js.Object]) => ()): js.Function1[js.Array[js.Object], Unit],
      setLineNotes = ((_: js.Array[js.Object]) => ()): js.Function1[js.Array[js.Object], Unit],
      setRunFlags = ((values: js.Array[js.Object]) => runFlags.set(values.toVector.map(_.asInstanceOf[js.Dynamic]))): js.Function1[js.Array[js.Object], Unit],
      setDiagnostics = ((values: js.Array[js.Object]) => diagnostics.set(values.toVector.map(_.asInstanceOf[js.Dynamic]))): js.Function1[js.Array[js.Object], Unit],
      setFirstLineNumber = ((_: Int) => ()): js.Function1[Int, Unit],
      setReadOnly = ((value: Boolean) => readOnly.update(_ :+ value)): js.Function1[Boolean, Unit],
      focus = (() => ()): js.Function0[Unit],
      destroy = (() => destroyed.set(true)): js.Function0[Unit]
    ).asInstanceOf[CodeMirror.CodeMirrorHandle]
  }

  private final class Fixture(source: String, sameSource: (String, String) => Boolean = _ == _,
      diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil), runFlags: Signal[Seq[CodeMirrorEditor.RunFlag]] = Val(Nil), shown: Boolean = false) {
    val text = Var(source)
    val created = Var(Vector.empty[NativeEditor])
    val ready = Var(Option.empty[Promise[CodeMirror.CodeMirrorHandle]])

    private def create(config: CodeMirror.EditorConfig): Future[CodeMirror.CodeMirrorHandle] = {
      val native = NativeEditor(config)
      created.update(_ :+ native)
      val promise = Promise[CodeMirror.CodeMirrorHandle]()
      ready.set(Some(promise))
      promise.future.map(_ => native.handle)
    }

    val editor = CodeMirrorEditor(if shown then CodeMirrorEditor.Content.Shown(text.signal, Val(true)) else CodeMirrorEditor.Content.Edited(TextDraft.into(text, sameSource), Val("loading"), Var(CodeMirrorEditorConfig.Default)), Python, diagnostics = diagnostics,
      createEditor = create, runFlags = runFlags)
    val close = mount(editor.getDomElement())

    def native: NativeEditor = created.now().last

    def loadNative(): Unit = ready.now().get.trySuccess(native.handle)

    def failNative(): Unit = ready.now().get.tryFailure(IllegalStateException("CodeMirror unavailable"))

    /** Completes the native editor once it is requested and waits until it replaces the fallback. */
    def nativeLoaded(): Future[Unit] = until(created.now().nonEmpty).map(_ => loadNative()).flatMap(_ => until(hidden(fallback)))
  }

  private def pause(millis: Int): Future[Unit] = {
    val done = Promise[Unit]();
    setTimeout(millis.toDouble)(done.success(()));
    done.future
  }

  private def until(condition: => Boolean, attempts: Int = 400): Future[Unit] =
    if condition then Future.unit
    else if attempts == 0 then Future.failed(AssertionError("condition not reached"))
    else pause(5).flatMap(_ => until(condition, attempts - 1))

  private def fallback = dom.document.querySelector(".code-mirror-editor__fallback").asInstanceOf[dom.html.TextArea]

  private def loading = dom.document.querySelector(".code-mirror-editor__loading").asInstanceOf[dom.html.Element]

  private def hidden(element: dom.Element): Boolean = element.hasAttribute("hidden")

  private def typeInFallback(text: String): Unit = {
    fallback.value = text
    fallback.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.Event)("input",
      js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
  }

  private def finish(close: () => Unit)(run: => Future[Unit]): Future[Unit] =
    Future.fromTry(Try(run)).flatten.transform { outcome => close(); outcome }

  test("until the native editor is bound to the answer, the fallback and the native editor show it read-only") {
    val fixture = Fixture("print(1)")
    finish(fixture.close) {
      assertEquals(fallback.value, "print(1)")
      assert(!hidden(fallback) && !hidden(loading))
      assert(fallback.readOnly, "nothing typed while loading can be replaced by the native editor")
      fixture.text.set("print(2)")
      assertEquals(fallback.value, "print(2)")
      until(fixture.created.now().nonEmpty).map { _ =>
        val native = fixture.native
        assertEquals(native.config.doc, "print(2)", "the native editor starts from the current answer")
        assertEquals(native.config.language, "python")
        assertEquals(native.readOnly.now(), Vector(true), "the native editor is created read-only")
        // An answer change while the native editor is created but not yet bound reaches it as it binds.
        fixture.text.set("print(3)")
        fixture.loadNative()
      }.flatMap(_ => until(hidden(fallback))).map { _ =>
        assert(hidden(loading))
        assertEquals(fixture.native.doc.now(), "print(3)")
        assertEquals(fixture.native.readOnly.now(), Vector(true, false), "editable once bound and synced")
      }
    }
  }

  test("native typing writes the answer and answer changes reach the native document exactly once") {
    val fixture = Fixture("x = 1")
    finish(fixture.close) {
      fixture.nativeLoaded().flatMap { _ =>
        val native = fixture.native
        native.type_("x = 2")
        assertEquals(fixture.text.now(), "x = 1", "the answer follows once typing pauses")
        until(fixture.text.now() == "x = 2").map { _ =>
          assertEquals(native.writes.now(), Vector.empty[String], "the user's own edit is not written back")
          fixture.text.set("x = 3")
          assertEquals(native.doc.now(), "x = 3")
          fixture.text.set("x = 3")
          assertEquals(native.writes.now(), Vector("x = 3"))
          assertEquals(fixture.created.now().size, 1, "answer changes never rebuild the editor")
        }
      }
    }
  }

  test("typing writes the answer once per pause, and at once when the editor loses focus or is unmounted") {
    val fixture = Fixture("x = 1")
    fixture.nativeLoaded().flatMap { _ =>
      val native = fixture.native
      native.type_("x = 2")
      native.type_("x = 23")
      assertEquals(fixture.text.now(), "x = 1", "keystrokes stay in the editor while typing")
      until(fixture.text.now() == "x = 23").map { _ =>
        native.type_("x = 4")
        dom.document.querySelector(".code-mirror-editor").dispatchEvent(js.Dynamic.newInstance(
          js.Dynamic.global.window.Event)("blur").asInstanceOf[dom.Event])
        assertEquals(fixture.text.now(), "x = 4", "leaving the editor writes the typed text")
        native.type_("x = 5")
        fixture.close()
        assertEquals(fixture.text.now(), "x = 5", "unmounting writes the typed text")
      }
    }
  }

  test("an equivalent document keeps the user's formatting in both directions") {
    val same = (a: String, b: String) => a.trim == b.trim
    val fixture = Fixture("y = 1", sameSource = same)
    finish(fixture.close) {
      fixture.nativeLoaded().map { _ =>
        fixture.native.type_("y = 1\n\n")
        assertEquals(fixture.text.now(), "y = 1", "an equivalent edit does not change the answer")
        fixture.text.set("  y = 1")
        assertEquals(fixture.native.doc.now(), "y = 1\n\n", "an equivalent answer does not overwrite the typed text")
      }
    }
  }

  test("typed text merges with an answer change that arrived while it was pending; on the same line typed text wins") {
    val fixture = Fixture("a = 1\n\nb = 1")
    fixture.nativeLoaded().flatMap { _ =>
      val native = fixture.native
      native.type_("a = 2\n\nb = 1")
      fixture.text.set("a = 1\n\nb = 3")
      assertEquals(native.doc.now(), "a = 2\n\nb = 3", "the outside change merges with the typed text")
      pause(DraftCommits.commitDelayMillis + 100).map { _ =>
        assertEquals(fixture.text.now(), "a = 2\n\nb = 3", "the typing pause writes the merged text")
        native.type_("a = 5\n\nb = 3")
        fixture.text.set("a = 9\n\nb = 3")
        fixture.close()
        assertEquals(fixture.text.now(), "a = 5\n\nb = 3", "typed text wins on the line both changed")
      }
    }.transform { outcome => Try(fixture.close()); outcome }
  }

  test("hiding the page writes the typed text at once") {
    val fixture = Fixture("x = 1")
    finish(fixture.close) {
      fixture.nativeLoaded().map { _ =>
        fixture.native.type_("x = 2")
        dom.document.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.Event)("visibilitychange",
          js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
        assertEquals(fixture.text.now(), "x = 2")
      }
    }
  }

  test("typing goes on over an answer change that equals the typed text") {
    val fixture = Fixture("x = 1")
    fixture.nativeLoaded().flatMap { _ =>
      val native = fixture.native
      native.type_("x = 2")
      // e.g. the same edit synchronized from another tab
      fixture.text.set("x = 2")
      native.type_("x = 23")
      pause(DraftCommits.commitDelayMillis + 100).map { _ =>
        assertEquals(fixture.text.now(), "x = 23", "the text typed afterwards is written")
      }
    }.transform { outcome => Try(fixture.close()); outcome }
  }

  test("a failed native load leaves the fallback editable and hides the loading notice") {
    val fixture = Fixture("print(1)")
    finish(fixture.close) {
      until(fixture.created.now().nonEmpty).map(_ => fixture.failNative()).flatMap(_ => until(hidden(loading))).map { _ =>
        assert(!hidden(fallback))
        assert(!fallback.readOnly)
        typeInFallback("print(3)")
      }.flatMap(_ => pause(DraftCommits.commitDelayMillis + 100)).map { _ =>
        assertEquals(fixture.text.now(), "print(3)", "written after the typing pause")
      }
    }
  }

  test("unmounting releases the native editor, also one that arrives late, and stops its writes") {
    val early = Fixture("a = 1")
    until(early.created.now().nonEmpty).flatMap { _ =>
      early.close()
      early.loadNative()
      until(early.native.destroyed.now()).map { _ =>
        early.native.type_("late")
        assertEquals(early.text.now(), "a = 1", "a released editor cannot write the answer")
      }
    }.flatMap { _ =>
      val mounted = Fixture("b = 1")
      mounted.nativeLoaded().map { _ =>
        mounted.close()
        assert(mounted.native.destroyed.now())
        mounted.native.type_("after unmount")
        assertEquals(mounted.text.now(), "b = 1")
      }
    }
  }

  test("code only shown follows its signal in a native editor that never becomes editable") {
    val fixture = Fixture("x = 1", shown = true)

    def plain = dom.document.querySelector(".code-mirror-display__fallback")

    finish(fixture.close) {
      until(fixture.created.now().nonEmpty).map(_ => fixture.loadNative()).flatMap(_ => until(hidden(plain))).map { _ =>
        fixture.text.set("x = 2")
        assertEquals(fixture.native.doc.now(), "x = 2")
        assert(fixture.native.readOnly.now().forall(identity), "the reader cannot change shown code")
      }
    }
  }

  test("conversion errors mark their line and column in the native editor, explained in the page language") {
    val marker = Var(Option.empty[Diagnostic])
    val text = "for\nfor x"
    val fixture = Fixture("for", diagnostics = marker.signal.map(_.toSeq.flatMap(CodeMirrorEditor.mark(_, text, "cannot convert"))))
    def failure(location: Option[CodeLocation]) = Diagnostic.unsupported("x", location, UnsupportedReason.NoSharedStatement)
    finish(fixture.close) {
      fixture.nativeLoaded().map { _ =>
        marker.set(Some(failure(Some(CodeLocation(ModuleIdPathBased("main.py"), SourceSpan(7, 8, 2, 2))))))
        val marked = fixture.native.diagnostics.now()
        assertEquals(marked.map(d => (d.line.asInstanceOf[Int], d.fromCh.asInstanceOf[Int], d.toCh.asInstanceOf[Int],
          d.severity.asInstanceOf[String], d.message.asInstanceOf[String])), Vector((2, 3, 4, "error", "cannot convert")))
        marker.set(Some(failure(None)))
        assertEquals(fixture.native.diagnostics.now(), Vector.empty[js.Dynamic], "an error without a position marks nothing")
        marker.set(None)
        assertEquals(fixture.native.diagnostics.now(), Vector.empty[js.Dynamic])
      }
    }
  }

  test("the run gutter receives the green flags; a click on a flag the native gutter renders runs that flag's main") {
    import it.evadid.homepage.webElements.editor.code.eva.program.ProgramRunState
    val source = "def main():\n    print(1)\n\nmain()\n"
    val main = ProgrammingStateConverter.mainEntries(ProgrammingStateTextBased.fromRaw(source, Python)).orThrow.head.path

    def flag(run: ProgramRunState.Shown) = CodeMirrorEditor.RunFlag(1, main, "Run this main method", run)

    val flags = Var(Seq(flag(ProgramRunState.Shown(runnable = true, Some("Committing rewrites: x"), None))))
    val fixture = Fixture(source, runFlags = flags.signal)
    val runs = Var(Vector.empty[StructurePath])
    val owner = ManualOwner()
    fixture.editor.mainRuns.foreach(path => runs.update(_ :+ path))(using owner)

    def clickFlag(line: Int): Unit = clickRunFlag(dom.document.querySelector(".code-mirror-editor"), line)

    /** The shown flags' line, tooltip, name, description, warning and whether they are disabled. */
    def shown = fixture.native.runFlags.now().map(flag => (flag.line.asInstanceOf[Int], flag.title.asInstanceOf[String],
      flag.label.asInstanceOf[String], flag.description.asInstanceOf[String], flag.warning.asInstanceOf[String], flag.disabled.asInstanceOf[Boolean]))

    finish(() => {
      owner.killSubscriptions();
      fixture.close()
    }) {
      fixture.nativeLoaded().map { _ =>
        val name = s"Run this main method: ${main.label}"
        assertEquals(shown, Vector((1, "Run this main method\nCommitting rewrites: x", name, "Committing rewrites: x", "Committing rewrites: x", false)))
        assert(fixture.native.runFlags.now().head.icon.asInstanceOf[String].endsWith("icons/flag.svg"), fixture.native.runFlags.now().head.icon)
        clickFlag(1)
        assertEquals(runs.now(), Vector(main))
        clickFlag(3)
        assertEquals(runs.now(), Vector(main), "a line without a flag runs nothing")
        // As Run: greyed out with the reason while what running executes cannot run, without one while it is analysed.
        flags.set(Seq(flag(ProgramRunState.Shown(runnable = false, None, Some("Your changes cannot be committed:\n• main")))))
        assertEquals(shown, Vector((1, "Your changes cannot be committed:\n• main", name, "Your changes cannot be committed:\n• main", "", true)))
        clickFlag(1)
        assertEquals(runs.now(), Vector(main), "a disabled flag runs nothing")
        flags.set(Seq(flag(ProgramRunState.Shown(runnable = false, None, None))))
        assertEquals(shown, Vector((1, "Run this main method", name, "", "", true)))
        clickFlag(1)
        assertEquals(runs.now(), Vector(main), "nor does one waiting for the analysis")
        flags.set(Nil)
        assertEquals(fixture.native.runFlags.now(), Vector.empty[js.Dynamic])
        clickFlag(1)
        assertEquals(runs.now(), Vector(main), "a removed flag runs nothing")
      }
    }
  }

  test("the Eva Python tab in Class Mode shows Python module code as text and stores edits as structured Python") {
    val tab = component.pythoneditor.PythonComponentLanguage.forEvaTab
    assertEquals(tab.language, Python)
    val answer = Var[ProgrammingState](ProgrammingState.fromRaw("print('raw')", Python))
    val close = mount(tab.content(EvaEditorTab.Binding(answer,
      Var(FractionalCodeEditorConfig(mode = FractionalEditorMode.Class)), EvaTestContext())).getDomElement())
    finish(close) {
      assertEquals(fallback.value, "print('raw')")
      typeInFallback("print('edited')")
      until(answer.now() == ProgrammingStateTextBased.fromRaw("print('edited')", Python)).map { _ =>
        val structured = ProgrammingStateTextBased.fromRaw("class A:\n    pass\n\nprint(1)", Python)
        answer.set(structured)
        assertEquals(fallback.value, "print(1)", "the module code's box")
        answer.set(ProgrammingState.fromRaw("int x = 1;", Java))
        assertEquals(fallback.value, ProgrammingStateTextBased.empty(Python).toString, "the outgoing editor shows only its inactive Python value")
        assertEquals(answer.now(), ProgrammingState.fromRaw("int x = 1;", Java): ProgrammingState)
      }
    }
  }
}
