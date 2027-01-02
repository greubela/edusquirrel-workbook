package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.core.datastructures.language.AppLanguage.{Python, SnapLanguage}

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
    var renders = 0
    var flushes = 0
    var librariesCleared = 0

    override def renderEditorInto(project: Var[Option[ProgrammingStateSnapStructured]], canvas: Canvas,
        config: SnapCodeEditorConfig)(using owner: Owner): Unit = {
      renders += 1
      this.project = Some(project)
      current = project.now().map(_.toSnapXml)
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
  }

  /** Gives the editor time for what is ready, a few browser tasks later. */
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
