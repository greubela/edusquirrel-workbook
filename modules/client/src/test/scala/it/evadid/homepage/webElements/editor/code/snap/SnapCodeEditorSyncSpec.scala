package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured}
import it.evadid.vm.state.snap.SnapGeneratedImages

import com.raquo.airstream.ownership.{ManualOwner, Owner}
import com.raquo.laminar.api.L.*
import com.raquo.airstream.state.Var
import it.evadid.core.datastructures.language.AppLanguage.*
import SnapProjectBindingSpec.FakeNative
import org.scalajs.dom
import org.scalajs.dom.html.Canvas
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.facades.Snap
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.core.util.logging.derived.PrintToStdLogger
import it.evadid.core.util.logging.Logger

class SnapCodeEditorSyncSpec extends EditorDomSuite {
  private val logger = Logger.withNameAndPrefixes(Some("test"), PrintToStdLogger.printNothing)

  private def withKeyboard(test: Snap.KeyboardInput => Unit): Unit = {
    val keyboard = dom.document.createElement("textarea").asInstanceOf[Snap.KeyboardInput]
    keyboard.id = "morphic_keyboard"
    dom.document.body.appendChild(keyboard)
    try test(keyboard)
    finally keyboard.remove()
  }

  private class RecordingImpl extends SnapCodeEditorImpl {
    override def publishProjectChanges(): Unit = flushPendingProjectChanges()

    val languages = Var(List.empty[HumanLanguage])

    override def changeLanguage(language: HumanLanguage): Unit = languages.update(_ :+ language)

    var project: Option[Var[Option[ProgrammingStateSnapStructured]]] = None
    var current: Option[String] = None
    var previewed = List.empty[String]
    var renders = 0
    var flushes = 0
    var librariesCleared = 0

    override def renderEditorInto(project: Var[Option[ProgrammingStateSnapStructured]], canvas: Canvas,
        config: SnapCodeEditorConfig)(using owner: Owner): Unit = {
      renders += 1
      this.project = Some(project)
      current = project.now().map(_.toSnapXml)
    }

    override def renderPreviewInto(xml: String, canvas: Canvas, config: SnapCodeEditorConfig): Unit = {
      previewed = previewed :+ xml
    }

    override def flushPendingProjectChanges(): Unit = {
      flushes += 1
    }

    override def startWorldCycles(): Unit = ()

    override def pauseWorldCycles(): Unit = ()

    override def removeAllLibraries(includeDefaultLibraries: Boolean): Unit = {
      librariesCleared += 1
    }

    override def destroy(): Unit = ()
  }

  private def model(xml: String) = SnapProjectBinding.typed(xml)

  private def snapEditor(state: Var[ProgrammingState], impl: SnapCodeEditorImpl, language: Signal[HumanLanguage] = Val(English)) =
    SnapCodeEditor(logger, state, SnapCodeEditorConfig.Testing, impl, Val("loading"), language)

  private def snapPreview(state: Var[ProgrammingState], impl: SnapCodeEditorImpl, language: Signal[HumanLanguage] = Val(English)) =
    SnapPreviewEditor(state.signal, SnapCodeEditorConfig.Testing, impl, language)

  test("the editor binds the answer as its Snap project and drops writes once it is no longer Snap") {
    val state = Var[ProgrammingState](ProgrammingStateSnapStructured.mini)
    val impl = new RecordingImpl
    val editor = snapEditor(state, impl)
    val owner = new ManualOwner
    try {
      editor.mountEditorInto(null, owner)
      assertEquals(impl.renders, 1)
      val project = impl.project.get
      val edited = model("<project>edited</project>")
      project.set(Some(edited))
      assertEquals(state.now(), edited)
      val python = ProgrammingState.fromRaw("forward(10)", Python)
      state.set(python)
      assertEquals(project.now(), None)
      project.set(Some(edited))
      assertEquals(state.now(), python)
    } finally owner.killSubscriptions()
  }

  test("preview rendering preserves the shared keyboard draft, selection and style") {
    withKeyboard { keyboard =>
      keyboard.value = "12345"
      keyboard.setSelectionRange(1, 4, "backward")
      keyboard.style.cssText = "position: absolute; top: 23px; left: 41px; font-size: 18px; opacity: 0;"
      val style = keyboard.style.cssText
      val world = js.Dynamic.literal()
      keyboard.asInstanceOf[js.Dynamic].updateDynamic("world")(world)
      keyboard.focus()
      val result = SnapPreviewRenderer.preserveKeyboardState {
        keyboard.value = ""
        keyboard.style.top = "0px"
        keyboard.style.left = "0px"
        "rendered"
      }
      assertEquals(result, "rendered")
      assertEquals(keyboard.value, "12345")
      assertEquals(keyboard.selectionStart, 1)
      assertEquals(keyboard.selectionEnd, 4)
      assertEquals(keyboard.selectionDirection, "backward")
      assertEquals(keyboard.style.cssText, style)
      assert(keyboard.asInstanceOf[js.Dynamic].selectDynamic("world") eq world)
      assert(dom.document.activeElement eq keyboard)
    }
  }

