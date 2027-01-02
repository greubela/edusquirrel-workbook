package it.evadid.homepage.webElements.editor.code.component.javaeditor

import it.evadid.homepage.webElements.editor.code.component.CodeComponentLabels
import it.evadid.homepage.webElements.editor.code.component.JavaComponentLanguage
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.webElements.InteractionEditorTexts
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.component.CodeComponentEditor
import it.evadid.workbook.session.user.{FractionalCodeEditorConfig, UmlDisplayConfig}
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.*
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** An answer of several modules: UML Mode's diagram shows all their classes and a box for each module's code, each box
  * is edited in its own module, a class added in the diagram gets a module of its own, and every rename keeps one module
  * whose path follows the class.
  */
class MultiModuleEditorSpec extends UiDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "HTMLDialogElement"

  private val logger = Logger.withNameAndPrefixes(Some("multi-module-test"), PrintToStdLogger.printNothing)
  private lazy val labels = CodeComponentLabels(id => Val(InteractionEditorTexts(id)), InteractionEditorTexts.messages, InteractionEditorLabel.JavaEditor)

  private val mainText = "public class Main {\n  public static void main(String[] args) {\n    forward(new Helper().size);\n  }\n}\n"
  private val helperText = "class Helper {\n  int size = 3;\n}\n"

  private def module(path: String, text: String) =
    TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), text)

  /** The central answer: the editor writes `major` as a MAJOR change and `minor` as a MINOR one; `writes` records which. */
  private final class Central(modules: TextBasedProgramModule*) {
    val value: Var[ProgrammingStateTextBased] = Var(ProgrammingStateTextBased(modules.toVector, Set(KnownDependencies.turtle)))
    val writes: Var[Vector[UpdateImportance]] = Var(Vector.empty)

    private def written(importance: UpdateImportance): Var[ProgrammingStateTextBased] =
      value.zoomLazy[ProgrammingStateTextBased](current => current)((_, next) => {
        writes.update(_ :+ importance);
        next
      })

    val editor: CodeComponentEditor = CodeComponentEditor(JavaComponentLanguage(labels), logger, written(UpdateImportance.MAJOR),
      Val("Loading"), config = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(showStructureButtons = true))),
      partialAnswer = Some(written(UpdateImportance.MINOR)), commitDelay = 200)

    def paths: Vector[String] = value.now().modules.map(_.id.name)

    def text(path: String): String = value.now().modules.find(_.id.name == path).fold(fail(s"No module $path in $paths"))(_.text)
  }

  private def view(component: CodeComponentEditor) = div(component.toolbarControls, component.footerControls, component.getDomElement())

  private def field(root: dom.Element) = one(root, "textarea.code-mirror-editor__fallback")

  private def heading(root: dom.Element) = one(root, ".structure-editor__workspace-heading h3").textContent

  private def status(root: dom.Element) = one(root, ".structure-editor__sync").textContent

  /** Switches to UML Mode unless the class diagram is shown. */
  private def diagram(root: dom.Element): Unit = if root.querySelector(".class-diagram") == null then click(buttonNamed(root, "Diagram"))

  /** The diagram's entry `label`, in UML Mode. */
  private def entry(root: dom.Element, label: String) = {
    diagram(root)
    withText(root, ".uml-entry", label).find(_.textContent == label).getOrElse(fail(s"No diagram entry '$label'"))
  }

  /** The names of the diagram's boxes, in UML Mode, without the library's. */
  private def boxes(root: dom.Element) = {
    diagram(root);
    all(root, ".uml-class").map(_.getAttribute("data-uml-class")).filterNot(_ == "Turtle")
  }

  private def save(root: dom.Element): Unit = field(root).dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.KeyboardEvent)("keydown",
    js.Dynamic.literal(key = "s", ctrlKey = true, bubbles = true, cancelable = true)).asInstanceOf[dom.Event])

  test("the diagram shows every module's classes; a class chosen there is edited and committed in its own module") {
    val central = Central(module("Main.java", mainText), module("Helper.java", helperText))
    mountedAsync(view(central.editor)) { root =>
      assertEquals(heading(root), "class Main", "the editor opens at the start, in its module")
      assertEquals(boxes(root), List("Main", "Helper"))
      click(entry(root, "Helper"))
      assertEquals(heading(root), "class Helper")
      assertEquals(valueOf(field(root)), helperText.trim)
      typeInto(field(root), helperText.trim.replace("size = 3", "size = 4"))
      pollUntil(central.text("Helper.java").contains("size = 4"), "the class commits into its module").map { _ =>
        assertEquals(central.paths, Vector("Main.java", "Helper.java"))
        assertEquals(central.text("Main.java"), mainText, "the other module stays as written")
        click(entry(root, "Main"))
        assertEquals(heading(root), "class Main")
        assertEquals(valueOf(field(root)), mainText.trim)
      }
    }
  }

  test("one click on an entry of another module opens it: its class, its function and its attribute's dialog") {
    val toolText = "class Tool {\n  int size = 3;\n  int twice() {\n    return size * 2;\n  }\n}\n"

    def opened(choose: dom.Element => dom.Element)(check: dom.Element => Unit): Future[Unit] = {
      val central = Central(module("Main.java", mainText), module("Tool.java", toolText))
      mountedAsync(view(central.editor)) { root =>
        assertEquals(heading(root), "class Main", "the editor opens in the module of the start")
        click(choose(root))
        check(root)
        Future.unit
      }
    }

    def member(root: dom.Element, name: String) = {
      diagram(root);
      all(root, ".uml-entry")
    }.find(found => found.textContent.contains(name) &&
      Option(found.closest(".uml-class")).exists(_.getAttribute("data-uml-class") == "Tool")).getOrElse(fail(s"No member $name of Tool"))

    opened(entry(_, "Tool")) { root =>
      assertEquals(heading(root), "class Tool")
      assertEquals(valueOf(field(root)), toolText.trim)
    }.flatMap(_ => opened(member(_, "twice")) { root =>
      assertEquals(heading(root), "class Tool", "a function is the focus of its class's code")
      assertEquals(valueOf(field(root)), toolText.trim)
    }).flatMap(_ => opened(member(_, "size")) { root =>
      val dialog = one(root, "dialog")
      assertEquals(valueOf(withText(dialog, "label", "Name").map(one(_, "input")).head), "size")
      assertEquals(heading(root), "class Tool")
    })
  }

  test("a class added in the diagram is a module of its own, named after the class") {
    val central = Central(module("Main.java", mainText), module("Helper.java", helperText))
    mountedAsync(view(central.editor)) { root =>
      diagram(root)
      click(buttonNamed(root, "Add class"))
      val dialog = one(root, "dialog")
      typeInto(withText(dialog, "label", "Name").map(one(_, "input")).head, "SecondMain")
      click(buttonNamed(dialog, "Add class"))
      assertEquals(all(root, "dialog").size, 0)
      assertEquals(central.paths, Vector("Main.java", "Helper.java", "SecondMain.java"))
      assertEquals(central.text("SecondMain.java"), "class SecondMain {\n}\n")
      assertEquals(central.writes.now(), Vector(UpdateImportance.MAJOR))
      assertEquals(heading(root), "class SecondMain")
      diagram(root)
      click(buttonNamed(root, "Add class"))
      typeInto(withText(one(root, "dialog"), "label", "Name").map(one(_, "input")).head, "Helper")
      click(buttonNamed(one(root, "dialog"), "Add class"))
      assertEquals(one(one(root, "dialog"), "[role=alert]").textContent, "This already exists. Choose another name.",
        "a class of another module is taken as well")
      Future.unit
    }
  }

  test("renaming a class in its class editor renames its module: one module, in its place, its path following the class") {
    val central = Central(module("Main.java", mainText), module("Helper.java", helperText))
    mountedAsync(view(central.editor)) { root =>
      click(entry(root, "Helper"))
      typeInto(field(root), helperText.trim.replace("class Helper", "class Tool"))
      save(root)
      pollUntil(central.paths.contains("Tool.java"), "the rename commits").flatMap { _ =>
          assertEquals(central.paths, Vector("Main.java", "Tool.java"), "one module, renamed in its place")
          assertEquals(central.text("Tool.java").trim, helperText.trim.replace("class Helper", "class Tool"))
          pollUntil(heading(root) == "class Tool", "the renamed class stays shown")
        }.map { _ =>
          // Renamed again, the module follows again.
          typeInto(field(root), helperText.trim.replace("class Helper", "class Gadget"))
          save(root)
        }.flatMap(_ => pollUntil(central.paths.contains("Gadget.java"), s"the next rename commits: ${central.paths}"))
        .flatMap { _ =>
          assertEquals(central.paths, Vector("Main.java", "Gadget.java"), "a path derived from the class follows it again")
          pollUntil(heading(root) == "class Gadget", s"the renamed class stays shown: ${root.textContent.take(200)}")
        }
    }
  }

  test("renaming the only class of a one-module answer renames the module") {
    val central = Central(module("Helper.java", "public " + mainText.replace("public class Main", "class Helper")))
    mountedAsync(view(central.editor)) { root =>
      click(entry(root, "Helper"))
      assertEquals(status(root), "Code view")
      typeInto(field(root), valueOf(field(root)).replace("class Helper", "class Start"))
      save(root)
      pollUntil(central.paths == Vector("Start.java"), s"the module follows its class: ${central.paths}").map { _ =>
        assert(central.text("Start.java").contains("class Start"))
      }
    }
  }

  test("a rename to a path another module has keeps the module's path and says so") {
    val central = Central(module("Main.java", mainText), module("Helper.java", helperText), module("Tool.java", "class Tool {\n}\n"))
    mountedAsync(view(central.editor)) { root =>
      click(entry(root, "Helper"))
      typeInto(field(root), helperText.trim.replace("class Helper", "class TOOL"))
      save(root)
      pollUntil(central.text("Helper.java").contains("class TOOL"), "the rename commits").map { _ =>
        assertEquals(central.paths, Vector("Main.java", "Helper.java", "Tool.java"))
        assertEquals(one(root, ".structure-editor__module-clash").textContent,
          "The module keeps its file name: TOOL.java is already another module's.")
      }
    }
  }

  test("a class typed next to a class in the class editor commits into a module of its own; nothing asks to merge") {
    val central = Central(module("Main.java", mainText), module("Helper.java", helperText))
    mountedAsync(view(central.editor)) { root =>
      click(entry(root, "Helper"))
      typeInto(field(root), helperText.trim + "\n\nclass Tool {\n  int width;\n}")
      save(root)
      pollUntil(central.paths == Vector("Main.java", "Helper.java", "Tool.java"), s"the class gets a module: ${central.paths}").map { _ =>
        assertEquals(central.text("Helper.java").trim, helperText.trim)
        assertEquals(central.text("Tool.java"), "class Tool {\n  int width;\n}\n")
        assertEquals(heading(root), "class Helper", "the class editor stays on its class")
        assertEquals(all(root, ".eva-state-dialog").size, 0)
        assertEquals(boxes(root), List("Main", "Helper", "Tool"))
      }
    }
  }

  test("a .jsh module's loose statements are the box of the global code: one click opens it or its method, edits stay loose statements") {
    val script = "static int count = 0;\n\nint twice(int x) {\n  count = count + 1;\n  return 2 * x;\n}\n\nforward(twice(new Helper().size));"
    val central = Central(module("Helper.java", helperText),
      TextBasedProgramModule(ModuleIdPathBased("draw.jsh"), ModuleFormat(SourceKind.JavaStatements, ModuleEncoding.Source), script))

    def ofScript(label: String) = {
      diagram(root = dom.document.body);
      all(dom.document.body, ".uml-class[data-uml-class='__main__'] .uml-entry")
    }
      .find(_.textContent.contains(label)).getOrElse(fail(s"No entry $label of the global code"))

    mountedAsync(view(central.editor)) { root =>
      assertEquals(boxes(root), List("__main__", "Helper"))
      click(ofScript("Global code"))
      assertEquals((status(root), heading(root), valueOf(field(root))), ("Code view", "Global code", script))
      click(ofScript("twice"))
      assertEquals((heading(root), valueOf(field(root))), ("Global code", script), "a function is the focus of its module code")
      typeInto(field(root), valueOf(field(root)).replace("2 * x", "3 * x"))
      pollUntil(central.text("draw.jsh").contains("3 * x"), "the method commits into the loose statements").map { _ =>
        assertEquals(central.text("draw.jsh"), script.replace("2 * x", "3 * x"), "no class wraps them")
        assertEquals(central.paths, Vector("Helper.java", "draw.jsh"))
        assertEquals(central.value.now().modules(1).format.kind, SourceKind.JavaStatements)
      }
    }
  }

  test("every Python module's code is a box of its own, opened in Class Mode and edited in its module") {
    import it.evadid.homepage.webElements.editor.code.component.ModuleComponentLanguage
    def python(path: String, text: String) =
      TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)

    val toolsText = "def helper():\n    return 2\n\nprint(helper())\n"
    val state = Var(ProgrammingStateTextBased(Vector(python("main.py", "print(1)\n"), python("lib/tools.py", toolsText)), Set.empty))
    val component = CodeComponentEditor(ModuleComponentLanguage.python(CodeComponentLabels(id => Val(InteractionEditorTexts(id)), InteractionEditorTexts.messages, InteractionEditorLabel.PythonEditor)),
      logger, state, Val("Loading"), commitDelay = 200)

    def text(path: String) = state.now().modules.find(_.id.name == path).get.text

    mountedAsync(view(component)) { root =>
      assertEquals(boxes(root), List("__main__", "tools"))
      click(entry(root, "tools"))
      assertEquals(status(root), "Code view")
      assertEquals(heading(root), "tools")
      assertEquals(valueOf(field(root)), toolsText.trim)
      typeInto(field(root), toolsText.trim.replace("return 2", "return 3"))
      pollUntil(text("lib/tools.py").contains("return 3"), "the module code commits into its module").map { _ =>
        assertEquals(text("main.py"), "print(1)\n", "the other module stays as written")
        assertEquals(state.now().modules.map(_.id.name), Vector("main.py", "lib/tools.py"))
        click(entry(root, "Global code"))
        assertEquals(heading(root), "Global code")
        assertEquals(valueOf(field(root)), "print(1)")
      }
    }
  }
}
