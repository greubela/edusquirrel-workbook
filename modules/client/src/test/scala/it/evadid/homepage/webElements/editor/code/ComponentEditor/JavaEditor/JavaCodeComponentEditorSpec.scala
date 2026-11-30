package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.editing.ProgramEntryPoint

import com.raquo.airstream.core.AirstreamError
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.webElements.basic.HtmlTabbedElement
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaTestContext
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditor, EvaEditorConfig, EvaEditorLabels}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.worker.LocalWorker
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode, UmlDisplayConfig}
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.*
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
  private val dialogs = EditorDomSuite.window.HTMLDialogElement.prototype
  /** jsdom has no modal dialogs; opening and closing toggle the `open` attribute as browsers do. */
  override def beforeAll(): Unit = {
    super.beforeAll()
    dialogs.updateDynamic("showModal")(((self: js.Dynamic) => self.setAttribute("open", "")): js.ThisFunction0[js.Dynamic, Unit])
    dialogs.updateDynamic("close")(((self: js.Dynamic) => self.removeAttribute("open")): js.ThisFunction0[js.Dynamic, Unit])
  }
  override def afterAll(): Unit = {
    js.special.delete(dialogs, "showModal"); js.special.delete(dialogs, "close")
    super.afterAll()
  }

  /** The English `interactionEditor` map, so the assertions read the texts users see. */
  private lazy val english: Map[String, String] = ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
    .readFileSync("resources/languageMaps/eva/interactionEditor/map-en.json", "utf8").asInstanceOf[String]).obj
    .collect { case (key, ujson.Str(value)) => key.toLowerCase -> value }.toMap
  private lazy val labels = JavaEditorLabels.fromContent(id => Val(english.getOrElse(id.entryKey, id.fullId)))

  private def answer(source: String = mainClass + "\n\n" + helperClass) = Var(ProgrammingStateJavaStructured.fromRaw(source))
  /** Private members and the buttons adding and removing entries are hidden by default; these tests use them. */
  private def allShown = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true)))
  private def editor(state: Var[ProgrammingStateJavaStructured], reference: Option[() => Element] = None) =
    CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), config = allShown, reference = reference)
  /** The editor below the toolbar controls Eva shows above it, with what Eva's settings and class diagram tabs show. */
  private def view(component: CodeComponentEditor[?]) = div(component.toolbarControls, component.configControls, component.classDiagram, component.getDomElement())
  private def field(root: dom.Element) = one(root, "textarea.code-mirror-editor__fallback")
  private def heading(root: dom.Element) = one(root, ".java-function-editor__workspace-heading h3").textContent
  private def status(root: dom.Element) = one(root, ".java-function-editor__sync").textContent
  private def entry(root: dom.Element, label: String) = withText(root, ".uml-entry", label).find(_.textContent == label)
    .getOrElse(fail(s"No diagram entry '$label' in ${all(root, ".uml-entry").map(_.textContent)}"))
  private def classCode(state: Var[ProgrammingStateJavaStructured], name: String) =
    state.now().definedClasses(BeEntityName.fromCodeString(name))


  test("the entry point opens in the function editor; its edits change only that method") {
    val state = answer()
    val component = editor(state)
    assert(!component.dismissOnOutsideClick)
    mountedAsync(view(component)) { root =>
      assertEquals(status(root), "Function view")
      assertEquals(heading(root), "Main.main")
      assert(valueOf(field(root)).startsWith("public static void main(String[] args)"), valueOf(field(root)))
      assertEquals(entry(root, "+main(args: String[])").getAttribute("aria-pressed"), "true")
      // The program's two classes and, from the answer's own dependencies, the Turtle library it calls.
      assertEquals(all(root, ".uml-class").size, 3)
      assertEquals(all(root, ".uml-class--library").size, 1)
      // The method is edited without its class indentation, which is kept in the answer.
      typeInto(field(root), "public static void main(String[] args) {\n  forward(20);\n}")
      eventually(classCode(state, "Main").contains("forward(20)"), "method written").flatMap { _ =>
        assertEquals(classCode(state, "Main"), mainClass.replace("forward(10)", "forward(20)"))
        assertEquals(classCode(state, "Helper"), helperClass)
        typeInto(field(root), "public static void main(String[] args) {\n  forward(")
        eventually(classCode(state, "Main").contains("forward(\n"), "unfinished draft kept")
      }.map { _ =>
        assert(!one(root, ".java-function-editor__draft-warning").classList.contains("java-function-editor__draft-warning--hidden"))
        assert(isDisabled(one(root, "fieldset.java-component-editor__diagram")), "the diagram waits for balanced source")
        assert(isDisabled(buttonNamed(root, "Add class")))
        assert(classCode(state, "Main").contains("static int twice"))
        assertEquals(all(root, ".uml-class--library").size, 1, "dependencies stay shown while the fragment does not compile")
      }
    }
  }

  test("classes and attributes open the class editor, functions the function editor, and Full source everything") {
    val state = answer()
    mountedAsync(view(editor(state, Some(() => p("Draw a square"))))) { root =>
      assertEquals(one(root, "aside[aria-label='Task reference']").textContent, "Draw a square")
      click(entry(root, "Helper"))
      assertEquals(status(root), "Class view")
      assertEquals(all(root, ".uml-class--selected").map(_.getAttribute("data-uml-class")), List("Helper"), "the whole header marks the class")
      assertEquals(heading(root), "class Helper")
      assertEquals(valueOf(field(root)), helperClass)
      click(entry(root, "~twice(x: int): int"))
      assertEquals(status(root), "Function view")
      assertEquals(heading(root), "Main.twice")
      assert(valueOf(field(root)).startsWith("static int twice(int x)"))
      click(entry(root, "~size: int"))
      assertEquals(heading(root), "class Helper", "an attribute is edited in its class")
      click(buttonNamed(root, "Full Mode"))
      assertEquals(status(root), "Full source")
      assertEquals(valueOf(field(root)), state.now().toString)
      click(buttonNamed(root, "Class Mode"))
      assertEquals(status(root), "Class view")
      click(buttonNamed(root, "Full Mode"))
      click(entry(root, "Main"))
      assertEquals(status(root), "Class view", "choosing in the diagram leaves the full source")
      typeInto(field(root), mainClass.replace("x * 2", "x + x"))
      eventually(classCode(state, "Main").contains("x + x"), "class edit written").map { _ =>
        // The diagram is Eva's class diagram tab: always shown there, nothing to collapse.
        assertEquals(all(root, ".class-diagram-tab .uml-class").map(_.getAttribute("data-uml-class")), List("Main", "Helper", "Turtle"))
        assert(root.querySelector(".collapsible__header") == null)
      }
    }
  }

  /** The expression's structure dialog ([[it.evadid.homepage.webElements.editor.code.uml.BeStructure]]). */
  private def dialog(root: dom.Element) = one(root, "dialog")
  private def name(root: dom.Element, text: String) = typeInto(one(dialog(root), "input.block-editor__structure-name"), text)
  private def choose(root: dom.Element, selector: String, text: String) = {
    val chosen = one(dialog(root), selector).asInstanceOf[dom.html.Select]
    chosen.value = text
    dispatch(chosen, "change")
  }
  private def create(root: dom.Element) = click(buttonNamed(dialog(root), "Create"))
  private def error(root: dom.Element) = one(dialog(root), "[role=alert]").textContent
  private def box(root: dom.Element, name: String) = all(root, ".uml-class").find(_.getAttribute("data-uml-class") == name)
    .getOrElse(fail(s"No class box '$name'"))

  test("adding a class and a method validates names and opens the new method with its visibility") {
    val state = answer()
    mountedAsync(view(editor(state))) { root =>
      click(buttonNamed(root, "Add class"))
      name(root, "1Bad")
      assertEquals(error(root), english("classdiagram-nameinvalid"))
      assert(isDisabled(buttonNamed(dialog(root), "Create")))
      name(root, "Helper")
      assertEquals(error(root), english("classdiagram-nametaken"))
      name(root, "Tool")
      create(root)
      assertEquals(all(root, "dialog").size, 0)
      assert(state.now().definedClasses.contains(BeEntityName.fromCodeString("Tool")), state.now().toString)
      click(buttonNamed(box(root, "Tool"), "Add method"))
      name(root, "greet")
      click(buttonNamed(dialog(root), "Add parameter"))
      choose(root, ".block-editor__result-type", "text")
      choose(root, ".block-editor__visibility-select", "Private")
      create(root)
      assertEquals(all(root, "dialog").size, 0)
      assert(classCode(state, "Tool").contains("private String greet(int p1)"), classCode(state, "Tool"))
      assertEquals(heading(root), "Tool.greet")
      assertEquals(entry(root, "-greet(p1: int): String").getAttribute("aria-pressed"), "true")
      click(buttonNamed(root, "Add class"))
      dispatch(dialog(root), "cancel")
      assertEquals(all(root, "dialog").size, 0, "Escape closes the dialog")
      Future.unit
    }
  }

  test("a method typed next to another opens their class; a class typed next to a class the full source") {
    val state = answer()
    mountedAsync(view(editor(state))) { root =>
      val method = valueOf(field(root))
      typeInto(field(root), method + "\n\n  static void extra() {\n    forward(5);\n  }")
      eventually(status(root) == "Class view", "Class Mode shows both methods").flatMap { _ =>
        assertEquals(heading(root), "class Main")
        assert(valueOf(field(root)).contains("forward(10);") && valueOf(field(root)).contains("forward(5);"), valueOf(field(root)))
        assertEquals(buttonNamed(root, "Class Mode").getAttribute("aria-selected"), "true")
        typeInto(field(root), valueOf(field(root)) + "\n\nclass Extra {}")
        eventually(status(root) == "Full source", "Full Mode shows both classes")
      }.map { _ =>
        assertEquals(valueOf(field(root)), state.now().toString)
        assert(valueOf(field(root)).contains("class Extra {}"))
      }
    }
  }

  test("a method added next to static methods in Full Mode opens in the function editor") {
    val state = answer("public class Drawing {\n  static void square(int side) {\n\n  }\n\n  public static void main(String[] args) {\n    square(25);\n  }\n}\n")
    mountedAsync(view(editor(state))) { root =>
      click(buttonNamed(root, "Full Mode"))
      click(buttonNamed(box(root, "Drawing"), "Add method"))
      name(root, "drawLine")
      click(buttonNamed(dialog(root), "Add parameter"))
      create(root)
      assert(classCode(state, "Drawing").contains("public void drawLine(int p1)"), classCode(state, "Drawing"))
      assertEquals(heading(root), "Drawing.drawLine")
      assert(valueOf(field(root)).startsWith("public void drawLine(int p1)"), valueOf(field(root)))
      Future.unit
    }
  }

  test("attributes are added to the chosen class with their visibility; deleting a method keeps the other members") {
    val state = answer()
    mountedAsync(view(editor(state))) { root =>
      click(buttonNamed(box(root, "Helper"), "Add attribute"))
      name(root, "count")
      choose(root, ".block-editor__visibility-select", "Protected")
      create(root)
      assert(classCode(state, "Helper").contains("protected int count = 0;"), classCode(state, "Helper"))
      assert(entry(root, "#count: int") != null)
      click(entry(root, "~other()"))
      click(buttonNamed(root, "Delete"))
      assert(!classCode(state, "Helper").contains("other()"), classCode(state, "Helper"))
      assert(classCode(state, "Helper").contains("int size = 3;"))
      assert(classCode(state, "Main").contains("static int twice"))
      Future.unit
    }
  }

  test("outside changes refresh the open method; a removed selection shows the placeholder") {
    val state = answer()
    mounted(view(editor(state))) { root =>
      state.set(ProgrammingStateJavaStructured.fromRaw(mainClass.replace("forward(10)", "forward(80)") + "\n\n" + helperClass))
      assert(valueOf(field(root)).contains("forward(80)"))
      state.set(ProgrammingStateJavaStructured.fromRaw(helperClass))
      assertEquals(status(root), "No selection")
      assert(one(root, ".java-function-editor__editor-placeholder").textContent.contains("Choose a class or function"))
    }
  }

  test("libraries and unknown classes the program uses appear as read-only boxes after the worker's analysis") {
    val state = answer("public class Main {\n  public static void main(String[] args) {\n    System.out.println(1);\n" +
      "    Score.board.show(2);\n  }\n}")
    val component = CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"),
      config = allShown, analyzer = LocalWorker.analyzer())
    mountedAsync(view(component)) { root =>
      def box(name: String) = all(root, ".uml-class").find(_.getAttribute("data-uml-class") == name)
      eventually(box("ScoreBoard").nonEmpty, "the analysis adds the external classes").map { _ =>
        assertEquals(all(root, ".uml-class").map(_.getAttribute("data-uml-class")),
          List("Main", "System", "PrintStream", "Score", "ScoreBoard"))
        assert(box("PrintStream").get.classList.contains("uml-class--library"))
        assertEquals(box("ScoreBoard").get.getAttribute("title"), english("classdiagram-unknownclasshint"))
        assertEquals(all(box("Score").get, ".uml-entry").map(_.textContent), List("Score", "+board: ScoreBoard"))
        assertEquals(all(box("ScoreBoard").get, "button.uml-entry").size, 0)
        // Only the program's own class has adding buttons.
        assertEquals(withText(root, ".uml-class__actions button", english("classdiagram-addmethod")).size, 1)
      }.flatMap { _ =>
        val owner = com.raquo.airstream.ownership.ManualOwner()
        val warnings = component.warnings.observe(using owner)
        eventually(warnings.now().nonEmpty, "the analysis locates the unknown use").map { _ =>
          assertEquals(warnings.now().map(mark => (mark.line, mark.fromCh, mark.toCh, mark.severity, mark.message)),
            Seq((4, Some(4), Some(20), "warning", english("sourcewarning-unknownuse").replace("{name}", "Score.board.show"))))
          owner.killSubscriptions()
        }
      }
    }
  }

  test("the exercise environment decides which libraries exist: an excluded turtle is an unknown class") {
    import it.evadid.vm.conversion.dependencies.{ProgrammingEnvironment, ProgrammingLibrary}
    val state = answer("public class Main {\n  public static void main(String[] args) {\n    Turtle.forward(10);\n  }\n}")
    val component = CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"),
      environment = ProgrammingEnvironment.of(ProgrammingLibrary.System), analyzer = LocalWorker.analyzer())
    mountedAsync(view(component)) { root =>
      eventually(all(root, ".uml-class--unknown").nonEmpty, "the analysis marks the turtle unknown").map { _ =>
        assertEquals(all(root, ".uml-class--unknown").map(_.getAttribute("data-uml-class")), List("Turtle"))
      }
    }
  }

  test("the configuration selects the mode and the diagram's contents; the editor writes its view back into it") {
    val state = answer("public class Main {\n  private int secretCount = 0;\n  public int width = 1;\n  public static void main(String[] args) {}\n\n  private void hidden() {}\n}")
    val config = Var(FractionalCodeEditorConfig(mode = FractionalEditorMode.Program,
      umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = false, showStructureButtons = false)))
    mounted(view(CodeComponentEditor(JavaComponentLanguage(labels), logger, state, Val("Loading"), config = config))) { root =>
      def entries = all(root, ".uml-entry").map(_.textContent)
      def addButtons = all(root, ".java-component-editor__diagram button").map(_.textContent).filter(_.matches("(Add|New) .*"))
      assertEquals(status(root), "Full source")
      assert(!entries.exists(_.contains("hidden")), entries)
      assert(!entries.exists(_.contains("secretCount")), "private attributes are hidden too: " + entries)
      assert(entries.exists(_.contains("width")), entries)
      assertEquals(addButtons, Nil)
      // Removing is hidden like adding: no Delete under a chosen method, none in the attribute dialog.
      def deleteButtons = all(root, "button").filter(_.textContent == "Delete")
      click(entry(root, "+main(args: String[])"))
      assertEquals(deleteButtons, Nil)
      config.update(_.copy(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true)))
      assertEquals(deleteButtons.size, 1, "the chosen method offers Delete")
      assert(entries.contains("-hidden()"), entries)
      assert(entries.exists(_.contains("secretCount")), entries)
      assertEquals(addButtons, List("Add method", "Add attribute", "Add class"))
      click(buttonNamed(root, "Class Mode"))
      assertEquals(config.now().mode, FractionalEditorMode.Class)
      assertEquals(status(root), "Class view")
      config.update(_.copy(mode = FractionalEditorMode.Program))
      assertEquals(status(root), "Full source")
      assert(all(root, "button").forall(_.textContent != "Hide classes"), "the class diagram is its own tab, not a setting")
    }
  }

  test("the settings are radio buttons like a single choice task, one group per option of the configuration") {
    val config = Var(FractionalCodeEditorConfig(mode = FractionalEditorMode.Program))
    mounted(view(CodeComponentEditor(JavaComponentLanguage(labels), logger, answer(), Val("Loading"), config = config))) { root =>
      val settings = all(root, "fieldset.choice-interaction")
      assertEquals(settings.map(one(_, "legend").textContent), List("Java editing mode", "Private members",
        "Buttons for adding and removing classes and members", "Flowchart beside the code"))
      def radio(setting: Int, caption: String) = all(settings(setting), "label").find(_.textContent == caption)
        .map(one(_, "input[type=radio]").asInstanceOf[dom.html.Input]).getOrElse(fail(s"No option '$caption'"))
      def pick(setting: Int, caption: String) = { val input = radio(setting, caption); input.checked = true; dispatch(input, "change") }
      // The flowchart is shown by default.
      assert(radio(0, "Full Mode").checked && radio(1, "Hidden").checked && radio(3, "Shown").checked)
      pick(0, "Class Mode")
      assertEquals(config.now().mode, FractionalEditorMode.Class)
      pick(1, "Shown")
      pick(2, "Shown")
      pick(3, "Hidden")
      assertEquals(config.now().umlConfig, UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true))
      assert(!config.now().codeMirrorConfig.showFlowchartGutter)
      config.update(_.copy(mode = FractionalEditorMode.Function))
      assert(radio(0, "Function Mode").checked, "the buttons follow the configuration")
      assertEquals(settings.map(setting => all(setting, "input").map(_.getAttribute("name")).distinct.size), List(1, 1, 1, 1))
    }
  }

  test("a program without a single entry point opens at its main class".tag(it.evadid.homepage.support.DesignDecision)) {
    val state = answer("class Main {\n  void draw() {}\n}")
    mounted(view(editor(state))) { root =>
      assertNotEquals(status(root), "Full source")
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

  private lazy val evaLabels = EvaEditorLabels.fromContent(id => Val(english.getOrElse(id.entryKey, id.fullId)))
  private def textarea = dom.document.querySelector("textarea").asInstanceOf[dom.html.TextArea]

  test("the Eva Java tab projects raw transport and publishes structured method edits") {
    val state = Var[ProgrammingState](ProgrammingState.fromRaw(mainClass, Java))
    val trace = it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource(Val(None), () => (), () => ())
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = Seq(Java))), EvaTestContext.environment(evaLabels).copy(trace = Some(trace)))
    assertEquals(EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = Seq(Java))), EvaTestContext.environment(evaLabels)).sideTabs.size, 2,
      "without a way to run the answer, Eva has no program output tab")
    val side = HtmlTabbedElement.selectable(eva.sideTabs, (), Val("Side panel"))
    val close = mount(div(eva.getDomElement(), side.getDomElement()))
    Future.unit.flatMap { _ =>
      val toolbar = one(dom.document.body, ".eva-editor__toolbar")
      assertEquals(all(toolbar, "[role=tablist]").map(_.getAttribute("aria-label")), List("Java editing mode"), "a single language offers no language tabs")
      assert(dom.document.querySelector(".uml-class") == null, "the class diagram is a side tab, not part of the editor")
      assert(dom.document.querySelector(".programming-execution") == null, "only the selected side tab exists")
      click(one(dom.document.body, "[role=tab][aria-label='Class diagram']"))
      assertEquals(all(dom.document.body, ".eva-side-tab .uml-class").map(_.getAttribute("data-uml-class")), List("Main", "Turtle"))
      click(withText(dom.document.body, ".eva-side-tab .uml-entry", "Main").head)
      assertEquals(one(dom.document.body, ".java-function-editor__sync").textContent, "Class view", "choosing in the tab opens the entry")
      click(one(dom.document.body, "[role=tab][aria-label='Program output']"))
      assertEquals(all(dom.document.body, ".programming-execution button").map(_.textContent), List("Run", "Stop", "Download project"))
      assert(dom.document.querySelector("legend") == null, "the settings left with their tab")
      assert(textarea.value.contains("forward(10)"), textarea.value)
      typeInto(textarea, "public static void main(String[] args) { forward(45); }")
      eventually(state.now().toString.contains("forward(45)"), "edit published")
    }.map(_ => assert(state.now().isInstanceOf[ProgrammingStateJavaStructured])).andThen { case _ => close() }
  }

  test("in Eva, a method added in the class diagram tab opens in the function editor") {
    val source = "public class Drawing {\n  static void square(int side) {\n\n  }\n\n  public static void main(String[] args) {\n    square(25);\n  }\n}\n"
    val state = Var[ProgrammingState](ProgrammingState.fromRaw(source, Java))
    val config = Var(EvaEditorConfig(enabledLanguages = Seq(Java)))
    config.update(current => current.copy(fractionalConfig = current.fractionalConfig.copy(
      umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true))))
    val eva = EvaEditor(state, config, EvaTestContext.environment(evaLabels))
    val side = HtmlTabbedElement.selectable(eva.sideTabs, (), Val("Side panel"))
    val close = mount(div(eva.getDomElement(), side.getDomElement()))
    Future.unit.flatMap { _ =>
      val body = dom.document.body
      click(one(body, "[role=tab][aria-label='Class diagram']"))
      click(buttonNamed(all(body, ".uml-class").find(_.getAttribute("data-uml-class") == "Drawing").get, "Add method"))
      typeInto(one(body, "dialog input.block-editor__structure-name"), "drawLine")
      click(buttonNamed(one(body, "dialog[open]"), "Create"))
      eventually(state.now().toString.contains("drawLine"), "method added")
    }.flatMap(_ => eventually(textarea.value.startsWith("public void drawLine()"), "the added method opens: " + textarea.value))
      .andThen { case _ => close() }
  }

  test("Eva keeps the structure editors' configuration across language switches without rebuilding the editor") {
    val state = Var[ProgrammingState](ProgrammingStateJavaStructured.fromRaw("class Main { static void main(String[] args) { forward(10); } }"))
    val config = Var(EvaEditorConfig(enabledLanguages = List(Java, Python)))
    val eva = EvaEditor(state, config, EvaTestContext.environment(evaLabels))
    val close = mount(eva.getDomElement())
    Future.unit.flatMap { _ =>
      val editor = one(dom.document.body, ".java-component-editor")
      click(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), "Full Mode"))
      assertEquals(config.now().fractionalConfig.mode, FractionalEditorMode.Program)
      assert(one(dom.document.body, ".java-component-editor") eq editor, "a mode switch keeps the editor")
      eva.setActiveTab(Python)
    }.map { _ =>
      assert(state.now().isInstanceOf[ProgrammingStatePythonStructured])
      assertEquals(buttonNamed(one(dom.document.body, ".eva-editor__toolbar"), "Full Mode").getAttribute("aria-selected"), "true")
    }.andThen { case _ => close() }
  }

  test("Eva switches between the Java component editor and the Python editor") {
    val errors = Var(Vector.empty[Throwable])
    val collectErrors: Throwable => Unit = error => errors.update(_ :+ error)
    AirstreamError.registerUnhandledErrorCallback(collectErrors)
    val state = Var[ProgrammingState](ProgrammingStateJavaStructured.fromRaw("class Main { static void main(String[] args) { forward(10); } }"))
    val eva = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Java, Python))), EvaTestContext.environment(evaLabels),
      Some(List(JavaComponentLanguage.forEvaTab, it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.PythonComponentLanguage.forEvaTab)))
    val close = mount(eva.getDomElement())
    eva.setActiveTab(Python).flatMap { _ =>
      assert(state.now().isInstanceOf[ProgrammingStatePythonStructured])
      typeInto(textarea, textarea.value.replace("forward(10)", "forward(35)"))
      eventually(state.now().toPythonCode.contains("forward(35)"), "the Python method edit reached the answer")
        .flatMap(_ => eva.setActiveTab(Java))
    }.map { _ =>
      assert(state.now().isInstanceOf[ProgrammingStateJavaStructured])
      assert(textarea.value.contains("forward(35)"), textarea.value)
      assert(!textarea.value.contains("class Main"), "Java opens the function editor")
      assertEquals(errors.now(), Vector.empty)
    }.andThen { case _ =>
      close()
      AirstreamError.unregisterUnhandledErrorCallback(collectErrors)
    }
  }
}