  test("preview rendering restores keyboard state when rendering fails") {
    withKeyboard { keyboard =>
      keyboard.value = "9876"
      keyboard.setSelectionRange(2, 3, "forward")
      keyboard.style.cssText = "position: absolute; top: 19px; left: 53px;"
      val style = keyboard.style.cssText
      val error = new IllegalStateException("preview failed")
      val thrown = intercept[IllegalStateException] {
        SnapPreviewRenderer.preserveKeyboardState {
          keyboard.value = ""
          keyboard.style.cssText = ""
          throw error
        }
      }
      assert(thrown eq error)
      assertEquals(keyboard.value, "9876")
      assertEquals(keyboard.selectionStart, 2)
      assertEquals(keyboard.selectionEnd, 3)
      assertEquals(keyboard.selectionDirection, "forward")
      assertEquals(keyboard.style.cssText, style)
    }
  }

  test("preview rendering also works without an existing keyboard") {
    assertEquals(dom.document.getElementById("morphic_keyboard"), null)
    val keyboard = dom.document.createElement("textarea").asInstanceOf[dom.HTMLTextAreaElement]
    keyboard.id = "morphic_keyboard"
    try {
      val result = SnapPreviewRenderer.preserveKeyboardState {
        dom.document.body.appendChild(keyboard)
        keyboard.value = "preview keyboard"
        "rendered"
      }
      assertEquals(result, "rendered")
      assertEquals(dom.document.getElementById("morphic_keyboard"), keyboard)
      assertEquals(keyboard.value, "preview keyboard")
    } finally keyboard.remove()
  }

  test("closing an editor before the Snap runtime loads does not touch Process") {
    new SnapMorphicSession().pauseWorldCycles()
  }

  test("empty-canvas diagnostics distinguish real blocks from empty project containers") {
    assert(!CanvasVisibility.looksLikeProgramWithBlocks("<project><scenes><scene><stage><sprites><sprite><scripts></scripts></sprite></sprites></stage></scene></scenes></project>"))
    // An empty program still shows its green-flag hat.
    assert(CanvasVisibility.looksLikeProgramWithBlocks(ProgrammingStateSnapStructured.empty.toSnapXml))
    assert(CanvasVisibility.looksLikeProgramWithBlocks(ProgrammingStateSnapStructured.mini.toSnapXml))
    assert(CanvasVisibility.looksLikeProgramWithBlocks("<scripts><custom-block s=\"example\"/></scripts>"))
    assert(!CanvasVisibility.looksLikeProgramWithBlocks("<blocks><block-definition s=\"example\"/></blocks>"))
  }

  /** A runtime whose readiness the test grants or fails (requests in order). */
  private class DeferredImpl extends RecordingImpl {
    val pending = Var(List.empty[Promise[Unit]])

    override def ready(language: HumanLanguage): Future[Unit] = {
      val request = Promise[Unit]()
      pending.update(_ :+ request)
      request.future
    }

    def release(): Future[Unit] = {
      val waiting = pending.now()
      pending.set(Nil)
      waiting.foreach(_.trySuccess(()))
      settle()
    }

    def failFirst(error: Throwable): Future[Unit] = {
      pending.now().headOption.foreach(_.tryFailure(error))
      pending.update(_.drop(1))
      settle()
    }
  }

  /** Gives ready previews time for their turns ([[it.evadid.homepage.webElements.basic.PreviewTurns]]), each a few
    * browser tasks later. Only for checking that nothing more happens: wait for an expected change with `eventually`.
    */
  private def settle(): Future[Unit] = {
    val done = Promise[Unit]()
    js.timers.setTimeout(20)(done.success(()))
    done.future
  }

  private def withRoot(test: dom.html.Div => Future[Unit]): Future[Unit] = {
    val container = dom.document.createElement("div").asInstanceOf[dom.html.Div]
    dom.document.body.appendChild(container)
    test(container).andThen(_ => container.remove())
  }

