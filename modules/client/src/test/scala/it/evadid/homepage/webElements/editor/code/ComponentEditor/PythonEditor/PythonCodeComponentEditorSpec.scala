package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import it.evadid.core.datastructures.language.AppLanguage.Python
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode, UmlDisplayConfig}
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorLabels
import it.evadid.vm.editing.commits.{CommitSize, ProgramCommits}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased
import scala.scalajs.js
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class PythonCodeComponentEditorSpec extends UiDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "HTMLDialogElement"

  /** The editor below the toolbar controls Eva shows above it. */
  private def view(component: CodeComponentEditor) = div(component.toolbarControls, component.configControls, component.getDomElement())
  /** Switches to UML Mode unless the class diagram is shown. */
  private def diagram(root: org.scalajs.dom.Element): Unit = if root.querySelector(".class-diagram") == null then click(buttonNamed(root, "UML"))
  /** The diagram's entry `label`, in UML Mode. */
  private def entry(root: org.scalajs.dom.Element, label: String) = {
    diagram(root)
    withText(root, ".uml-entry", label).find(_.textContent == label).getOrElse(fail(s"No diagram entry '$label'"))
  }
  /** The diagram's boxes, in UML Mode. */
  private def classes(root: org.scalajs.dom.Element) = { diagram(root); all(root, ".uml-class") }
  private lazy val english = ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
    .readFileSync("resources/languageMaps/eva/interactionEditor/map-en.json", "utf8").asInstanceOf[String]).obj
    .collect { case (key, ujson.Str(value)) => key.toLowerCase -> value }.toMap
  private lazy val labels = EvaEditorLabels.fromContent(id => Val(english.getOrElse(id.entryKey, id.fullId)))
  private val logger = Logger.withNameAndPrefixes(Some("python-component-test"), PrintToStdLogger.printNothing)
  /** Private methods and the adding buttons are hidden by default; these tests use them unless they configure otherwise. */
  private def editor(state: Var[ProgrammingStateTextBased],
      config: Var[FractionalCodeEditorConfig] = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true))),
      analyzer: ProgramAnalyzer = ProgramAnalyzer.shared) =
    CodeComponentEditor(PythonComponentLanguage(labels.python), logger, state, Val("Loading"), config = config, analyzer = analyzer,
      commitDelay = commitDelay)
  /** The automatic commit's pause in these tests, still well above `eventually`'s polling interval. */
  private val commitDelay = 200

  /** An editor of `state` writing the answer's definition order as `temporaryAnswer`, whose texts `written` records. */
  private final class Opened(text: String) {
    val state: Var[ProgrammingStateTextBased] = Var(ProgrammingStateTextBased.fromRaw(text, Python))
    val written: Var[Vector[String]] = Var(Vector.empty)
    private val temporary = state.zoomLazy[ProgrammingStateTextBased](current => current)((_, next) => { written.update(_ :+ next.moduleTexts.head); next })
    val component: CodeComponentEditor = CodeComponentEditor(PythonComponentLanguage(labels.python), logger, state, Val("Loading"),
      config = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true))),
      temporaryAnswer = Some(temporary))
  }
  /** Presses Ctrl+S in `field`, which commits the drafts up to unreadable statements. */
  private def save(field: org.scalajs.dom.Element): Unit = field.dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.KeyboardEvent)("keydown",
    js.Dynamic.literal(key = "s", ctrlKey = true, bubbles = true, cancelable = true)).asInstanceOf[org.scalajs.dom.Event])
  private def later(milliseconds: Int): Future[Unit] = {
    val done = scala.concurrent.Promise[Unit]()
    js.timers.setTimeout(milliseconds)(done.success(()))
    done.future
  }

  test("an opened answer whose module code sits on both sides of a class is written once in definition order, as TEMPORARY") {
    val opened = Opened("print(1)\n\nclass Box:\n    pass\n\nprint(Box())")
    val ordered = "class Box:\n    pass\n\nprint(1)\n\nprint(Box())"
    mountedAsync(view(opened.component)) { root =>
      eventually(opened.written.now().nonEmpty, "the ordered answer is written").flatMap(_ => later(100)).map { _ =>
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
      (done, text) => done.flatMap { _ =>
        val opened = Opened(text)
        mountedAsync(view(opened.component))(_ => later(200).map(_ => assertEquals(opened.written.now(), Vector.empty, text)))
      }
    }
  }

  test("Python opens main, retains unfinished method edits in their editor and keeps the classes") {
    val state = Var(ProgrammingStateTextBased.fromRaw("def helper():\n    return 2\ndef main():\n    forward(10)\nmain()\nclass Box:\n    pass\n", Python))
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def field = one(root, "textarea.code-mirror-editor__fallback")
      assert(valueOf(field).startsWith("def main():"))
      typeInto(field, "def main():\n    forward(")
      eventually(component.state.now().mainScript.contains("forward("), "the unfinished Python draft is retained").map { _ =>
        assert(!state.now().mainScript.contains("forward(\n"), "an unreadable draft does not commit by itself")
        assert(isDisabled(buttonNamed(root, "UML")), "the unfinished draft keeps its editor")
        assert(component.state.now().mainScript.contains("def helper():"))
        assert(component.state.now().definedClasses.contains(BeEntityName.fromCodeString("Box")))
      }
    }
  }
  test("code typed next to a function opens its module or class once committed; a class typed next to a class stays in its module") {
    val state = Var(ProgrammingStateTextBased.fromRaw("def main():\n    forward(10)\nmain()\nclass Box:\n    def f(self):\n        return 1\n", Python))
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def field = one(root, "textarea.code-mirror-editor__fallback")
      def selected(mode: String) = buttonNamed(root, mode).getAttribute("aria-selected") == "true"
      typeInto(field, "def main():\n    forward(10)\n\ndef helper():\n    return 2")
      eventually(component.state.now().pending, "the module code is a draft")
        .flatMap(_ => later(commitDelay + 300))
        .flatMap { _ =>
          assert(selected("Function") && !state.now().mainScript.contains("def helper"), "a commit switching the view waits for an explicit one")
          save(field)
          eventually(selected("Class"), "Class Mode shows the module")
        }.flatMap { _ =>
        assert(valueOf(field).contains("def helper():") && valueOf(field).contains("main()"), valueOf(field))
        click(entry(root, "+f()"))
        typeInto(field, "def f(self):\n    return 1\n\nsize = 3")
        eventually(component.state.now().pending, "the class is a draft").flatMap { _ =>
          save(field)
          eventually(selected("Class"), "Class Mode shows the method and the attribute")
        }
      }.flatMap { _ =>
        assert(component.state.now().definedClasses(BeEntityName.fromCodeString("Box")).contains("    size = 3"))
        assert(valueOf(field).startsWith("class Box:"), valueOf(field))
        typeInto(field, valueOf(field) + "\nclass Crate:\n    pass\n")
        eventually(component.state.now().definedClasses.contains(BeEntityName.fromCodeString("Crate")), "the class commits")
      }.map { _ =>
        assert(selected("Class"), "the class editor stays")
        assertEquals(state.now().modules.size, 1, "a Python module keeps its classes")
        assert(classes(root).exists(_.getAttribute("data-uml-class") == "Crate"))
      }
    }
  }

  test("unreadable drafts keep the mode and the edited method; the commit opens their class".tag(it.evadid.homepage.support.DesignDecision)) {
    val state = Var(ProgrammingStateTextBased.fromRaw("def main():\n    forward(10)\nmain()\nclass Box:\n    def f(self):\n        return 1\n", Python))
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def field = one(root, "textarea.code-mirror-editor__fallback")
      def shows = (all(root, "[role=tab]").filter(_.getAttribute("aria-selected") == "true").map(_.textContent),
        one(root, ".java-function-editor__workspace-heading h3").textContent)
      click(entry(root, "+f()"))
      assertEquals(shows, (List("Function"), "Box.f"))
      typeInto(field, "def f(self):\n    return 1 +\n\nsize = = 3")
      eventually(component.state.now().uncommittedChanges.nonEmpty, "the class is a draft")
        .flatMap(_ => later(CodeComponentEditor.commitDelayMillis + 500))
        .flatMap { _ =>
          assertEquals(shows, (List("Function"), "Box.f"), "the unreadable draft keeps the method shown")
          assertEquals(valueOf(field), "def f(self):\n    return 1 +\n\nsize = = 3")
          save(field)
          eventually(shows == (List("Class"), "class Box"), s"the commit shows the method and the attribute in Class mode: $shows")
        }.map(_ => assert(state.now().definedClasses(BeEntityName.fromCodeString("Box")).contains("size = = 3")))
    }
  }

  test("a committed rename keeps the Function mode on the renamed function".tag(it.evadid.homepage.support.DesignDecision)) {
    val state = Var(ProgrammingStateTextBased.fromRaw("def main1():\n    forward(10)\n\ndef helper():\n    return 2\n\nmain1()\n", Python))
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def field = one(root, "textarea.code-mirror-editor__fallback")
      def shows = (all(root, "[role=tab]").filter(_.getAttribute("aria-selected") == "true").map(_.textContent),
        one(root, ".java-function-editor__workspace-heading h3").textContent, valueOf(field))
      click(entry(root, "+main1()"))
      assertEquals(shows, (List("Function"), "main1", "def main1():\n    forward(10)"))
      typeInto(field, "def main2():\n    forward(10)")
      eventually(state.now().moduleTexts.head.contains("def main2():"), "the rename commits")
        .flatMap(_ => eventually(shows._2 == "main2", s"the renamed function stays shown: $shows"))
        .map(_ => assertEquals(shows, (List("Function"), "main2", "def main2():\n    forward(10)")))
    }
  }

  test("a method edited in Function mode, left for another mode, never reaches another method chosen afterwards") {
    val state = Var(ProgrammingStateTextBased.fromRaw(
      "class Box:\n    def f(self):\n        return 1\n\n    def g(self):\n        return 2\n", Python))
    val component = editor(state)
    def box = state.now().definedClasses(BeEntityName.fromCodeString("Box"))
    mountedAsync(view(component)) { root =>
      def field = one(root, "textarea.code-mirror-editor__fallback")
      def heading = one(root, ".java-function-editor__workspace-heading h3").textContent
      click(entry(root, "+f()"))
      typeInto(field, "def f(self):\n    return 7")
      eventually(box.contains("return 7"), "the edit commits").flatMap { _ =>
        click(buttonNamed(root, "Class"))
        // An attribute typed before the method moves it within its class.
        typeInto(field, valueOf(field).replace("    def f(self):", "    size = 3\n\n    def f(self):"))
        eventually(box.contains("size = 3"), "the attribute commits")
      }.flatMap { _ =>
        click(entry(root, "+g()"))
        later(CodeComponentEditor.commitDelayMillis + 500)
      }.flatMap { _ =>
        val moved = "class Box:\n    size = 3\n\n    def f(self):\n        return 7\n\n    def g(self):\n        return 2"
        assertEquals(heading, "Box.g")
        assertEquals(valueOf(field), "def g(self):\n    return 2")
        assertEquals(box, moved)
        assertEquals(component.state.now().uncommittedChanges, Map.empty)
        // What is typed there changes the chosen method only.
        typeInto(field, "def g(self):\n    return 8")
        eventually(box.contains("return 8"), "the chosen method's edit commits")
          .map(_ => assertEquals(box, moved.replace("return 2", "return 8")))
      }
    }
  }

  test("the configuration hides private members (attributes and methods) and the adding buttons, and receives the chosen mode") {
    val state = Var(ProgrammingStateTextBased.fromRaw("class Box:\n    def __init__(self):\n        self.__hidden_count = 0\n        self.width = 1\n    def __secret(self):\n        return 1\n    def size(self):\n        return 2\n", Python))
    val config = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = false, showStructureButtons = false)))
    mounted(view(editor(state, config))) { root =>
      def entries = { diagram(root); all(root, ".uml-entry").map(_.textContent) }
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
      click(buttonNamed(root, "Class"))
      assertEquals(config.now().mode, FractionalEditorMode.Class)
    }
  }

  test("the modules a program depends on are read-only boxes; what it implies follows in unknown boxes of the analysis") {
    val state = Var(ProgrammingStateTextBased.fromRaw("import turtle\nturtle.forward(10)\nturtle.spin(2)\nfoo.bar(3)\n", Python,
      Set(it.evadid.vm.conversion.dependencies.KnownDependencies.turtle)))
    val component = editor(state,
      analyzer = it.evadid.homepage.webElements.editor.code.EvaEditor.worker.LocalWorker.analyzer())
    mountedAsync(view(component)) { root =>
      def boxes(name: String) = classes(root).filter(_.getAttribute("data-uml-class") == name)
      assert(boxes("turtle").exists(_.classList.contains("uml-class--library")), "the library box needs no analysis")
      eventually(boxes("foo").nonEmpty, "the analysis adds what the program implies").map { _ =>
        assertEquals(classes(root).map(_.getAttribute("data-uml-class")), List("__main__", "turtle", "turtle", "foo"))
        val library = boxes("turtle")(0)
        val unknown = boxes("turtle")(1)
        assert(library.classList.contains("uml-class--library"))
        assertEquals(library.querySelector(".uml-class__stereotype").textContent, "«" + english("classdiagram-libraryclass") + "»")
        assert(all(library, ".uml-entry").exists(_.textContent == "+forward(distance)"))
        assertEquals(all(library, ".uml-entry--implied").size, 0)
        assertEquals(all(library, "button.uml-entry").size, 0)
        assert(unknown.classList.contains("uml-class--unknown"))
        assertEquals(all(unknown, ".uml-entry--implied").map(_.textContent), List("+spin(arg0)"))
        assert(boxes("foo").head.classList.contains("uml-class--unknown"))
        assertEquals(all(boxes("foo").head, ".uml-entry--implied").map(_.getAttribute("title")), List(english("classdiagram-impliedmemberhint")))
      }
    }
  }

  test("the function the module code starts has a green flag on its row and on its first line, which run it") {
    val state = Var(ProgrammingStateTextBased.fromRaw("def helper():\n    return 2\n\ndef main():\n    forward(helper())\n\nmain()\n", Python))
    val runs = Var(Vector.empty[it.evadid.vm.conversion.layer.StructurePath])
    val component = CodeComponentEditor(PythonComponentLanguage(labels.python), logger, state, Val("Loading"),
      analyzer = it.evadid.homepage.webElements.editor.code.EvaEditor.worker.LocalWorker.analyzer(), runMain = Some(main => runs.update(_ :+ main)))
    val main = it.evadid.vm.conversion.ProgrammingStateConverter.mainEntries(state.now()).orThrow.head.path
    val owner = com.raquo.airstream.ownership.ManualOwner()
    val printed = component.printedFlags.observe(using owner)
    mountedAsync(view(component)) { root =>
      diagram(root)
      eventually(all(root, ".uml-entry__run").nonEmpty, "the analysis finds the main function").flatMap { _ =>
        assertEquals(all(root, ".uml-class__member--main").map(row => row.closest(".uml-class").getAttribute("data-uml-class") -> row.firstElementChild.textContent),
          List("__main__" -> "+main()"))
        click(one(root, ".uml-entry__run"))
        assertEquals(runs.now(), Vector(main))
        eventually(printed.now().map(flag => flag.line -> flag.main) == Seq(4 -> main), s"the full source flags `def main():`: ${printed.now()}")
      }
    }.andThen { case _ => owner.killSubscriptions() }
  }

  test("after imports and a class, the main function's flag stays on its first line, in its editor and in the full source") {
    val text = "import turtle\n\nclass Box:\n    size = 1\n\ndef main():\n    forward(Box.size)\n\nmain()\n"
    val state = Var(ProgrammingStateTextBased.fromRaw(text, Python))
    val runs = Var(Vector.empty[it.evadid.vm.conversion.layer.StructurePath])
    val component = CodeComponentEditor(PythonComponentLanguage(labels.python), logger, state, Val("Loading"),
      analyzer = it.evadid.homepage.webElements.editor.code.EvaEditor.worker.LocalWorker.analyzer(), runMain = Some(main => runs.update(_ :+ main)))
    val main = it.evadid.vm.conversion.ProgrammingStateConverter.mainEntries(state.now()).orThrow.head.path
    val owner = com.raquo.airstream.ownership.ManualOwner()
    val printed = component.printedFlags.observe(using owner)
    mountedAsync(view(component)) { root =>
      def editor = one(root, ".java-function-editor__editor-panel .code-mirror-editor")
      eventually(printed.now().map(_.line) == Seq(6), s"the full source flags `def main():`: ${printed.now()}").flatMap { _ =>
        assert(valueOf(one(root, "textarea.code-mirror-editor__fallback")).startsWith("def main():"), "main's editor is open")
        clickRunFlag(editor, 2)
        assertEquals(runs.now(), Vector.empty, "the function's second line has no flag")
        eventually({ clickRunFlag(editor, 1); runs.now().nonEmpty }, "main's editor flags its first line")
      }.map(_ => assertEquals(runs.now(), Vector(main)))
    }.andThen { case _ => owner.killSubscriptions() }
  }

  test("an import typed before the GdP workbook's main commits and runs; until it reads, Run names what cannot be read; then the flag runs it") {
    import it.evadid.homepage.webElements.basic.HtmlTabbedElement
    import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditor, EvaEditorConfig, EvaTestContext}
    import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource
    import it.evadid.workbook.abstractions.annotation.AnnotationRequest
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleRecreateShapeInteraction
    import it.evadid.workbook.interactions.programming.state.ProgrammingState
    import org.scalajs.dom
    // The first task's Python answer, converted from its empty Snap project.
    val state = Var[ProgrammingState](ProgrammingStateTextBased.fromRaw("def main():\n    pass\nmain()", Python,
      TurtleRecreateShapeInteraction.defaultDependencies))
    val requests = Var(Vector.empty[AnnotationRequest])
    val trace = ProgramTraceSource(Val(None), request => requests.update(_ :+ request), () => ())
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Python))), EvaTestContext.environment(labels).copy(trace = Some(trace)),
      Some(List(PythonComponentLanguage.forEvaTab)), analyzer = it.evadid.homepage.webElements.editor.code.EvaEditor.worker.LocalWorker.analyzer())
    val side = HtmlTabbedElement.selectable(eva.sideTabs, (), Val("Side panel"))
    val close = mount(div(eva.getDomElement(), side.getDomElement()))
    def field = one(dom.document.body, "textarea.code-mirror-editor__fallback")
    def run = buttonNamed(one(dom.document.body, ".programming-execution"), "Run")
    def status = one(dom.document.body, ".programming-execution [role=status]").textContent
    def tab(name: String) = click(one(dom.document.body, s"[role=tab][aria-label='$name']"))
    def flag = one(dom.document.body, ".java-function-editor__uml .uml-entry__run")
    def mode(name: String) = click(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), name))
    val unavailable = english("programexecution-unavailable")
    val unread = english("sourcewarning-unreadable").dropWhile(_ != '}').drop(1)
    Future.unit.flatMap { _ =>
      tab("Program output")
      assert(valueOf(field).startsWith("def main():"), "main's editor is open")
      eventually(!isDisabled(run), "the starting answer runs", attempts = 1000)
    }.flatMap { _ =>
      // Typed before main, which starts the module code: a draft of the module code, which running writes as it is;
      // unfinished, it does not read, so the program cannot run.
      typeInto(field, "import turtle\ndef main():\n    turtle.forward(")
      eventually(isDisabled(run) && status.startsWith(unavailable + "\n• "), s"Run names what cannot be read: $status", attempts = 1000)
    }.flatMap { _ =>
      val reason = status
      assert(reason.contains(unread) && reason.contains("line "), reason)
      assertEquals(run.getAttribute("title"), reason)
      assert(isDisabled(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), "UML")), "the unfinished draft keeps its editor")
      // Finished, it reads: the module code's draft, which commits after the pause and runs.
      typeInto(field, valueOf(field).replace("turtle.forward(", "turtle.forward(100)"))
      eventually(state.now().asInstanceOf[ProgrammingStateTextBased].moduleTexts.head.startsWith("import turtle\ndef main():\n    turtle.forward(100)"),
        s"the import commits: ${state.now()}", attempts = 1000)
    }.flatMap { _ =>
      mode("UML")
      eventually(!isDisabled(flag), "the flag runs again", attempts = 1000)
    }
      .map { _ =>
        click(flag)
        assertEquals(requests.now().size, 1)
        tab("Program output")
        assert(!isDisabled(run))
        assertEquals(status, "")
      }.andThen { case _ => close() }
  }

  test("the commit button commits drafts it still analyses, as Ctrl+S does, then shows that nothing is left") {
    val state = Var(ProgrammingStateTextBased.fromRaw("def main():\n    forward(10)\nmain()\n", Python))
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def button = one(root, "button.eva-editor__commit")
      def shows = (button.textContent, isDisabled(button))
      assertEquals(shows, ("No unsaved changes", true))
      component.state.update(_.withText("def main():\n    forward(20)\nmain()\n"))
      assertEquals(shows, ("(Analysing changes)", false))
      click(button)
      eventually(state.now().moduleTexts.head.contains("forward(20)"), "the click commits the drafts")
        .flatMap(_ => eventually(shows == ("No unsaved changes", true), "nothing is left to commit"))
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
      eventually(state.now().definedClasses.get(key).exists(_.contains("self.value = value")), "the commit button commits the dialogs' drafts")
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
      eventually(paths.contains("Crate.py"), s"the rename commits: $paths").map { _ =>
        assertEquals(paths, Vector("Crate.py", "main.py"), "one module, renamed in its place")
        assertEquals(state.now().modules(1).text, "from Box import Box\n\nprint(Box().side)\n", "the other module stays as written")
      }
    }
  }
}
