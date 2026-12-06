package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.vm.editing.text.ProgramEntryPoint

import com.raquo.airstream.core.AirstreamError
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, Python}
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.webElements.basic.HtmlTabbedElement
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaTestContext
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditor, EvaEditorConfig, EvaEditorLabels}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditor, UncommittedMarks}
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaConversionController
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.homepage.webElements.editor.code.EvaEditor.worker.LocalWorker
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramRunState
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode, UmlDisplayConfig}
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.editing.commits.{CommitSize, ProgramCommits, SourceDiff, UncommittedChanges}
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** The UML diagram of a Java answer selects what the class or function editor below it shows. */
class JavaCodeComponentEditorSpec extends UiDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "HTMLDialogElement"
  private val logger = Logger.withNameAndPrefixes(Some("java-component-test"), PrintToStdLogger.printNothing)
  private val mainClass = "public class Main {\n  public static void main(String[] args) {\n    forward(10);\n  }\n\n" +
    "  static int twice(int x) {\n    return x * 2;\n  }\n}"
  private val helperClass = "class Helper {\n  int size = 3;\n  void other() {}\n}"
  private val main = BeEntityName.fromCodeString("Main")

  /** The English `interactionEditor` map, so the assertions read the texts users see. */
  private lazy val english: Map[String, String] = ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
    .readFileSync("resources/languageMaps/eva/interactionEditor/map-en.json", "utf8").asInstanceOf[String]).obj
    .collect { case (key, ujson.Str(value)) => key.toLowerCase -> value }.toMap
  private lazy val labels = JavaEditorLabels(id => Val(english.getOrElse(id.entryKey, id.fullId)))

  /** `source` as an answer depending on `dependencies`; the samples draw with the turtle. */
  private def read(source: String, dependencies: Set[it.evadid.vm.code.defining.BeDependency] = Set(KnownDependencies.turtle)) =
    ProgrammingStateTextBased.fromRaw(source, Java, dependencies)
  private def answer(source: String = mainClass + "\n\n" + helperClass) = Var(read(source))
  /** Private members and the buttons adding and removing entries are hidden by default; these tests use them. */
  private def allShown = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true)))
  /** The automatic commit's pause in these tests, still well above `eventually`'s polling interval. */
  private val commitDelay = 200
  private def editor(state: Var[ProgrammingStateTextBased], reference: Option[() => Element] = None) =
    CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), config = allShown, reference = reference,
      commitDelay = commitDelay)
  /** The editor below the toolbar controls Eva shows above it, with what Eva's settings tab shows. */
  private def view(component: CodeComponentEditor) = div(component.toolbarControls, component.configControls, component.getDomElement())
  private def field(root: dom.Element) = one(root, "textarea.code-mirror-editor__fallback")
  private def heading(root: dom.Element) = one(root, ".java-function-editor__workspace-heading h3").textContent
  private def status(root: dom.Element) = one(root, ".java-function-editor__sync").textContent
  /** Shows the class diagram (UML Mode), unless it is shown. */
  private def diagram(root: dom.Element): Unit = if root.querySelector(".class-diagram") == null then click(buttonNamed(root, "UML"))
  /** The diagram's entry `label`, in UML Mode. */
  private def entry(root: dom.Element, label: String) = {
    diagram(root)
    withText(root, ".uml-entry", label).find(_.textContent == label).getOrElse(fail(s"No diagram entry '$label'"))
  }
  /** The diagram's classes, in UML Mode. */
  private def classes(root: dom.Element) = { diagram(root); all(root, ".uml-class") }
  /** The class as the editor shows it, committed or not. */
  private def classCode(component: CodeComponentEditor, name: String) =
    component.state.now().definedClasses(BeEntityName.fromCodeString(name))


  test("the entry point opens in the function editor; its edits change only that method") {
    val state = answer()
    val component = editor(state)
    assert(!component.dismissOnOutsideClick)
    mountedAsync(view(component)) { root =>
      assertEquals(status(root), "Function view")
      assertEquals(heading(root), "Main.main")
      assert(valueOf(field(root)).startsWith("public static void main(String[] args)"), valueOf(field(root)))
      assertEquals(entry(root, "+main(args: String[])").getAttribute("aria-pressed"), "true", "UML Mode highlights the selection")
      assertEquals(status(root), "Class diagram view")
      assertEquals(heading(root), "Class diagram")
      // The program's two classes and, from the answer's own dependencies, the Turtle library it calls.
      assertEquals(all(root, ".uml-class").size, 3)
      assertEquals(all(root, ".uml-class--library").size, 1)
      click(buttonNamed(root, "Function"))
      assertEquals(heading(root), "Main.main", "switching back continues at the function")
      // The method is edited without its class indentation, which is kept in the answer.
      typeInto(field(root), "public static void main(String[] args) {\n  forward(20);\n}")
      eventually(classCode(component, "Main").contains("forward(20)"), "method written").flatMap { _ =>
        assertEquals(classCode(component, "Main"), mainClass.replace("forward(10)", "forward(20)"))
        assertEquals(classCode(component, "Helper"), helperClass)
        eventually(state.now().definedClasses(main).contains("forward(20)"), "the readable method commits after a pause")
      }.flatMap { _ =>
        typeInto(field(root), "public static void main(String[] args) {\n  forward(")
        eventually(classCode(component, "Main").contains("forward(\n"), "unfinished draft kept")
      }.map { _ =>
        assert(!state.now().definedClasses(BeEntityName.fromCodeString("Main")).contains("forward(\n"),
          "the unfinished draft is not committed")
        assert(!one(root, ".java-function-editor__draft-warning").classList.contains("java-function-editor__draft-warning--hidden"))
        assert(isDisabled(buttonNamed(root, "Class")) && isDisabled(buttonNamed(root, "UML")),
          "the unbalanced draft keeps its editor: no other mode is reachable")
        assert(!isDisabled(buttonNamed(root, "Function")))
        assert(classCode(component, "Main").contains("static int twice"))
      }
    }
  }

  test("UML Mode shows the diagram: classes and attributes open the class editor, functions the function editor") {
    val state = answer()
    val component = editor(state, Some(() => p("Draw a square")))
    mountedAsync(view(component)) { root =>
      assertEquals(one(root, "aside[aria-label='Task reference']").textContent, "Draw a square")
      click(entry(root, "Helper"))
      assertEquals(status(root), "Class view")
      assertEquals(heading(root), "class Helper")
      assertEquals(valueOf(field(root)), helperClass)
      assert(root.querySelector(".class-diagram") == null, "the diagram is a mode of its own")
      assertEquals(classes(root).filter(_.classList.contains("uml-class--selected")).map(_.getAttribute("data-uml-class")), List("Helper"),
        "the whole header marks the class")
      click(entry(root, "~twice(x: int): int"))
      assertEquals(status(root), "Function view")
      assertEquals(heading(root), "Main.twice")
      assert(valueOf(field(root)).startsWith("static int twice(int x)"))
      click(entry(root, "~size: int"))
      assertEquals(heading(root), "class Helper", "an attribute is edited in its class")
      assertEquals(all(root, "button[role=tab]").map(_.textContent.trim), List("Function", "Class", "UML"), "there is no full source")
      click(buttonNamed(one(root, "dialog"), "Cancel"))
      click(entry(root, "Main"))
      assertEquals(status(root), "Class view")
      typeInto(field(root), mainClass.replace("x * 2", "x + x"))
      eventually(classCode(component, "Main").contains("x + x"), "class edit written").map { _ =>
        assertEquals(classes(root).map(_.getAttribute("data-uml-class")), List("Main", "Helper", "Turtle"))
        assert(root.querySelector(".collapsible__header") == null, "nothing to collapse")
      }
    }
  }

  test("adding a class and a function validates names and opens the new entry") {
    val state = answer()
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def dialog = one(root, "dialog")
      def dialogField(caption: String) = withText(dialog, "label", caption).map(one(_, "input")).head
      def submit(label: String) = click(buttonNamed(dialog, label))
      def error = one(dialog, "[role=alert]").textContent
      diagram(root)
      click(buttonNamed(root, "Add class"))
      typeInto(dialogField("Class name"), "1Bad")
      submit("Add class")
      assertEquals(error, "Enter a valid Java class name.")
      typeInto(dialogField("Class name"), "Helper")
      submit("Add class")
      assertEquals(error, "A class with this name already exists.")
      typeInto(dialogField("Class name"), "Tool")
      submit("Add class")
      assertEquals(all(root, "dialog").size, 0)
      assertEquals(classCode(component, "Tool"), "class Tool {\n}")
      assertEquals(heading(root), "class Tool")
      click(buttonNamed(classes(root).find(_.textContent.contains("Tool")).get, "Add function"))
      typeInto(dialogField("Function name"), "")
      submit("Add function")
      assertEquals(error, "Enter a valid Java function name.")
      typeInto(dialogField("Function name"), "greet")
      typeInto(dialogField("Return type"), "String")
      typeInto(dialogField("Parameters"), "String")
      submit("Add function")
      assertEquals(error, "The function signature or current Java source is invalid.")
      typeInto(dialogField("Parameters"), "String name")
      click(withText(dialog, "label", "Static method").map(one(_, "input")).head)
      submit("Add function")
      assertEquals(all(root, "dialog").size, 0)
      assert(classCode(component, "Tool").contains("public String greet(String name) {"), classCode(component, "Tool"))
      assertEquals(heading(root), "Tool.greet")
      assertEquals(entry(root, "+greet(name: String): String").getAttribute("aria-pressed"), "true")
      click(buttonNamed(root, "Add class"))
      dispatch(one(root, "dialog"), "cancel")
      assertEquals(all(root, "dialog").size, 0, "Escape closes the dialog")
      Future.unit
    }
  }

  test("a method typed next to another opens their class once committed; a class typed next to a class gets a module of its own") {
    val state = answer()
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      val method = valueOf(field(root))
      typeInto(field(root), method + "\n\n  static void extra() {\n    forward(5);\n  }")
      eventually(component.state.now().pending, "the class is a draft").flatMap { _ =>
        save(root)
        eventually(status(root) == "Class view", "the commit shows both methods in Class Mode")
      }.flatMap { _ =>
        assertEquals(heading(root), "class Main")
        assert(valueOf(field(root)).contains("forward(10);") && valueOf(field(root)).contains("forward(5);"), valueOf(field(root)))
        assertEquals(buttonNamed(root, "Class").getAttribute("aria-selected"), "true")
        typeInto(field(root), valueOf(field(root)) + "\n\nclass Extra {}")
        eventually(state.now().modules.size == 2, s"the class commits into a module of its own: ${state.now().modules.map(_.id.name)}")
      }.flatMap { _ =>
        assertEquals(state.now().modules.map(_.id.name).last, "Extra.java")
        assertEquals(state.now().modules.last.text, "class Extra {}\n")
        assert(!state.now().modules.head.text.contains("class Extra"))
        eventually(status(root) == "Class view" && heading(root) == "class Main" && !valueOf(field(root)).contains("class Extra"),
          s"the class editor stays on its class: ${heading(root)}")
      }.map(_ => assert(classes(root).exists(_.getAttribute("data-uml-class") == "Extra"), "the diagram shows the new module's class"))
    }
  }

  test("attributes and constructors are added to the chosen class; deletions preserve the other members") {
    val state = answer()
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      def box = classes(root).find(_.getAttribute("data-uml-class") == "Helper").get
      def dialog = one(root, "dialog")
      def input(caption: String) = withText(dialog, "label", caption).map(one(_, "input")).head
      click(buttonNamed(box, "New attribute"))
      typeInto(input("Attribute name"), "count")
      typeInto(input("Initial value"), "5")
      click(buttonNamed(dialog, "New attribute"))
      assert(classCode(component, "Helper").contains("private int count = 5;"))
      assertEquals(classCode(component, "Main"), mainClass)
      click(buttonNamed(box, "New constructor"))
      typeInto(input("Parameters"), "int count")
      click(buttonNamed(dialog, "New constructor"))
      assert(classCode(component, "Helper").contains("this.count = count;"))
      assertEquals(heading(root), "Helper.Helper")
      click(buttonNamed(box, "Delete"))
      assert(!classCode(component, "Helper").contains("this.count = count;"))
      assert(classCode(component, "Helper").contains("void other()"))
      click(entry(root, "-count: int"))
      assertEquals(valueOf(input("Initial value")), "5")
      typeInto(input("Initial value"), "7")
      click(buttonNamed(dialog, "Edit attribute"))
      assert(classCode(component, "Helper").contains("private int count = 7;"))
      click(entry(root, "-count: int"))
      click(buttonNamed(dialog, "Delete"))
      assert(!classCode(component, "Helper").contains("int count"))
      assert(classCode(component, "Helper").contains("int size = 3;"))
      Future.unit
    }
  }

  test("outside changes refresh the open method; a removed selection shows the placeholder") {
    val state = answer()
    mounted(view(editor(state))) { root =>
      state.set(read(mainClass.replace("forward(10)", "forward(80)") + "\n\n" + helperClass))
      assert(valueOf(field(root)).contains("forward(80)"))
      state.set(read(helperClass))
      assertEquals(status(root), "No selection")
      assert(one(root, ".java-function-editor__editor-placeholder").textContent.contains("Choose a class or function"))
    }
  }

  test("libraries and unknown classes the program uses appear as read-only boxes after the worker's analysis") {
    val state = Var(read("public class Main {\n  public static void main(String[] args) {\n    System.out.println(1);\n" +
      "    Score.board.show(2);\n  }\n}", Set(KnownDependencies.system)))
    val component = CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"),
      config = allShown, analyzer = LocalWorker.analyzer())
    mountedAsync(view(component)) { root =>
      def box(name: String) = classes(root).find(_.getAttribute("data-uml-class") == name)
      eventually(box("ScoreBoard").nonEmpty, "the analysis adds the external classes").map { _ =>
        assertEquals(classes(root).map(_.getAttribute("data-uml-class")),
          List("Main", "System", "PrintStream", "Score", "ScoreBoard"))
        assert(box("PrintStream").get.classList.contains("uml-class--library"))
        assertEquals(box("ScoreBoard").get.getAttribute("title"), english("classdiagram-unknownclasshint"))
        assertEquals(all(box("Score").get, ".uml-entry").map(_.textContent), List("Score", "+board: ScoreBoard"))
        assertEquals(all(box("ScoreBoard").get, "button.uml-entry").size, 0)
        // Only the program's own class has an "Add function" footer.
        assertEquals(withText(root, ".uml-class__actions button", english("javaeditor-addfunction")).size, 1)
      }.flatMap { _ =>
        val owner = com.raquo.airstream.ownership.ManualOwner()
        val warnings = component.analysis.warnings.observe(using owner)
        eventually(warnings.now().nonEmpty, "the analysis locates the unknown use").map { _ =>
          assertEquals(warnings.now().map(mark => (mark.line, mark.fromCh, mark.toCh, mark.severity, mark.message)),
            Seq((4, Some(4), Some(20), "warning", english("sourcewarning-unknownuse").replace("{name}", "Score.board.show"))))
          owner.killSubscriptions()
        }
      }
    }
  }

  test("the class diagram flags the main methods of the worker's analysis; a flag runs its main without opening it") {
    val source = "public class First {\n  public static void main(String[] args) {\n    forward(1);\n  }\n}\n\n" +
      "class Second {\n  public static void main(String[] args) {\n    forward(2);\n  }\n\n  static void helper() {}\n}"
    val state = answer(source)
    val runs = Var(Vector.empty[it.evadid.vm.conversion.layer.StructurePath])
    val component = CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), analyzer = LocalWorker.analyzer(),
      runMain = Some(main => runs.update(_ :+ main)))
    mountedAsync(view(component)) { root =>
      def flags = { diagram(root); all(root, ".uml-entry__run") }
      eventually(flags.size == 2, "the analysis finds both main methods").flatMap { _ =>
        assertEquals(flags.map(_.getAttribute("aria-label")),
          List("Run this main method: First.main(String[])", "Run this main method: Second.main(String[])"))
        assertEquals(flags.map(_.getAttribute("title")).distinct, List(english("classdiagram-runmain")))
        val opened = heading(root)
        click(flags(1))
        assertEquals(runs.now(), Vector(ProgrammingStateConverter.mainEntries(state.now()).orThrow(1).path))
        assertEquals(heading(root), opened, "the flag does not open its method")
        state.set(read(source.replace("public static void main(String[] args) {\n    forward(2);", "static void draw() {\n    forward(2);")))
        eventually(flags.size == 1, "the next analysis finds one main method")
      }.map(_ => assertEquals(flags.map(_.getAttribute("aria-label")), List("Run this main method: First.main(String[])")))
    }
  }

  test("the gutters flag each main method's first shown line, drafts shifting it; flags follow the run state, also while a draft is unbalanced") {
    val source = "public class First {\n  public static void main(String[] args) {\n    forward(1);\n  }\n}\n\n" +
      "class Second {\n  public static void main(String[] args) {\n    forward(2);\n  }\n}"
    val state = answer(source)
    val Vector(first, second) = ProgrammingStateConverter.mainEntries(state.now()).orThrow.map(_.path): @unchecked
    val runs = Var(Vector.empty[it.evadid.vm.conversion.layer.StructurePath])
    val warning = "Committing rewrites: x"
    val run = Var[ProgramRunState](ProgramRunState.Runnable(Some(warning)))
    val component = CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), analyzer = LocalWorker.analyzer(),
      runMain = Some(main => runs.update(_ :+ main)), runState = run.signal)
    val owner = com.raquo.airstream.ownership.ManualOwner()
    val printed = component.printedFlags.observe(using owner)
    def flagged = printed.now().map(flag => flag.line -> flag.main)
    val mainEntry = "+main(args: String[])"
    mountedAsync(view(component)) { root =>
      def editor = one(root, ".java-function-editor__editor-panel .code-mirror-editor")
      /** Opens `entry` and waits for its editor. */
      def open(entry: dom.Element) = {
        click(entry)
        eventually(root.querySelector(".java-function-editor__editor-panel .code-mirror-editor") != null, "the entry's editor is shown")
      }
      eventually(flagged == Seq(2 -> first, 8 -> second), s"the shown program flags both mains' first lines: $flagged", attempts = 600).flatMap { _ =>
        assert(printed.now().forall(_.run.warning.contains(warning)), printed.now())
        // The function editor of Second.main flags its first line, the class editor of First its second.
        diagram(root)
        open(withText(root, ".uml-entry", mainEntry).filter(_.textContent == mainEntry)(1))
      }.flatMap { _ =>
        clickRunFlag(editor, 1)
        assertEquals(runs.now(), Vector(second))
        clickRunFlag(editor, 2)
        assertEquals(runs.now(), Vector(second), "the method's other lines have no flag")
        open(entry(root, "First"))
      }.flatMap { _ =>
        clickRunFlag(editor, 1)
        clickRunFlag(editor, 2)
        assertEquals(runs.now(), Vector(second, first))
        typeInto(field(root), "public class First {\n  public static void main(String[] args) {\n    forward(1);\n    forward(3);\n" +
          "    forward(4);\n  }\n}")
        eventually(flagged == Seq(2 -> first, 10 -> second), s"the draft moves Second's main two lines down: $flagged", attempts = 600)
      }.flatMap { _ =>
        typeInto(field(root), "public class First {\n  public static void main(String[] args) {\n    forward(")
        diagram(root)
        eventually(all(root, "button.uml-entry").forall(isDisabled), "the unbalanced draft disables the diagram's entries", attempts = 600)
      }.map { _ =>
        val flag = all(root, ".uml-entry__run").find(_.getAttribute("aria-label").endsWith("First.main(String[])"))
          .getOrElse(fail("First's flag stays while its draft is unbalanced"))
        assert(!isDisabled(flag), "the flags run while Run does")
        assertEquals(described(flag), warning)
        assertEquals(flag.getAttribute("title"), english("classdiagram-runmain") + "\n" + warning)
        assert(flag.querySelector(".uml-entry__run-warning") != null, "the flag carries Run's warning sign")
        click(flag)
        assertEquals(runs.now(), Vector(second, first, first))
        // Run cannot run what the commit before it writes: the flags are disabled with the reason, as Run is.
        run.set(ProgramRunState.Blocked("Your changes cannot be committed:\n• First.main(String[])"))
        assert(isDisabled(flag), "a flag of a program that cannot run is disabled")
        assertEquals((flag.getAttribute("title"), described(flag)),
          ("Your changes cannot be committed:\n• First.main(String[])", "Your changes cannot be committed:\n• First.main(String[])"))
        assert(flag.querySelector(".uml-entry__run-warning") == null, "it warns of no rewrite")
        assert(printed.now().forall(!_.run.runnable), "the gutters' flags follow")
        click(flag)
        assertEquals(runs.now(), Vector(second, first, first), "a disabled flag runs nothing")
        run.set(ProgramRunState.Pending)
        assert(isDisabled(flag), "a flag waits while what running executes is analysed")
        assertEquals((flag.getAttribute("title"), described(flag)), (english("classdiagram-runmain"), ""))
      }
    }.andThen { case _ => owner.killSubscriptions() }
  }

  test("an annotated main's flag sits on its signature's line, in the printed program and in its function editor") {
    val source = "public class Main {\n  @SuppressWarnings(\"unused\")\n  public static void main(String[] args) {\n    forward(1);\n  }\n}"
    val state = answer(source)
    val Vector(main) = ProgrammingStateConverter.mainEntries(state.now()).orThrow.map(_.path): @unchecked
    val runs = Var(Vector.empty[it.evadid.vm.conversion.layer.StructurePath])
    val component = CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), analyzer = LocalWorker.analyzer(),
      runMain = Some(path => runs.update(_ :+ path)))
    val owner = com.raquo.airstream.ownership.ManualOwner()
    val printed = component.printedFlags.observe(using owner)
    mountedAsync(view(component)) { root =>
      eventually(printed.now().map(flag => flag.line -> flag.main) == Seq(3 -> main), s"the signature's line is flagged: ${printed.now()}",
        attempts = 600).map { _ =>
        assertEquals(heading(root), "Main.main")
        assert(valueOf(field(root)).startsWith("@SuppressWarnings(\"unused\")\npublic static void main"), valueOf(field(root)))
        val editor = one(root, ".java-function-editor__editor-panel .code-mirror-editor")
        clickRunFlag(editor, 1)
        assertEquals(runs.now(), Vector.empty, "the annotation's line has no flag")
        clickRunFlag(editor, 2)
        assertEquals(runs.now(), Vector(main))
      }
    }.andThen { case _ => owner.killSubscriptions() }
  }

  test("the answer's dependencies decide which libraries exist: a turtle it lacks is an unknown class, one it has a library") {
    val source = "public class Main {\n  public static void main(String[] args) {\n    Turtle.forward(10);\n  }\n}"
    val state = Var(ProgrammingStateTextBased.fromRaw(source, Java))
    val component = CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), analyzer = LocalWorker.analyzer())
    mountedAsync(view(component)) { root =>
      diagram(root)
      eventually(all(root, ".uml-class--unknown").nonEmpty, "the analysis marks the turtle unknown").flatMap { _ =>
        assertEquals(all(root, ".uml-class--unknown").map(_.getAttribute("data-uml-class")), List("Turtle"))
        assertEquals(all(root, ".uml-class--library").map(_.getAttribute("data-uml-class")), Nil)
        state.set(read(source))
        assertEquals(all(root, ".uml-class--library").map(_.getAttribute("data-uml-class")), List("Turtle"),
          "the library box follows the answer at once")
        eventually(all(root, ".uml-class--unknown").isEmpty, "the next analysis finds nothing unknown")
      }
    }
  }

  test("the configuration selects the mode and the diagram's contents; the editor writes its view back into it") {
    val state = answer("public class Main {\n  private int secretCount = 0;\n  public int width = 1;\n  public static void main(String[] args) {}\n\n  private void hidden() {}\n}")
    val config = Var(FractionalCodeEditorConfig(mode = FractionalEditorMode.Uml,
      umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = false, showStructureButtons = false)))
    mounted(view(CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), config = config))) { root =>
      def entries = { diagram(root); all(root, ".uml-entry").map(_.textContent) }
      def addButtons = { diagram(root); all(root, ".java-component-editor__diagram button").map(_.textContent).filter(_.matches("(Add|New) .*")) }
      assertEquals(status(root), "Class diagram view")
      assert(!entries.exists(_.contains("hidden")), entries)
      assert(!entries.exists(_.contains("secretCount")), "private attributes are hidden too: " + entries)
      assert(entries.exists(_.contains("width")), entries)
      assertEquals(addButtons, Nil)
      // Removing is hidden like adding: no Delete under a chosen method, none in the attribute dialog.
      def deleteButtons = all(root, "button").filter(_.textContent == "Delete")
      click(entry(root, "+main(args: String[])"))
      assertEquals(deleteButtons, Nil)
      click(entry(root, "+width: int"))
      assert(root.querySelector("dialog") != null, "attributes can still be edited")
      assertEquals(deleteButtons, Nil)
      config.update(_.copy(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true)))
      assertEquals(deleteButtons.size, 1, "the open attribute dialog offers Delete")
      click(buttonNamed(one(root, "dialog"), "Cancel"))
      click(entry(root, "+main(args: String[])"))
      diagram(root)
      assertEquals(deleteButtons.size, 1, "the chosen method offers Delete")
      assert(entries.contains("-hidden()"), entries)
      assert(entries.exists(_.contains("secretCount")), entries)
      assertEquals(addButtons, List("New attribute", "New constructor", "Add function", "Add class"))
      click(buttonNamed(root, "Class"))
      assertEquals(config.now().mode, FractionalEditorMode.Class)
      assertEquals(status(root), "Class view")
      config.update(_.copy(mode = FractionalEditorMode.Uml))
      assertEquals(status(root), "Class diagram view")
      assert(all(root, "button").forall(_.textContent != "Hide classes"), "the class diagram is a mode, not a setting")
    }
  }

  test("the settings are radio buttons like a single choice task, one group per option of the configuration") {
    val config = Var(FractionalCodeEditorConfig(mode = FractionalEditorMode.Uml))
    mounted(view(CodeComponentEditor(JavaComponentLanguage(labels), logger, answer(), Val("Loading"), config = config))) { root =>
      val settings = all(root, "fieldset.choice-interaction")
      assertEquals(settings.map(one(_, "legend").textContent), List("Java editing mode", "Private members",
        "Buttons for adding and removing classes and members", "Flowchart beside the code"))
      def radio(setting: Int, caption: String) = all(settings(setting), "label").find(_.textContent == caption)
        .map(one(_, "input[type=radio]").asInstanceOf[dom.html.Input]).getOrElse(fail(s"No option '$caption'"))
      def pick(setting: Int, caption: String) = { val input = radio(setting, caption); input.checked = true; dispatch(input, "change") }
      // The flowchart is shown by default.
      assert(radio(0, "UML").checked && radio(1, "Hidden").checked && radio(3, "Shown").checked)
      pick(0, "Class")
      assertEquals(config.now().mode, FractionalEditorMode.Class)
      pick(1, "Shown")
      pick(2, "Shown")
      pick(3, "Hidden")
      assertEquals(config.now().umlConfig, UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true))
      assert(!config.now().codeMirrorConfig.showFlowchartGutter)
      config.update(_.copy(mode = FractionalEditorMode.Function))
      assert(radio(0, "Function").checked, "the buttons follow the configuration")
      assertEquals(settings.map(setting => all(setting, "input").map(_.getAttribute("name")).distinct.size), List(1, 1, 1, 1))
    }
  }

  test("a program without a single entry point opens at its main class".tag(it.evadid.homepage.support.DesignDecision)) {
    val state = answer("class Main {\n  void draw() {}\n}")
    mounted(view(editor(state))) { root =>
      assertNotEquals(status(root), "Class diagram view")
      click(entry(root, "~draw()"))
      assertEquals(heading(root), "Main.draw")
    }
    assertEquals(ProgramEntryPoint.java(state.now()), ProgramEntryPoint.Java.Class(main))
    assert(ProgramEntryPoint.java(answer().now()) match {
      case ProgramEntryPoint.Java.Method(_, function) => function.name == "main"
      case _ => false
    })
    val otherMain = answer("class Other { public static void main(String[] args) {} }\n" + mainClass)
    assert(ProgramEntryPoint.java(otherMain.now()) match {
      case ProgramEntryPoint.Java.Method(name, _) => name == main
      case _ => false
    }, "class Main is preferred")
  }

  /** The central answer as a renderer binds it: the editor writes `answer` as a MAJOR change and `partial` as a MINOR
    * one; `writes` records which.
    */
  private final class Central {
    val value: Var[ProgrammingStateTextBased] = answer()
    val writes: Var[Vector[UpdateImportance]] = Var(Vector.empty)
    private def written(importance: UpdateImportance): Var[ProgrammingStateTextBased] =
      value.zoomLazy[ProgrammingStateTextBased](current => current)((_, next) => { writes.update(_ :+ importance); next })
    val major: Var[ProgrammingStateTextBased] = written(UpdateImportance.MAJOR)
    val minor: Var[ProgrammingStateTextBased] = written(UpdateImportance.MINOR)
    def editor(commitRequests: EventStream[Unit] = EventStream.empty): CodeComponentEditor =
      CodeComponentEditor(JavaComponentLanguage(labels), logger, major, Val("Loading"), config = allShown,
        partialAnswer = Some(minor), commitRequests = commitRequests, commitDelay = commitDelay)
    /** The committed class `Main`. */
    def main: String = value.now().definedClasses(BeEntityName.fromCodeString("Main"))
  }
  private def later(milliseconds: Int): Future[Unit] = {
    val done = scala.concurrent.Promise[Unit]()
    js.timers.setTimeout(milliseconds)(done.success(()))
    done.future
  }
  private def commitButton(root: dom.Element) = one(root, "button.eva-editor__commit")
  /** A method of `Main` that reads with a replacement pattern (a compound assignment). */
  private val rewriting = "public static void main(String[] args) {\n  int x = 1;\n  x += 2;\n  forward(x);\n}"

  test("a keystroke changes only the drafts; after a pause the readable ones commit, MINOR while others are left") {
    val central = Central()
    val component = central.editor()
    mountedAsync(view(component)) { root =>
      click(entry(root, "Main"))
      assertEquals(status(root), "Class view")
      assert(isDisabled(commitButton(root)), "nothing to commit")
      val edited = mainClass.replace("forward(10);", "forward(20);").replace("return x * 2;", "int y = = ;\n    return x * 2;")
      typeInto(field(root), edited)
      eventually(component.state.now().uncommittedChanges.size == 2, "both methods are drafts").flatMap { _ =>
        assertEquals(central.main, mainClass, "the central answer stays until a commit")
        assertEquals(central.writes.now(), Vector.empty)
        assert(!isDisabled(commitButton(root)))
        assert(commitButton(root).classList.contains("eva-editor__commit--pending"))
        eventually(central.main.contains("forward(20)"), "the readable method commits after a pause")
      }.flatMap { _ =>
        assertEquals(central.writes.now(), Vector(UpdateImportance.MINOR), "the unreadable method is left as a draft")
        assertEquals(component.state.now().uncommittedChanges.keySet.map(_.definitions.last.identifierGiven), Set("twice"))
        assert(!central.main.contains("int y"))
        assertEquals(valueOf(field(root)), edited, "a commit keeps what the editor shows")
        click(commitButton(root))
        eventually(central.main.contains("int y = = ;"), "the commit button commits up to unreadable statements")
      }.map { _ =>
        assertEquals(central.writes.now(), Vector(UpdateImportance.MINOR, UpdateImportance.MAJOR))
        assertEquals(component.state.now().uncommittedChanges, Map.empty)
        assert(isDisabled(commitButton(root)))
      }
    }
  }

  test("a draft whose reading rewrites code commits after the pause as typed: committing changes nothing") {
    val central = Central()
    val component = central.editor()
    mountedAsync(view(component)) { root =>
      typeInto(field(root), rewriting)
      eventually(central.main.contains("x += 2;"), "the pause commits the draft as typed").map { _ =>
        assertEquals(central.writes.now(), Vector(UpdateImportance.MAJOR))
        assertEquals(component.state.now().uncommittedChanges, Map.empty)
      }
    }
  }

  test("a field and a method typed right before a method in the class view are marked, then commit after a pause") {
    val central = Central()
    val component = central.editor()
    val members = "static int count = 0;\n\n  static void step() {\n    count = count + 1;\n  }\n\n  "
    val edited = mainClass.replace("static int twice", members + "static int twice")
    mountedAsync(view(component)) { root =>
      click(entry(root, "Main"))
      assertEquals(status(root), "Class view")
      typeInto(field(root), edited)
      eventually(component.state.now().uncommittedChanges.nonEmpty, "the class is a draft").flatMap { _ =>
        val current = component.state.now()
        assertEquals(ProgramCommits.sizes(current.focused, current.uncommittedChanges), Map(ProgramCommits.ownerPath(main) -> CommitSize.Easy),
          "an addition to the class, not an impossible draft of the next method")
        val marked = UncommittedChanges.of(Java, current.focused.text, current.definedClasses.toSeq, current.written).spans
        assertEquals(marked.map(span => (span.kind, current.text.substring(span.shown.start.offset, span.shown.end.offset).trim)),
          Vector((SourceDiff.Kind.Added, members.trim)), "the new members are marked as added where they are shown")
        assertEquals(marked.map(_.shown.start.line), Vector(6))
        eventually(central.main == edited, "the pause commits the members before the method")
      }.map { _ =>
        assertEquals(central.writes.now(), Vector(UpdateImportance.MAJOR))
        assertEquals(component.state.now().uncommittedChanges, Map.empty)
        assertEquals(valueOf(field(root)), edited)
      }
    }
  }

  test("a declaration typed beside the function in Function Mode waits for an explicit commit, which shows its class") {
    val central = Central()
    val component = central.editor()
    val hint = english("codecomponenteditor-commitswitchesviewhint")
    def note(root: dom.Element) = all(root, ".java-function-editor__draft-warning")
      .filterNot(_.classList.contains("java-function-editor__draft-warning--hidden")).map(_.textContent)
    mountedAsync(view(component)) { root =>
      assertEquals(status(root), "Function view")
      assertEquals(note(root), Nil)
      typeInto(field(root), valueOf(field(root)) + "\n\nstatic void step() {\n  forward(1);\n}")
      eventually(commitButton(root).textContent == "Commit → class", "the commit button warns")
        .flatMap(_ => later(commitDelay + 300))
        .flatMap { _ =>
          assertEquals(central.main, mainClass, "no automatic commit switches the view")
          assertEquals(central.writes.now(), Vector.empty)
          assertEquals(status(root), "Function view", "the function stays shown with the new declaration")
          assertEquals(commitShows(root), (List("warning"), "Commit → class", false))
          assertEquals(commitExplained(root), (s"Commit → class – $hint", hint))
          assertEquals(note(root), List(hint), "the workspace says why it waits")
          save(root)
          eventually(status(root) == "Class view", "the explicit commit shows the class")
        }.map { _ =>
          assert(central.main.contains("static void step() {"), central.main)
          assertEquals(central.writes.now(), Vector(UpdateImportance.MAJOR))
          assertEquals(component.state.now().uncommittedChanges, Map.empty)
          assertEquals(commitShows(root), (List("commit"), "Saved", true))
          assertEquals(note(root), Nil)
        }
    }
  }

  /** Presses Ctrl+S in the shown editor, which commits the drafts up to unreadable statements. */
  private def save(root: dom.Element): Unit = field(root).dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.KeyboardEvent)("keydown",
    js.Dynamic.literal(key = "s", ctrlKey = true, bubbles = true, cancelable = true)).asInstanceOf[dom.Event])
  /** The mode, the panel and its heading, and the definition the editor shows. */
  private def shows(root: dom.Element, component: CodeComponentEditor) =
    (all(root, "[role=tab]").filter(_.getAttribute("aria-selected") == "true").map(_.textContent), status(root), heading(root),
      component.state.now().currentlyShowing.label)

  test("unreadable drafts never change the mode or what it shows; a commit does".tag(it.evadid.homepage.support.DesignDecision)) {
    val central = Central()
    val component = central.editor()
    mountedAsync(view(component)) { root =>
      assertEquals(shows(root, component), (List("Function"), "Function view", "Main.main", "Main.main(String[])"))
      // A renamed method stays shown under its old name until the rename commits; then the selection follows it.
      typeInto(field(root), valueOf(field(root)).replace("void main(", "void start("))
      eventually(component.state.now().uncommittedChanges.nonEmpty, "the rename is a draft").flatMap { _ =>
        assertEquals(heading(root), "Main.main", "the selection waits for the commit")
        eventually(heading(root) == "Main.start", "the committed rename moves the selection")
      }.flatMap { _ =>
        val inStart = (List("Function"), "Function view", "Main.start", "Main.start(String[])")
        assertEquals(shows(root, component), inStart)
        assert(central.main.contains("void start("), central.main)
        // Code typed after the method, not yet readable: the function editor keeps showing all of it until it commits.
        val method = valueOf(field(root))
        typeInto(field(root), method + "\n\nstatic int count = ;")
        eventually(component.state.now().pending, "the class is a draft")
          .flatMap(_ => later(CodeComponentEditor.commitDelayMillis + 500))
          .flatMap { _ =>
            assert(!central.main.contains("count"), "nothing unreadable commits by itself")
            assertEquals(shows(root, component), inStart, "the draft does not widen the mode")
            assertEquals(valueOf(field(root)), method + "\n\nstatic int count = ;")
            save(root)
            eventually(status(root) == "Class view", "the commit shows the method and the field in Class Mode")
          }
      }.flatMap { _ =>
        val inMain = (List("Class"), "Class view", "class Main", "Main")
        assertEquals(shows(root, component), inMain)
        // A method signature broken in Class Mode reads as code outside the class's declaration; until it commits,
        // the class stays shown.
        typeInto(field(root), valueOf(field(root)).replace("static int twice(int x)", "static int twice(int x, )"))
        eventually(component.state.now().pending, "the class is a draft")
          .flatMap(_ => later(CodeComponentEditor.commitDelayMillis + 500))
          .map(_ => assertEquals(shows(root, component), inMain))
      }
    }
  }

  test("a committed rename keeps the mode on the renamed method or class".tag(it.evadid.homepage.support.DesignDecision)) {
    val central = Central()
    val component = central.editor()
    mountedAsync(view(component)) { root =>
      click(entry(root, "~twice(x: int): int"))
      typeInto(field(root), valueOf(field(root)).replace("int twice(", "int doubled("))
      eventually(central.main.contains("int doubled("), "the rename commits").flatMap(_ => eventually(heading(root) == "Main.doubled", "the renamed method stays shown"))
        .flatMap { _ =>
          assertEquals(shows(root, component), (List("Function"), "Function view", "Main.doubled", "Main.doubled(int)"))
          assert(valueOf(field(root)).startsWith("static int doubled(int x)"), valueOf(field(root)))
          click(entry(root, "Helper"))
          typeInto(field(root), helperClass.replace("class Helper", "class Tool"))
          eventually(component.state.now().fullProgram.moduleTexts.exists(_.contains("class Tool")), "the class rename commits")
        }.flatMap(_ => eventually(heading(root) == "class Tool", "the renamed class stays shown"))
        .map(_ => assertEquals(shows(root, component), (List("Class"), "Class view", "class Tool", "Tool")))
    }
  }

  /** The commit button's icon (its file's name), its label and whether it is disabled. */
  private def commitShows(root: dom.Element) = {
    val button = commitButton(root)
    (all(button, ".ui-icon").map(_.getAttribute("style").split('/').last.takeWhile(_ != '.')), button.textContent, isDisabled(button))
  }
  /** The accessible description `button` points at. */
  private def described(button: dom.Element) = one(dom.document.body, s"#${button.getAttribute("aria-describedby")}").textContent
  /** The commit button's tooltip and accessible description. */
  private def commitExplained(root: dom.Element) = (commitButton(root).getAttribute("title"), described(commitButton(root)))

  test("the commit button says what committing does: nothing left, analysing the drafts, or committing, never warning") {
    val central = Central()
    val component = central.editor()
    val hint = english("codecomponenteditor-commithint")
    /** Main's method `main` as `body` in the program the editor shows. */
    def drafting(body: String): Unit = component.state.update(current => current.withText(current.focused.text.replace("forward(10);", body)))
    mountedAsync(view(component)) { root =>
      assertEquals(commitShows(root), (List("commit"), "Saved", true))
      assertEquals(commitButton(root).getAttribute("title"), s"Saved – $hint", "the caption leads the tooltip, as only the icon may show")
      drafting("int x = 1;\n    x += 2;\n    forward(x);")
      // What a forced commit writes is computed in a Future: until then, the drafts are analysed; a click commits them.
      assertEquals(commitShows(root), (List("analysing"), "Analysing…", false))
      eventually(commitButton(root).textContent == "Commit", "a commit stores the text as typed, so it does not warn").flatMap { _ =>
        assertEquals(commitShows(root), (List("save"), "Commit", false))
        assertEquals(commitButton(root).getAttribute("title"), s"Commit – $hint")
        assertEquals(central.main, mainClass, "until the automatic commit")
        eventually(commitButton(root).textContent == "Saved", "the automatic commit leaves nothing")
      }.map { _ =>
        assert(central.main.contains("x += 2;"), central.main)
        assertEquals(commitShows(root), (List("commit"), "Saved", true))
      }
    }
  }


  test("an edit typed right before switching the mode reaches the next editor, though what the editor shows changed") {
    val state = answer()
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      typeInto(field(root), "public static void main(String[] args) {\n  forward(70);\n}")
      click(buttonNamed(root, "UML"))
      eventually(state.now().definedClasses(main).contains("forward(70)"), "the edit commits").map { _ =>
        assertEquals(component.state.now().currentlyShowing, it.evadid.vm.conversion.layer.StructurePath.program)
        click(buttonNamed(root, "Function"))
        assert(valueOf(field(root)).contains("forward(70)"), "the function editor shows the edit")
      }
    }
  }

  test("a method edited in Function Mode, left for another mode, never reaches another method chosen afterwards") {
    val state = answer()
    val component = editor(state)
    mountedAsync(view(component)) { root =>
      typeInto(field(root), "public static void main(String[] args) {\n  forward(70);\n}")
      eventually(state.now().definedClasses(main).contains("forward(70)"), "the edit commits").flatMap { _ =>
        click(buttonNamed(root, "Class"))
        eventually(status(root) == "Class view", "the class is shown")
      }.flatMap { _ =>
        // A field typed before the method moves it within its class.
        typeInto(field(root), valueOf(field(root)).replace("  public static void main", "  static int count = 0;\n\n  public static void main"))
        eventually(state.now().definedClasses(main).contains("count = 0"), "the field commits")
      }.flatMap { _ =>
        click(entry(root, "~twice(x: int): int"))
        later(CodeComponentEditor.commitDelayMillis + 500)
      }.flatMap { _ =>
        val moved = mainClass.replace("forward(10)", "forward(70)")
          .replace("  public static void main", "  static int count = 0;\n\n  public static void main")
        assertEquals(heading(root), "Main.twice")
        assertEquals(valueOf(field(root)), "static int twice(int x) {\n  return x * 2;\n}")
        assertEquals(state.now().definedClasses(main), moved)
        assertEquals(component.state.now().uncommittedChanges, Map.empty)
        // What is typed there changes the chosen method only.
        typeInto(field(root), "static int twice(int x) {\n  return x * 3;\n}")
        eventually(state.now().definedClasses(main).contains("x * 3"), "the chosen method's edit commits")
          .map(_ => assertEquals(state.now().definedClasses(main), moved.replace("x * 2", "x * 3")))
      }
    }
  }

  test("commit requests (running, grading, switching languages) commit the drafts at once; so does unmounting") {
    val central = Central()
    val requests = EventBus[Unit]()
    val component = central.editor(requests.events)
    val shown = Var(true)
    mountedAsync(div(child.maybe <-- shown.signal.map(Option.when(_)(view(component))))) { root =>
      typeInto(field(root), rewriting)
      eventually(component.state.now().uncommittedChanges.nonEmpty, "the method is a draft").flatMap { _ =>
        requests.emit(())
        assert(central.main.contains("x += 2;"), central.main)
        assertEquals(central.writes.now(), Vector(UpdateImportance.MAJOR))
        typeInto(field(root), rewriting.replace("x += 2;", "x += 3;"))
        eventually(component.state.now().uncommittedChanges.nonEmpty, "the next draft")
      }.flatMap { _ =>
        shown.set(false)
        eventually(central.main.contains("x += 3;"), "unmounting commits the drafts")
      }.map { _ =>
        assertEquals(central.writes.now(), Vector(UpdateImportance.MAJOR, UpdateImportance.MAJOR))
        assertEquals(component.state.now().uncommittedChanges, Map.empty)
      }
    }
  }

  private lazy val evaLabels = EvaEditorLabels.fromContent(id => Val(english.getOrElse(id.entryKey, id.fullId)))
  private def textarea = dom.document.querySelector("textarea").asInstanceOf[dom.html.TextArea]

  test("the Eva Java tab projects raw transport and publishes structured method edits") {
    val state = Var[ProgrammingState](read(mainClass))
    val trace = it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource(Val(None), _ => (), () => ())
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = Seq(Java))), EvaTestContext.environment(evaLabels).copy(trace = Some(trace)))
    assertEquals(EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = Seq(Java))), EvaTestContext.environment(evaLabels)).sideTabs.size, 1,
      "without a way to run the answer, Eva has no program output tab")
    val side = HtmlTabbedElement.selectable(eva.sideTabs, (), Val("Side panel"))
    val close = mount(div(eva.getDomElement(), side.getDomElement()))
    Future.unit.flatMap { _ =>
      val toolbar = one(dom.document.body, ".eva-editor__toolbar")
      assertEquals(all(toolbar, "[role=tablist]").map(_.getAttribute("aria-label")), List("Java editing mode"), "a single language offers no language tabs")
      assert(dom.document.querySelector(".uml-class") == null, "the class diagram is UML Mode's, not a side tab")
      assert(dom.document.querySelector(".programming-execution") == null, "only the selected side tab exists")
      assertEquals(all(dom.document.body, "[role=tab]").map(_.getAttribute("aria-label")).filter(_ == "Class diagram"), Nil)
      click(buttonNamed(toolbar, "UML"))
      assertEquals(all(dom.document.body, ".java-function-editor__uml .uml-class").map(_.getAttribute("data-uml-class")), List("Main", "Turtle"))
      click(withText(dom.document.body, ".java-function-editor__uml .uml-entry", "Main").head)
      assertEquals(one(dom.document.body, ".java-function-editor__sync").textContent, "Class view", "choosing in the diagram opens the entry")
      click(one(dom.document.body, "[role=tab][aria-label='Output']"))
      assertEquals(all(dom.document.body, ".programming-execution button").map(_.textContent), List("Download", "Import", "Run", "Stop", "Debug"))
      assert(dom.document.querySelector("legend") == null, "the settings left with their tab")
      assert(textarea.value.contains("forward(10)"), textarea.value)
      typeInto(textarea, "public static void main(String[] args) { forward(45); }")
      eventually(state.now().toString.contains("forward(45)"), "edit published")
    }.map(_ => assert(state.now().isInstanceOf[ProgrammingStateTextBased])).andThen { case _ => close() }
  }

  test("Eva keeps the structure editors' configuration across language switches without rebuilding the editor") {
    val state = Var[ProgrammingState](ProgrammingStateTextBased.fromRaw("class Main { static void main(String[] args) { forward(10); } }", Java))
    val config = Var(EvaEditorConfig(enabledLanguages = List(Java, Python)))
    val eva = EvaEditor(state, config, EvaTestContext.environment(evaLabels))
    val close = mount(eva.getDomElement())
    Future.unit.flatMap { _ =>
      val editor = one(dom.document.body, ".java-component-editor")
      click(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), "UML"))
      assertEquals(config.now().fractionalConfig.mode, FractionalEditorMode.Uml)
      assert(one(dom.document.body, ".java-component-editor") eq editor, "a mode switch keeps the editor")
      eva.setActiveTab(Python)
    }.map { _ =>
      assert(state.now().isInstanceOf[ProgrammingStateTextBased])
      assertEquals(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), "UML").getAttribute("aria-selected"), "true")
    }.andThen { case _ => close() }
  }

  test("Eva switches between the Java component editor and the Python editor") {
    val errors = Var(Vector.empty[Throwable])
    val collectErrors: Throwable => Unit = error => errors.update(_ :+ error)
    AirstreamError.registerUnhandledErrorCallback(collectErrors)
    val state = Var[ProgrammingState](ProgrammingStateTextBased.fromRaw("class Main { static void main(String[] args) { forward(10); } }", Java))
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Java, Python))), EvaTestContext.environment(evaLabels),
      Some(List(JavaComponentLanguage.forEvaTab, it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.PythonComponentLanguage.forEvaTab)))
    val close = mount(eva.getDomElement())
    eva.setActiveTab(Python).flatMap { _ =>
      assert(state.now().isInstanceOf[ProgrammingStateTextBased])
      typeInto(textarea, textarea.value.replace("forward(10)", "forward(35)"))
      eventually(state.now().toPythonCode.contains("forward(35)"), "the Python method edit reached the answer")
        .flatMap(_ => eva.setActiveTab(Java))
    }.map { _ =>
      assert(state.now().isInstanceOf[ProgrammingStateTextBased])
      assert(textarea.value.contains("forward(35)"), textarea.value)
      assert(!textarea.value.contains("class Main"), "Java opens the function editor")
      assertEquals(errors.now(), Vector.empty)
    }.andThen { case _ =>
      close()
      AirstreamError.unregisterUnhandledErrorCallback(collectErrors)
    }
  }
  test("Eva's language tabs warn of what converting a draft changes; a language switch commits the drafts first") {
    val state = Var[ProgrammingState](ProgrammingStateTextBased.fromRaw(mainClass, Java))
    val trace = it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource(Val(None), _ => (), () => ())
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Java, Python))),
      EvaTestContext.environment(evaLabels).copy(trace = Some(trace)), analyzer = LocalWorker.analyzer())
    val side = HtmlTabbedElement.selectable(eva.sideTabs, (), Val("Side panel"))
    val close = mount(div(eva.getDomElement(), side.getDomElement()))
    val heading = english("evaeditor-conversionchanges")
    def python = all(dom.document.body, ".eva-editor .html-tabs__list button").find(_.getAttribute("aria-label") == "Python").get
    // ProgrammingExecutionPanelSpec covers Run's warning of the same rewrite.
    Future.unit.flatMap { _ =>
      typeInto(textarea, rewriting)
      eventually(python.querySelector(".html-tabs__warning") != null, "the Python tab warns of the rewrite", attempts = 1000)
    }.flatMap { _ =>
      assert(python.getAttribute("title").startsWith(heading), python.getAttribute("title"))
      eva.setActiveTab(Python)
    }.map { _ =>
      assertEquals(state.now().associatedLanguage, Python)
      assert(state.now().toPythonCode.contains("x: int = 1"), state.now().toPythonCode)
    }.andThen { case _ => close() }
  }

  test("Run and the green flags follow what running executes: an answer that cannot run and drafts left behind disable them, drafts fixing it enable them") {
    val broken = mainClass.replace("forward(10);", "int y = = ;")
    val state = Var[ProgrammingState](read(broken))
    val requests = Var(Vector.empty[it.evadid.workbook.abstractions.annotation.AnnotationRequest])
    val trace = it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource(Val(None), request => requests.update(_ :+ request), () => ())
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Java))),
      EvaTestContext.environment(evaLabels).copy(trace = Some(trace)), analyzer = LocalWorker.analyzer())
    val side = HtmlTabbedElement.selectable(eva.sideTabs, (), Val("Side panel"))
    val close = mount(div(eva.getDomElement(), side.getDomElement()))
    def run = buttonNamed(one(dom.document.body, ".programming-execution"), "Run")
    def explained(button: dom.Element) = (button.getAttribute("title"), one(dom.document.body, "#" + button.getAttribute("aria-describedby")).textContent)
    def status = one(dom.document.body, ".programming-execution [role=status]").textContent
    def tab(name: String) = click(one(dom.document.body, s"[role=tab][aria-label='$name']"))
    def mode(name: String) = click(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), name))
    def flag = one(dom.document.body, ".java-function-editor__uml .uml-entry__run")
    val unavailable = english("programexecution-unavailable")
    val left = english("programexecution-draftsleft") + "\n• Main.main(String[])"
    Future.unit.flatMap { _ =>
      tab("Output")
      eventually(isDisabled(run) && status.startsWith(unavailable), s"the committed answer cannot run: $status", attempts = 1000)
    }.flatMap { _ =>
      assertEquals(explained(run), (status, status), "tooltip and description say why, as the status does")
      assert(status.contains("“int y = = ;”"), status)
      val reason = status
      mode("UML")
      eventually(dom.document.querySelector(".java-function-editor__uml .uml-entry__run") != null && isDisabled(flag) &&
        flag.getAttribute("title") == reason, "the flag follows Run").map(_ => reason)
    }.flatMap { reason =>
      assertEquals((flag.getAttribute("title"), described(flag)), (reason, reason))
      click(flag)
      assertEquals(requests.now(), Vector.empty, "a disabled flag runs nothing")
      tab("Output")
      mode("Function")
      // A draft fixing main: running converts its compound assignment, so Run warns of it.
      typeInto(textarea, rewriting)
      eventually(!isDisabled(run) && run.querySelector(".programming-execution__warning") != null,
        "what running executes can run, warned of what running changes", attempts = 1000)
    }.flatMap { _ =>
      click(run)
      assertEquals(requests.now(), Vector(it.evadid.workbook.abstractions.annotation.AnnotationRequest.OfAnswer))
      // A draft changing how the rest of its class reads stays behind: running would run the committed program.
      typeInto(textarea, "public static void main(String[] args) {\n  forward(10);\n  if (true) {\n  }")
      eventually(isDisabled(run) && status == left, s"the draft left disables Run: $status", attempts = 1000)
    }.flatMap { _ =>
      assertEquals(explained(run), (left, left))
      assert(run.querySelector(".programming-execution__warning") == null)
      click(run)
      assertEquals(requests.now().size, 1, "a disabled Run runs nothing")
      // While the draft leaves its class unread, the diagram shows no flag; a readable draft runs again.
      typeInto(textarea, "public static void main(String[] args) {\n  forward(10);\n}")
      eventually(!isDisabled(run), "a readable draft runs again", attempts = 1000)
    }.flatMap { _ =>
      mode("UML")
      eventually(dom.document.querySelector(".java-function-editor__uml .uml-entry__run") != null && !isDisabled(flag), "the flag follows Run")
    }.map { _ =>
      assertEquals(flag.getAttribute("title"), english("classdiagram-runmain"))
      click(flag)
      assertEquals(requests.now().size, 2, "an enabled flag runs its main")
    }.andThen { case _ => close() }
  }

  test("a main's flag runs it and asks for the program output; the executed method's links open its class and its method") {
    import it.evadid.workbook.abstractions.annotation.{AnnotationRequest, AnnotationState, AnnotationStatus}
    val state = Var[ProgrammingState](read(mainClass))
    val main = ProgrammingStateConverter.mainEntries(read(mainClass)).orThrow.head.path
    val annotation = Var(Option.empty[AnnotationState[it.evadid.vm.simulation.python.ProgramTrace]])
    val requests = Var(Vector.empty[AnnotationRequest])
    val trace = it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource(annotation.signal,
      request => requests.update(_ :+ request), () => ())
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Java))),
      EvaTestContext.environment(evaLabels).copy(trace = Some(trace)), analyzer = LocalWorker.analyzer())
    val owner = com.raquo.airstream.ownership.ManualOwner()
    val sideTabs = Var(Vector.empty[String])
    eva.sideTabRequests.foreach(key => sideTabs.update(_ :+ key))(using owner)
    val side = HtmlTabbedElement.selectable(eva.sideTabs, (), Val("Side panel"))
    val close = mount(div(eva.getDomElement(), side.getDomElement()))
    def shown = one(dom.document.body, ".java-function-editor__workspace-heading h3").textContent
    def flag = one(dom.document.body, ".java-function-editor__uml .uml-entry__run")
    Future.unit.flatMap { _ =>
      click(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), "UML"))
      eventually(dom.document.querySelector(".java-function-editor__uml .uml-entry__run") != null && !isDisabled(flag),
        "the flag runs once analysed", attempts = 1000)
    }.map { _ =>
      click(flag)
      assertEquals(requests.now(), Vector(AnnotationRequest.RunMain(main)))
      assertEquals(sideTabs.now(), Vector(it.evadid.homepage.webElements.editor.code.EvaEditor.EditorProgramOutputSideTab.key),
        "running a main shows the program output")
      annotation.set(Some(AnnotationState.Generated(AnnotationStatus.Completed,
        it.evadid.vm.simulation.python.ProgramTrace(Vector.empty, 0, Some(main)), java.time.Instant.EPOCH)))
      click(one(dom.document.body, "[role=tab][aria-label='Output']"))
      val Seq(classLink, methodLink) = all(dom.document.body, ".programming-execution__main button"): @unchecked
      click(classLink)
      assertEquals(shown, "class Main", "the class link opens the class")
      click(methodLink)
      assertEquals(shown, "Main.main", "the method link opens the method")
    }.andThen { case _ => owner.killSubscriptions(); close() }
  }

  test("what reading the program changes is noted on the diagram entry of its definition and in the gutter of its shown line") {
    val analysedText = "public class Main {\n  static void draw(int size) {\n    size += 2;\n    forward(size);\n  }\n}"
    val analysedState = ProgrammingStateTextBased.fromRaw(analysedText, Java)
    val analysed = EvaConversionController.Analysed(analysedState, ProgrammingStateConverter.conversionAnalysis(analysedState, Seq(Python)))
    assert(analysed.analysis.reading.exists(_.location.exists(_.span.startLine == 3)), analysed.analysis.reading)
    // The shown answer has a line more above the definition than the analysed one.
    val state = answer("// shapes\n" + analysedText)
    val prefix = english("codecomponenteditor-transformation").takeWhile(_ != '{')
    val component = CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), config = allShown,
      conversion = Val(Some(analysed)))
    mounted(view(component)) { root =>
      diagram(root)
      val draw = all(root, ".uml-entry").find(_.textContent.contains("draw(")).get
      assert(draw.querySelector(".uml-entry__note") != null, "the method's entry carries the note")
      assert(draw.getAttribute("aria-description").startsWith(prefix), draw.getAttribute("aria-description"))
    }
    val language = JavaComponentLanguage(labels)
    val shown = Var(CodeComponentEditorState.of(state.now()))
    val marks = UncommittedMarks(shown.signal, Val(Some(analysed)), Val(English), Val("unreadable"),
      Val("Changes: {description}"), Val("Built-ins: {meanings}"))(using language.sources)
    val owner = com.raquo.airstream.ownership.ManualOwner()
    val notes = marks.notes.observe(using owner)
    assert(notes.now().nonEmpty && notes.now().forall(_.message.startsWith("Changes: ")), notes.now())
    assert(notes.now().exists(_.line == 4), notes.now().map(_.line))
    owner.killSubscriptions()
  }

  test("an overload with as many parameters is noted in the gutter of its declaration, in the page's language") {
    val text = "public class Main {\n  static void draw(int size) {\n    forward(size);\n  }\n\n" +
      "  static void draw(double size) {\n    forward(size);\n  }\n}"
    val state = read(text)
    val analysed = EvaConversionController.Analysed(state, ProgrammingStateConverter.conversionAnalysis(state, Seq(Python)))
    val language = JavaComponentLanguage(labels)
    val shown = Var(CodeComponentEditorState.of(state))
    val marks = UncommittedMarks(shown.signal, Val(Some(analysed)), Val(German), Val("unreadable"),
      Val("{description}"), Val("{meanings}"))(using language.sources)
    val owner = com.raquo.airstream.ownership.ManualOwner()
    val notes = marks.notes.observe(using owner)
    assert(notes.now().exists(note => note.line == 2 && note.message.contains("Die Methode draw(int) hat eine Überladung mit ebenso vielen Parametern")),
      notes.now())
    assert(notes.now().exists(note => note.line == 6 && note.message.contains("Die Methode draw(double)")), notes.now())
    owner.killSubscriptions()
  }

  test("the shared built-ins of each analysed line are information in the gutter of its shown line and on its diagram entry") {
    val analysedText = "public class Main {\n  static void fill(int p) {\n    boolean[] prime = new boolean[p];\n" +
      "    prime[0] = true;\n    forward(10);\n  }\n}"
    val analysedState = ProgrammingStateTextBased.fromRaw(analysedText, Java, Set(KnownDependencies.turtle))
    val analysed = EvaConversionController.Analysed(analysedState, ProgrammingStateConverter.conversionAnalysis(analysedState, Seq(Python)))
    // The shown answer has a line more above the definition than the analysed one.
    val state = answer("// primes\n" + analysedText)
    val language = JavaComponentLanguage(labels)
    val shown = Var(CodeComponentEditorState.of(state.now()))
    val marks = UncommittedMarks(shown.signal, Val(Some(analysed)), Val(English), Val("unreadable"),
      Val("Changes: {description}"), Val("Built-ins: {meanings}"))(using language.sources)
    val owner = com.raquo.airstream.ownership.ManualOwner()
    val information = marks.notes.observe(using owner).now().filter(_.severity == CodeMirrorEditor.Diagnostic.info)
    assertEquals(information.map(note => note.line -> note.message), Seq(4 -> "Built-ins: New list of p items",
      5 -> "Built-ins: List item (set)", 6 -> "Built-ins: Turtle command forward"))
    val entries = marks.diagramInformation.observe(using owner).now()
    assertEquals(entries.values.toSeq, Seq(Seq("Built-ins: New list of p items, list item (set), turtle command forward")))
    owner.killSubscriptions()
  }
}