  test("text edits retain their exact source without rebuilding an identical block preview") {
    val java = "public class Drawing { static void line(int size) { Turtle.forward(size); } " +
      "public static void main(String[] args) { line(30); } }"
    val python = ProgrammingState.fromRaw(java, Java, KnownDependencies.libraries).toPythonCode
    List[(String, String => ProgrammingState)](
      java -> ((code: String) => ProgrammingState.fromRaw(code, Java, KnownDependencies.libraries)),
      python -> ((code: String) => ProgrammingState.fromRaw(code, Python, KnownDependencies.libraries))
    ).foldLeft(Future.unit) { case (previous, (source, wrap)) => previous.flatMap(_ => withRoot { container =>
      val initial = wrap(source)
      val state = Var[ProgrammingState](initial)
      val impl = new RecordingImpl
      val owner = new ManualOwner
      var received = List.empty[ProgrammingState]
      state.signal.foreach(next => received = received :+ next)(using owner)
      val mounted = render(container, snapPreview(state, impl).getDomElement())
      pollUntil(impl.previewed.nonEmpty, "the preview draws on its turn").map { _ =>
        val canvas = container.querySelector("canvas")
        val drafts = List("\n", "\r\n\t ", "\n\n  ").map(suffix => wrap(source + suffix))
        drafts.foreach { draft =>
          assertEquals(draft.toSnapXml, initial.toSnapXml)
          state.set(draft)
          assert(container.querySelector("canvas") eq canvas)
          assertEquals(state.now(), draft)
          assertEquals(ProgrammingState.serializer.deserialize(
            ProgrammingState.serializer.serialize(state.now())), draft)
        }
        assertEquals(impl.previewed, List(initial.toSnapXml))
        assertEquals(received, initial :: drafts)
      }.andThen { _ =>
        mounted.unmount()
        owner.killSubscriptions()
      }
    })
    }
  }

  test("invalid drafts remove the old preview and restoring its source renders it again") {
    withRoot { container =>
      val initial = ProgrammingStateSnapStructured.mini
      val state = Var[ProgrammingState](initial)
      val impl = new RecordingImpl
      val mounted = render(container, snapPreview(state, impl).getDomElement())
      val canvas = container.querySelector("canvas")
      val invalid = ProgrammingState.fromRaw("public class Drawing {\r\n\t", Java)
      settle().flatMap { _ =>
          state.set(invalid)
          assertEquals(container.querySelector("canvas"), null)
          assert(container.textContent.contains("Preview unavailable for this draft."))
          assertEquals(state.now(), invalid)
          state.set(initial)
          assert(!(container.querySelector("canvas") eq canvas))
          pollUntil(impl.previewed.size >= 2, "the restored preview waits for its turn")
        }.map(_ => assertEquals(impl.previewed, List(initial.toSnapXml, initial.toSnapXml)))
        .andThen(_ => mounted.unmount())
    }
  }

  test("identical pending previews share readiness and ignore invalidated mounts") {
    withRoot { container =>
      val initial = ProgrammingStateSnapStructured.mini
      val state = Var[ProgrammingState](initial)
      val impl = new DeferredImpl
      val preview = snapPreview(state, impl)
      val first = render(container, preview.getDomElement())
      val canvas = container.querySelector("canvas")
      for (_ <- 1 to 5) state.set(initial.copy())
      assert(container.querySelector("canvas") eq canvas)
      assertEquals(impl.pending.now().size, 1)
      state.set(ProgrammingState.fromRaw("public class Drawing {", Java))
      impl.release().flatMap { _ =>
        assertEquals(impl.previewed, Nil)
        state.set(initial)
        first.unmount()
        impl.release()
      }.flatMap { _ =>
        assertEquals(impl.previewed, Nil)
        state.set(ProgrammingStateSnapStructured.empty)
        val second = render(container, preview.getDomElement())
        impl.release().map(_ => assertEquals(impl.previewed, List(ProgrammingStateSnapStructured.empty.toSnapXml)))
          .andThen(_ => second.unmount())
      }
    }
  }

  test("pending previews render only the latest mounted state after runtime readiness") {
    withRoot { container =>
      val initial = ProgrammingStateSnapStructured.mini
      val state = Var[ProgrammingState](initial)
      val impl = new DeferredImpl
      val mounted = render(container, snapPreview(state, impl).getDomElement())
      assertEquals(impl.previewed, Nil)
      state.set(ProgrammingStateSnapStructured.empty)
      impl.release().flatMap { _ =>
        assertEquals(impl.previewed, List(ProgrammingStateSnapStructured.empty.toSnapXml))
        state.set(initial)
        mounted.unmount()
        impl.release()
      }.map(_ => assertEquals(impl.previewed, List(ProgrammingStateSnapStructured.empty.toSnapXml)))
    }
  }

