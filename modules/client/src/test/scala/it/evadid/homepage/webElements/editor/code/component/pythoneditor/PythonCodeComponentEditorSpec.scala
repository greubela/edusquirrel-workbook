package it.evadid.homepage.webElements.editor.code.component.pythoneditor


import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.webElements.InteractionEditorTexts
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.core.datastructures.language.AppLanguage.Python
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.webElements.editor.code.component.CodeComponentEditor
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import it.evadid.workbook.session.user.{FractionalCodeEditorConfig, FractionalEditorMode, UmlDisplayConfig}
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorLabels
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased
import scala.scalajs.js
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import com.raquo.airstream.ownership.ManualOwner
import org.scalajs.dom.{Element, Event}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.workbook.abstractions.annotation.AnnotationFormat

class PythonCodeComponentEditorSpec extends UiDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "HTMLDialogElement"

  /** The editor below the toolbar controls Eva shows above it. */
  private def view(component: CodeComponentEditor) = div(component.toolbarControls, component.footerControls, component.getDomElement())

  /** Switches to UML Mode unless the class diagram is shown. */
  private def diagram(root: Element): Unit = if root.querySelector(".class-diagram") == null then click(buttonNamed(root, "Diagram"))

  /** The diagram's entry `label`, in UML Mode. */
  private def entry(root: Element, label: String) = {
    diagram(root)
    withText(root, ".uml-entry", label).find(_.textContent == label).getOrElse(fail(s"No diagram entry '$label'"))
  }

  /** The diagram's boxes, in UML Mode. */
  private def classes(root: Element) = {
    diagram(root);
    all(root, ".uml-class")
  }

  private lazy val labels = EvaEditorLabels.fromContent(id => Val(InteractionEditorTexts(id)), InteractionEditorTexts.messages)
  private val logger = Logger.withNameAndPrefixes(Some("python-component-test"), PrintToStdLogger.printNothing)

  /** Private methods and the adding buttons are hidden by default; these tests use them unless they configure otherwise. */
  private def editor(state: Var[ProgrammingStateTextBased],
      config: Var[FractionalCodeEditorConfig] = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true))),
      forms: ProgramForms = PageWorkers.programForms) =
    CodeComponentEditor(PythonComponentLanguage(labels.python), logger, state, Val("Loading"), config = config, forms = forms,
      commitDelay = commitDelay)

  /** The automatic commit's pause in these tests, still well above `eventually`'s polling interval. */
  private val commitDelay = 200

  /** An editor of `state` writing the answer's definition order as `temporaryAnswer`, whose texts `written` records. */
  private final class Opened(text: String) {
    val state: Var[ProgrammingStateTextBased] = Var(ProgrammingStateTextBased.fromRaw(text, Python))
    val written: Var[Vector[String]] = Var(Vector.empty)
    private val temporary = state.zoomLazy[ProgrammingStateTextBased](current => current)((_, next) => {
      written.update(_ :+ next.moduleTexts.head);
      next
    })
    val component: CodeComponentEditor = CodeComponentEditor(PythonComponentLanguage(labels.python), logger, state, Val("Loading"),
      config = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true))),
      temporaryAnswer = Some(temporary))
  }

  /** Presses Ctrl+S in `field`, which commits the drafts up to unreadable statements. */
  private def save(field: Element): Unit = field.dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.KeyboardEvent)("keydown",
    js.Dynamic.literal(key = "s", ctrlKey = true, bubbles = true, cancelable = true)).asInstanceOf[Event])

  private def later(milliseconds: Int): Future[Unit] = {
    val done = Promise[Unit]()
    js.timers.setTimeout(milliseconds)(done.success(()))
    done.future
  }

  test("an opened answer whose module code sits on both sides of a class is written once in definition order, as TEMPORARY") {
    val opened = Opened("print(1)\n\nclass Box:\n    pass\n\nprint(Box())")
    val ordered = "class Box:\n    pass\n\nprint(1)\n\nprint(Box())"
    mountedAsync(view(opened.component)) { root =>
      pollUntil(opened.written.now().nonEmpty, "the ordered answer is written").flatMap(_ => later(100)).map { _ =>
        assertEquals(opened.written.now(), Vector(ordered), "written once")
        assertEquals(opened.state.now().moduleTexts, Vector(ordered))
        assertEquals(opened.component.state.now().fullProgram.moduleTexts, Vector(ordered), "the editor shows the ordered answer")
      }
    }
  }

  test("without a TEMPORARY answer, an opened answer is not reordered") {
    val text = "print(1)\n\nclass Box:\n    pass\n\nprint(Box())"
    val state = Var(ProgrammingStateTextBased.fromRaw(text, Python))
    mountedAsync(view(editor(state)))(_ => later(200).map(_ => assertEquals(state.now().moduleTexts, Vector(text))))
  }

  test("an opened answer already in definition order, or one that cannot be ordered, is not written") {
    Seq("import json\n\nclass Box:\n    pass\n\nprint(Box())", "n = int(input())\n\nclass Grid:\n    size = n\n\nprint(Grid.size)").foldLeft(Future.unit) {
      (done, text) =>
        done.flatMap { _ =>
          val opened = Opened(text)
          mountedAsync(view(opened.component))(_ => later(200).map(_ => assertEquals(opened.written.now(), Vector.empty, text)))
        }
    }
  }

  test("Python opens main, retains unfinished method edits in their editor and keeps the classes") {
    val state = Var(ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef helper():\n    return 2\ndef main():\n    forward(10)\nmain()\nclass Box:\n    pass\n", Python))
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def field = one(root, "textarea.code-mirror-editor__fallback")

      assert(valueOf(field).contains("def main():"), valueOf(field))
      typeInto(field, valueOf(field).replace("    forward(10)", "    forward("))
      pollUntil(component.state.now().mainScript.contains("forward("), "the unfinished Python draft is retained").map { _ =>
        assert(!state.now().mainScript.contains("forward(\n"), "an unreadable draft does not commit by itself")
        assert(!isDisabled(buttonNamed(root, "Diagram")), "UML Mode stays reachable while the draft is unfinished")
        assert(component.state.now().mainScript.contains("def helper():"))
        assert(component.state.now().definedClasses.contains(BeEntityName.fromCodeString("Box")))
      }
    }
  }
  test("a function chosen in the diagram shows its class's code; a class typed next to a class stays in its module") {
    val state = Var(ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef main():\n    forward(10)\nmain()\nclass Box:\n    def f(self):\n        return 1\n", Python))
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def field = one(root, "textarea.code-mirror-editor__fallback")

      def selected(mode: String) = buttonNamed(root, mode).getAttribute("aria-selected") == "true"

      click(entry(root, "+f()"))
      assert(selected("Code"))
      assert(valueOf(field).startsWith("class Box:"), valueOf(field))
      typeInto(field, valueOf(field) + "\nclass Crate:\n    pass\n")
      pollUntil(component.state.now().definedClasses.contains(BeEntityName.fromCodeString("Crate")), "the class commits").map { _ =>
        assert(selected("Code"), "the class editor stays")
        assertEquals(state.now().modules.size, 1, "a Python module keeps its classes")
        assert(classes(root).exists(_.getAttribute("data-uml-class") == "Crate"))
      }
    }
  }

  test("the configuration hides private members (attributes and methods) and the adding buttons, and receives the chosen mode") {
    val state = Var(ProgrammingStateTextBased.fromRaw("class Box:\n    def __init__(self):\n        self.__hidden_count = 0\n        self.width = 1\n    def __secret(self):\n        return 1\n    def size(self):\n        return 2\n", Python))
    val config = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = false, showStructureButtons = false)))
    mounted(view(editor(state, config))) { root =>
      def entries = {
        diagram(root);
        all(root, ".uml-entry").map(_.textContent)
      }

      assert(!entries.exists(_.contains("__secret")), entries)
      assert(!entries.exists(_.contains("__hidden_count")), entries)
      assert(entries.exists(_.contains("size")), entries)
      assert(entries.exists(_.contains("width")), entries)
      assert(withText(root, "button", "Add").isEmpty)
      assertEquals(config.now().mode, FractionalEditorMode.Uml, "the chosen mode is configured")
      config.update(_.copy(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true)))
      assert(entries.exists(_.contains("__secret")), entries)
      assert(entries.exists(_.contains("__hidden_count")), entries)
      assert(withText(root, "button", "Add class").nonEmpty)
      click(buttonNamed(root, "Code"))
      assertEquals(config.now().mode, FractionalEditorMode.Class)
    }
  }

  test("the modules a program depends on are read-only boxes; what it implies follows in unknown boxes of the analysis") {
    val state = Var(ProgrammingStateTextBased.fromRaw("import turtle\nturtle.forward(10)\nturtle.spin(2)\nfoo.bar(3)\n", Python,
      Set(KnownDependencies.turtle)))
    val config = Var(FractionalCodeEditorConfig(FractionalEditorMode.Uml))
    val component = editor(state, config = config,
      forms = it.evadid.homepage.control.analysis.LocalWorker.programForms())
    mountedAsync(view(component)) { root =>
      def boxes(name: String) = classes(root).filter(_.getAttribute("data-uml-class") == name)

      assert(boxes("turtle").exists(_.classList.contains("uml-class--library")), "the library box needs no analysis")
      pollUntil(boxes("foo").nonEmpty, "the analysis adds what the program implies").map { _ =>
        assertEquals(classes(root).map(_.getAttribute("data-uml-class")), List("__main__", "turtle", "turtle", "foo"))
        val library = boxes("turtle")(0)
        val unknown = boxes("turtle")(1)
        assert(library.classList.contains("uml-class--library"))
        assertEquals(library.querySelector(".uml-class__stereotype").textContent, "«" + InteractionEditorTexts.english("classdiagram-libraryclass") + "»")

        def members = all(library, ".uml-class__member").map(_.textContent)

        assertEquals(members, List("+forward(distance: float)"), "only what the program uses")
        assertEquals(one(library, ".uml-class__unused").textContent, "Show 23 unused")
        click(one(library, ".uml-class__unused"))
        assert(members.contains("+penup()"), members)
        assertEquals(config.now().umlConfig.showUnusedDetails, Set(KnownDependencies.turtle))
        assertEquals(one(library, ".uml-class__unused").textContent, "Hide unused")
        click(one(library, ".uml-class__unused"))
        assertEquals(members, List("+forward(distance: float)"))
        assertEquals(all(library, ".uml-entry--implied").size, 0)
        assertEquals(all(library, "button.uml-entry").size, 0)
        assert(unknown.classList.contains("uml-class--unknown"))
        assertEquals(all(unknown, ".uml-entry--implied").map(_.textContent), List("+spin(arg0)"))
        assert(boxes("foo").head.classList.contains("uml-class--unknown"))
      }
    }
  }

  test("the function the module code starts has a green flag on its row and on its first line, which run it") {
    val state = Var(ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef helper():\n    return 2\n\ndef main():\n    forward(helper())\n\nmain()\n", Python))
    val runs = Var(Vector.empty[StructurePath])
    val component = CodeComponentEditor(PythonComponentLanguage(labels.python), logger, state, Val("Loading"),
      forms = it.evadid.homepage.control.analysis.LocalWorker.programForms(), runMain = Some(main => runs.update(_ :+ main)))
    val main = ProgrammingStateConverter.mainEntries(state.now()).orThrow.head.path
    val owner = ManualOwner()
    val printed = component.printedFlags.observe(using owner)
    mountedAsync(view(component)) { root =>
      diagram(root)
      pollUntil(all(root, ".uml-entry__run").nonEmpty, "the analysis finds the main function").flatMap { _ =>
        assertEquals(all(root, ".uml-class__member--main").map(row => row.closest(".uml-class").getAttribute("data-uml-class") -> row.firstElementChild.textContent),
          List("__main__" -> "+main()"))
        click(one(root, ".uml-entry__run"))
        assertEquals(runs.now(), Vector(main))
        pollUntil(printed.now().map(flag => flag.line -> flag.main) == Seq(6 -> main), s"the full source flags `def main():`: ${printed.now()}")
      }
    }.andThen { case _ => owner.killSubscriptions() }
  }

  test("after imports and a class, the main function's flag stays on its first line, in its module code and in the full source") {
    val text = "import turtle\n\nclass Box:\n    size = 1\n\ndef main():\n    forward(Box.size)\n\nmain()\n"
    val state = Var(ProgrammingStateTextBased.fromRaw(text, Python))
    val runs = Var(Vector.empty[StructurePath])
    val component = CodeComponentEditor(PythonComponentLanguage(labels.python), logger, state, Val("Loading"),
      forms = it.evadid.homepage.control.analysis.LocalWorker.programForms(), runMain = Some(main => runs.update(_ :+ main)))
    val main = ProgrammingStateConverter.mainEntries(state.now()).orThrow.head.path
    val owner = ManualOwner()
    val printed = component.printedFlags.observe(using owner)
    mountedAsync(view(component)) { root =>
      def editor = one(root, ".structure-editor__editor-panel .code-mirror-editor")

      pollUntil(printed.now().map(_.line) == Seq(6), s"the full source flags `def main():`: ${printed.now()}").flatMap { _ =>
        val shown = valueOf(one(root, "textarea.code-mirror-editor__fallback"))
        assert(shown.contains("def main():"), "main's module code is open")
        val line = shown.take(shown.indexOf("def main():")).count(_ == '\n') + 1
        clickRunFlag(editor, line + 1)
        assertEquals(runs.now(), Vector.empty, "the function's second line has no flag")
        pollUntil({
          clickRunFlag(editor, line);
          runs.now().nonEmpty
        }, "main's editor flags its first line")
      }.map(_ => assertEquals(runs.now(), Vector(main)))
    }.andThen { case _ => owner.killSubscriptions() }
  }

  test("an import typed before the GdP workbook's main commits and runs; until it reads, Run names what cannot be read; then the flag runs it") {
    import it.evadid.homepage.webElements.basic.HtmlTabbedElement
    import it.evadid.homepage.webElements.editor.code.eva.{EvaEditor, EvaEditorConfig, EvaTestContext}
    import it.evadid.homepage.webElements.editor.code.eva.program.ProgramTraceSource
    import it.evadid.workbook.abstractions.annotation.AnnotationRequest
    import it.evadid.workbook.interactions.programming.ProgrammingExercise
    import it.evadid.vm.state.ProgrammingState
    import org.scalajs.dom
    // The first task's Python answer, converted from its empty Snap project.
    val state = Var[ProgrammingState](ProgrammingStateTextBased.fromRaw("def main():\n    pass\nmain()", Python,
      ProgrammingExercise.defaultDependencies))
    val requests = Var(Vector.empty[AnnotationRequest])
    val trace = ProgramTraceSource(Seq(ProgramTraceSource.Run(it.evadid.vm.execution.ProgramEngine.Pyodide,
      Val(FeedbackState.NotRequested), request => requests.update(_ :+ request), () => ())))
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Python))), EvaTestContext.environment(labels).copy(trace = Some(trace)),
      Some(List(PythonComponentLanguage.forEvaTab)), forms = it.evadid.homepage.control.analysis.LocalWorker.programForms())
    val side = selectableTabs(eva.sideTabs, (), Val("Side panel"))
    val close = mount(div(eva.getDomElement(), side.getDomElement()))

    def field = one(dom.document.body, "textarea.code-mirror-editor__fallback")

    def run = buttonNamed(one(dom.document.body, ".programming-execution"), "Run")

    def status = one(dom.document.body, ".programming-execution [role=status]").textContent

    def tab(name: String) = click(one(dom.document.body, s"[role=tab][aria-label='$name']"))

    def flag = one(dom.document.body, ".structure-editor__uml .uml-entry__run")

    def mode(name: String) = click(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), name))

    val unavailable = InteractionEditorTexts.english("programexecution-unavailable")
    val unread = InteractionEditorTexts.english("message-unreadable").dropWhile(_ != '}').drop(1)
    Future.unit.flatMap { _ =>
        tab("Output")
        assert(valueOf(field).startsWith("def main():"), "main's module code is open")
        pollUntil(!isDisabled(run), "the starting answer runs", attempts = 1000)
      }.flatMap { _ =>
        // Typed before main, which starts the module code: a draft of the module code, which running writes as it is;
        // unfinished, it does not read, so the program cannot run.
        typeInto(field, valueOf(field).replace("def main():\n    pass", "import turtle\ndef main():\n    turtle.forward("))
        pollUntil(isDisabled(run) && status.startsWith(unavailable + "\n• "), s"Run names what cannot be read: $status", attempts = 1000)
      }.flatMap { _ =>
        val reason = status
        assert(reason.contains(unread) && reason.contains("line "), reason)
        assert(!isDisabled(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), "Diagram")), "UML Mode stays reachable while the draft is unfinished")
        // Finished, it reads: the module code's draft, which commits after the pause and runs.
        typeInto(field, valueOf(field).replace("turtle.forward(", "turtle.forward(100)"))
        pollUntil(state.now().asInstanceOf[ProgrammingStateTextBased].moduleTexts.head.startsWith("import turtle\ndef main():\n    turtle.forward(100)"),
          s"the import commits: ${state.now()}", attempts = 1000)
      }.flatMap { _ =>
        mode("Diagram")
        pollUntil(!isDisabled(flag), "the flag runs again", attempts = 1000)
      }
      .map { _ =>
        click(flag)
        assertEquals(requests.now().size, 1)
        tab("Output")
        assert(!isDisabled(run))
        assertEquals(status, "")
      }.andThen { case _ => close() }
  }

  test("the commit button commits drafts it still analyses, as Ctrl+S does, then shows that nothing is left") {
    val state = Var(ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef main():\n    forward(10)\nmain()\n", Python))
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def button = one(root, "button.eva-editor__commit")

      assert(isDisabled(button), "nothing to commit")
      component.state.update(_.withText("def main():\n    forward(20)\nmain()\n"))
      assert(!isDisabled(button), "drafts being analysed can be committed")
      click(button)
      pollUntil(state.now().moduleTexts.head.contains("forward(20)"), "the click commits the drafts")
        .flatMap(_ => pollUntil(isDisabled(button), "nothing is left to commit"))
        .map(_ => assertEquals(component.state.now().uncommittedChanges, Map.empty))
    }
  }

  test("member dialogs validate names, add static functions and generate constructor assignments") {
    val state = Var(ProgrammingStateTextBased.fromRaw("print(1)", Python))
    val component = editor(state)

    def shown = component.state.now()

    mountedAsync(view(component)) { root =>
      def dialog = one(root, "dialog")

      def field(caption: String) = withText(dialog, "label", caption).map(one(_, "input")).head

      def box = classes(root).find(_.getAttribute("data-uml-class") == "Box").get

      val key = BeEntityName.fromCodeString("Box")
      diagram(root)
      click(buttonNamed(root, "Add class"))
      typeInto(field("Name"), "class")
      click(buttonNamed(dialog, "Add class"))
      assert(one(dialog, "[role=alert]").textContent.nonEmpty)
      typeInto(field("Name"), "Box")
      click(buttonNamed(dialog, "Add class"))
      click(buttonNamed(box, "Add function"))
      typeInto(field("Name"), "size")
      typeInto(field("Parameters"), "n: float")
      typeInto(field("Type (optional)"), "float")
      click(one(dialog, "input[type=checkbox]"))
      click(buttonNamed(dialog, "Add function"))
      assert(shown.definedClasses(key).contains("@staticmethod\n    def size(n: float) -> float:"))
      click(buttonNamed(box, "Add attribute"))
      typeInto(field("Name"), "count")
      typeInto(field("Type (optional)"), "int")
      typeInto(field("Initial value"), "5")
      click(buttonNamed(dialog, "Add attribute"))
      assert(shown.definedClasses(key).contains("count: int = 5"), shown.definedClasses(key))
      click(buttonNamed(box, "Add constructor"))
      typeInto(field("Parameters"), "value: float")
      click(buttonNamed(dialog, "Add constructor"))
      assert(shown.definedClasses(key).contains("self.value = value"))
      assertEquals(shown.mainScript, "print(1)")
      click(one(root, "button.eva-editor__commit"))
      pollUntil(state.now().definedClasses.get(key).exists(_.contains("self.value = value")), "the commit button commits the dialogs' drafts")
        .map(_ => assertEquals(component.state.now().uncommittedChanges, Map.empty))
    }
  }

  test("several Python modules: the diagram shows their classes, a class is edited in its module, a rename renames the module") {
    import it.evadid.vm.conversion.project.*
    def module(path: String, text: String) =
      TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)

    val state = Var(ProgrammingStateTextBased(Vector(module("Box.py", "class Box:\n    side = 1\n"),
      module("main.py", "from Box import Box\n\nprint(Box().side)\n")), Set.empty))

    def paths = state.now().modules.map(_.id.name)

    mountedAsync(view(editor(state))) { root =>
      val field = () => one(root, "textarea.code-mirror-editor__fallback")
      click(entry(root, "Box"))
      assertEquals(valueOf(field()), "class Box:\n    side = 1")
      typeInto(field(), "class Crate:\n    side = 1")
      save(field())
      pollUntil(paths.contains("Crate.py"), s"the rename commits: $paths").map { _ =>
        assertEquals(paths, Vector("Crate.py", "main.py"), "one module, renamed in its place")
        assertEquals(state.now().modules(1).text, "from Box import Box\n\nprint(Box().side)\n", "the other module stays as written")
      }
    }
  }
}
