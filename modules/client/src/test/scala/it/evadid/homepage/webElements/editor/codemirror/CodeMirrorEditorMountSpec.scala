package it.evadid.homepage.webElements.editor.codemirror

import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.homepage.webElements.editor.code.EditorDomSuite

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.facades.CodeMirror

import scala.concurrent.{Future, Promise}
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class CodeMirrorEditorMountSpec extends EditorDomSuite {
  test("mount yields, updates gutter numbering without rebuilding and releases native handles") {
    val completed = Promise[Unit]()
    val remounted = Promise[Unit]()
    val renumbered = Promise[Unit]()
    val firstLine = Var(7)
    val rebuild = Var(0)
    val received = Var(List.empty[Boolean])
    val initialLines = Var(List.empty[Int])
    val lineUpdates = Var(Vector.empty[Int])
    val diagnosticRanges = Var(Vector.empty[(Int, Int, Int, Int)])
    val documentWrites = Var(0)
    val destroyed = Var(0)
    val createEditor: CodeMirror.EditorConfig => Future[CodeMirror.CodeMirrorHandle] = config =>
      Future.successful {
        received.update(_ :+ config.flowchart.nonEmpty)
        initialLines.update(_ :+ config.firstLineNumber)
        if (received.now().size == 3) completed.success(())
        if (received.now().size == 4) remounted.success(())
        val doc = Var(config.doc)
        js.Dynamic.literal(
          getDoc = (() => doc.now()): js.Function0[String],
          setDoc = ((value: String) => {
            documentWrites.update(_ + 1);
            doc.set(value)
          }): js.Function1[String, Unit],
          setChangeMarks = ((_: js.Array[js.Object]) => ()): js.Function1[js.Array[js.Object], Unit],
          setLockedRanges = ((_: js.Array[js.Object]) => ()): js.Function1[js.Array[js.Object], Unit],
          setLineNotes = ((_: js.Array[js.Object]) => ()): js.Function1[js.Array[js.Object], Unit],
          setRunFlags = ((_: js.Array[js.Object]) => ()): js.Function1[js.Array[js.Object], Unit],
          setDiagnostics = ((values: js.Array[js.Object]) => if config.language == it.evadid.core.datastructures.language.AppLanguage.Java then
            diagnosticRanges.set(values.toVector.map { value =>
              val diagnostic = value.asInstanceOf[js.Dynamic]
              (diagnostic.line.asInstanceOf[Int], diagnostic.endLine.asInstanceOf[Int],
                diagnostic.fromCh.asInstanceOf[Int], diagnostic.toCh.asInstanceOf[Int])
            })): js.Function1[js.Array[js.Object], Unit],
          setFirstLineNumber = ((value: Int) => if config.language == it.evadid.core.datastructures.language.AppLanguage.Java then {
            lineUpdates.update(_ :+ value)
            if value == 15 then renumbered.trySuccess(())
            ()
          }): js.Function1[Int, Unit],
          setReadOnly = ((_: Boolean) => ()): js.Function1[Boolean, Unit],
          focus = (() => ()): js.Function0[Unit],
          destroy = (() => {
            destroyed.update(_ + 1)
          }): js.Function0[Unit]
        ).asInstanceOf[CodeMirror.CodeMirrorHandle]
      }
    val mounts = List((Python, false), (Python, true), (Java, true)).map { (language, enabled) =>
      val editor = CodeMirrorEditor(CodeMirrorEditor.Content.Edited(TextDraft.into(Var(if language == Java then "int value = 1;\nvalue++;" else "print(1)")),
        Val("loading"), Val(enabled)), language, createEditor = createEditor,
        diagnostics = Val(if language == Java then Seq(CodeMirrorEditor.Diagnostic(2, Some(2), Some(0), Some(5))) else Nil),
        firstLineNumber = if language == Java then firstLine.signal else Val(1))
      mount(if language == Python && !enabled then div(child <-- rebuild.signal.map(_ => editor.getDomElement()))
      else editor.getDomElement())
    }
    assertEquals(received.now(), Nil, "even a cached facade is not mounted synchronously")
    completed.future.flatMap { _ =>
      assertEquals(received.now(), List(false, true, true), "Python and Java with a flowchart source get a gutter")
      assertEquals(initialLines.now(), List(1, 1, 7))
      firstLine.set(15)
      renumbered.future.flatMap { _ =>
        assertEquals(lineUpdates.now().last, 15)
        assertEquals(documentWrites.now(), 0)
        assertEquals(diagnosticRanges.now(), Vector((2, 2, 0, 5)))
        assertEquals(received.now().size, 3)
        assertEquals(destroyed.now(), 0)
        rebuild.update(_ + 1)
        remounted.future.map { _ =>
          assertEquals(received.now(), List(false, true, true, false))
        }
      }
    }.transform { result =>
      mounts.foreach(close => close())
      assertEquals(destroyed.now(), 4)
      result
    }
  }

  test("shown code charts its flowchart while the reader shows it, and says the messages of the line the cursor moves to") {
    val flowchart = Var(false)
    val received = Var(List.empty[Boolean])
    val moveTo = Var(Option.empty[Int => Unit])
    val createEditor: CodeMirror.EditorConfig => Future[CodeMirror.CodeMirrorHandle] = config =>
      Future.successful {
        received.update(_ :+ config.flowchart.nonEmpty)
        moveTo.set(Some(config.onFocusAt))
        val ignore: js.Function1[js.Any, Unit] = _ => ()
        js.Dynamic.literal(getDoc = (() => config.doc): js.Function0[String], setDoc = ignore, setChangeMarks = ignore,
          setLockedRanges = ignore, setLineNotes = ignore, setRunFlags = ignore, setDiagnostics = ignore,
          setFirstLineNumber = ignore, setReadOnly = ignore, focus = (() => ()): js.Function0[Unit],
          destroy = (() => ()): js.Function0[Unit]).asInstanceOf[CodeMirror.CodeMirrorHandle]
      }
    val editor = CodeMirrorEditor(CodeMirrorEditor.Content.Shown(Val("a = 1\nprint(b)"), flowchart.signal), Python, createEditor = createEditor,
      lineNotes = Val(Seq(CodeMirrorEditor.Diagnostic(2, message = "unknown b"))))
    val element = editor.getDomElement()
    val close = mount(element)

    def said = element.ref.querySelector("[role=status]").textContent

    pollUntil(received.now().nonEmpty).flatMap { _ =>
      assertEquals(received.now(), List(false), "no gutter while the reader hides the flowchart")
      assertEquals(said, "")
      moveTo.now().foreach(_(7))
      assertEquals(said, "unknown b")
      flowchart.set(true)
      pollUntil(received.now().size == 2)
    }.map { _ =>
      assertEquals(received.now(), List(false, true), "the gutter once the reader shows it")
    }.transform { result =>
      close()
      result
    }
  }
}