  test("destroying an uninitialized native editor does not access the unloaded Snap runtime") {
    assert(js.isUndefined(js.Dynamic.global.globalThis.selectDynamic("SpriteMorph")))
    val impl = new SnapMorphicSession()
    impl.destroy()
    impl.destroy()
  }

  test("closing and reopening while Snap loads mounts only the current canvas") {
    withRoot { container =>
      val state = Var[ProgrammingState](ProgrammingStateSnapStructured.mini)
      val impl = new DeferredImpl
      val editor = snapEditor(state, impl)
      val first = render(container, editor.getDomElement())
      first.unmount()
      val second = render(container, editor.getDomElement())
      state.set(ProgrammingStateSnapStructured.empty)
      impl.release().map { _ =>
        assertEquals(impl.renders, 1)
        assertEquals(impl.current, Some(ProgrammingStateSnapStructured.empty.toSnapXml))
      }.andThen(_ => second.unmount())
    }
  }

  test("runtime failures produce a visible preview error and allow a later state to recover") {
    withRoot { container =>
      val state = Var[ProgrammingState](ProgrammingStateSnapStructured.mini)
      val impl = new DeferredImpl
      val mounted = render(container, snapPreview(state, impl).getDomElement())
      impl.failFirst(new IllegalStateException("runtime failed")).flatMap { _ =>
          assert(container.querySelector("[role=alert]").textContent.contains("runtime failed"))
          state.set(ProgrammingStateSnapStructured.mini.copy())
          impl.release()
        }.flatMap { _ =>
          assertEquals(container.querySelector("[role=alert]"), null)
          assertEquals(impl.previewed, List(ProgrammingStateSnapStructured.mini.toSnapXml))
          state.set(ProgrammingStateSnapStructured.empty)
          impl.failFirst(new IllegalStateException("another failure"))
        }.flatMap { _ =>
          state.set(ProgrammingState.fromRaw("public class Drawing {", Java))
          assertEquals(container.querySelector("[role=alert]"), null)
          assert(container.textContent.contains("Preview unavailable for this draft."))
          state.set(ProgrammingStateSnapStructured.mini)
          impl.release()
        }.map(_ => assertEquals(impl.previewed, List.fill(2)(ProgrammingStateSnapStructured.mini.toSnapXml)))
        .andThen(_ => mounted.unmount())
    }
  }

  test("leaving the native keyboard publishes pending edits before another control reads the answer") {
    withRoot { container =>
      val state = Var[ProgrammingState](ProgrammingStateSnapStructured.mini)
      val impl = new RecordingImpl
      val editor = snapEditor(state, impl)
      val mounted = render(container, editor.getDomElement())
      try withKeyboard { keyboard =>
        container.querySelector(".be-program-snap-renderer--editor").appendChild(keyboard)
        keyboard.dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.Event)("blur").asInstanceOf[dom.Event])
        assertEquals(impl.flushes, 1)
      } finally mounted.unmount()
      Future.unit
    }
  }

  test("the editor observes the language signal without remounting or changing the answer") {
    withRoot { container =>
      val initial = ProgrammingStateSnapStructured.mini
      val state = Var[ProgrammingState](initial)
      val language = Var[HumanLanguage](German)
      val impl = new RecordingImpl
      val editor = snapEditor(state, impl, language.signal)
      val mounted = render(container, editor.getDomElement())
      settle().flatMap { _ =>
        assertEquals(impl.languages.now(), List(German))
        language.set(French)
        settle()
      }.flatMap { _ =>
        language.set(French)
        language.set(English)
        settle()
      }.flatMap { _ =>
        assertEquals(impl.languages.now(), List(German, French, English))
        assertEquals(impl.renders, 1)
        assertEquals(state.now(), initial)
        mounted.unmount()
        language.set(Spanish)
        settle()
      }.map(_ => assertEquals(impl.languages.now(), List(German, French, English)))
    }
  }

  test("an unchanged project gets a fresh preview when the language changes") {
    withRoot { container =>
      val initial = ProgrammingStateSnapStructured.mini
      val state = Var[ProgrammingState](initial)
      val language = Var[HumanLanguage](German)
      val impl = new RecordingImpl
      val mounted = render(container, snapPreview(state, impl, language.signal).getDomElement())
      val original = container.querySelector("canvas")
      pollUntil(impl.previewed.nonEmpty, "the preview draws on its turn").flatMap { _ =>
        language.set(Russian)
        assert(!(container.querySelector("canvas") eq original))
        pollUntil(impl.previewed.size >= 2, "the fresh preview draws on its turn")
      }.flatMap { _ =>
        assertEquals(impl.languages.now(), List(German, Russian))
        assertEquals(impl.previewed, List(initial.toSnapXml, initial.toSnapXml))
        assertEquals(state.now(), initial)
        val russian = container.querySelector("canvas")
        language.set(Russian)
        assert(container.querySelector("canvas") eq russian)
        mounted.unmount()
        language.set(English)
        settle()
      }.map(_ => assertEquals(impl.languages.now(), List(German, Russian)))
    }
  }

  test("late dictionaries cannot render an outdated editor language or update a closed mount") {
    withRoot { container =>
      val state = Var[ProgrammingState](ProgrammingStateSnapStructured.mini)
      val language = Var[HumanLanguage](German)
      val impl = new DeferredImpl
      val editor = snapEditor(state, impl, language.signal)
      val mounted = render(container, editor.getDomElement())
      language.set(Spanish)
      impl.release().flatMap { _ =>
        assertEquals(impl.languages.now(), List(Spanish))
        assertEquals(impl.renders, 1)
        language.set(French)
        mounted.unmount()
        impl.release()
      }.map(_ => assertEquals(impl.languages.now(), List(Spanish)))
    }
  }

  test("late dictionaries cannot repaint an outdated preview language") {
    withRoot { container =>
      val initial = ProgrammingStateSnapStructured.mini
      val state = Var[ProgrammingState](initial)
      val language = Var[HumanLanguage](German)
      val impl = new DeferredImpl
      val mounted = render(container, snapPreview(state, impl, language.signal).getDomElement())
      language.set(Ukrainian)
      impl.release().map { _ =>
        assertEquals(impl.languages.now(), List(Ukrainian))
        assertEquals(impl.previewed, List(initial.toSnapXml))
      }.andThen(_ => mounted.unmount())
    }
  }

  test("the typed interaction view publishes only meaningful changes and excludes generated media") {
    val xml = "<project><stage name='Turtle' tempo='60'><scripts><script><block s='forward'><l>10</l></block></script></scripts></stage></project>"
    val source = ProgrammingState.fromRaw(xml, SnapLanguage)
    val state = Var[ProgrammingState](source)
    val impl = new RecordingImpl
    val editor = snapEditor(state, impl)
    val changes = Var(List.empty[ProgrammingState])
    val owner = new ManualOwner
    state.signal.changes.foreach(value => changes.update(_ :+ value))(using owner)
    try {
      editor.mountEditorInto(null, owner)
      val native = FakeNative()
      native.xml = Some(xml)
      val binding = SnapProjectBinding(impl.project.get, native)
      binding.opened(impl.project.get.now().get)
      binding.observe(owner)
      val cosmetic = xml.replace("name='Turtle' tempo='60'", "tempo=\"60\" name=\"Turtle\"")
        .replace("</project>", "<thumbnail>huge</thumbnail></project>")
      native.xml = Some(cosmetic)
      binding.publish()
      assertEquals(changes.now(), Nil)
      assertEquals(state.now(), source)
      val next = cosmetic.replace("<l>10</l>", "<l>20</l>")
      native.xml = Some(next)
      binding.publish()
      val typed = state.now().asInstanceOf[ProgrammingStateSnapStructured]
      assertEquals(Some(typed), editor.project.now())
      assert(!typed.toSnapXml.contains("huge"))
      assertEquals(changes.now(), List(typed))
      native.xml = Some(next.replace("huge", "another-preview"))
      binding.publish()
      assertEquals(changes.now(), List(typed))
      assertEquals(native.opened, Nil)
      state.set(ProgrammingState.fromRaw("unfinished python", Python))
      native.xml = Some(next.replace("20", "30"))
      binding.publish()
      assertEquals(state.now(), ProgrammingState.fromRaw("unfinished python", Python))
    } finally owner.killSubscriptions()
  }

  test("legacy expression answers render through the typed Snap view without replacing their program") {
    val original = ProgrammingStateSnapStructured.mini.toBeExpression
    val state = Var[ProgrammingState](original)
    val impl = new RecordingImpl
    val editor = snapEditor(state, impl)
    val owner = new ManualOwner
    try {
      editor.mountEditorInto(null, owner)
      assertEquals(impl.current, Some(SnapGeneratedImages.remove(original.toSnapXml)))
      assertEquals(state.now(), original)
    } finally owner.killSubscriptions()
  }

}
