package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentEditor
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, UmlDisplayConfig}
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.*
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** A Java answer of several modules: the diagram shows all their classes, each class is edited in its own module, a
  * class added in the diagram gets a module of its own, every rename keeps one module whose path follows the class, and
  * the full source asks before merging the modules into one.
  */
class MultiModuleEditorSpec extends UiDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "HTMLDialogElement"
  private val logger = Logger.withNameAndPrefixes(Some("multi-module-test"), PrintToStdLogger.printNothing)
  private lazy val english: Map[String, String] = ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
    .readFileSync("resources/languageMaps/eva/interactionEditor/map-en.json", "utf8").asInstanceOf[String]).obj
    .collect { case (key, ujson.Str(value)) => key.toLowerCase -> value }.toMap
  private lazy val labels = JavaEditorLabels(id => Val(english.getOrElse(id.entryKey, id.fullId)))

  private val mainText = "public class Main {\n  public static void main(String[] args) {\n    forward(new Helper().size);\n  }\n}\n"
  private val helperText = "class Helper {\n  int size = 3;\n}\n"
  private def module(path: String, text: String) =
    TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), text)

  /** The central answer: the editor writes `major` as a MAJOR change and `minor` as a MINOR one; `writes` records which. */
  private final class Central(modules: TextBasedProgramModule*) {
    val value: Var[ProgrammingStateTextBased] = Var(ProgrammingStateTextBased(modules.toVector, Set(KnownDependencies.turtle)))
    val writes: Var[Vector[UpdateImportance]] = Var(Vector.empty)
    private def written(importance: UpdateImportance): Var[ProgrammingStateTextBased] =
      value.zoomLazy[ProgrammingStateTextBased](current => current)((_, next) => { writes.update(_ :+ importance); next })
    val editor: CodeComponentEditor = CodeComponentEditor(JavaComponentLanguage(labels), logger, written(UpdateImportance.MAJOR),
      Val("Loading"), config = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(showStructureButtons = true))),
      partialAnswer = Some(written(UpdateImportance.MINOR)), commitDelay = 200)
    def paths: Vector[String] = value.now().modules.map(_.id.name)
    def text(path: String): String = value.now().modules.find(_.id.name == path).fold(fail(s"No module $path in $paths"))(_.text)
  }
  private def view(component: CodeComponentEditor) = div(component.toolbarControls, component.classDiagram, component.getDomElement())
  private def field(root: dom.Element) = one(root, "textarea.code-mirror-editor__fallback")
  private def heading(root: dom.Element) = one(root, ".java-function-editor__workspace-heading h3").textContent
  private def status(root: dom.Element) = one(root, ".java-function-editor__sync").textContent
  private def entry(root: dom.Element, label: String) = withText(root, ".uml-entry", label).find(_.textContent == label)
    .getOrElse(fail(s"No diagram entry '$label'"))
  private def save(root: dom.Element): Unit = field(root).dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.KeyboardEvent)("keydown",
    js.Dynamic.literal(key = "s", ctrlKey = true, bubbles = true, cancelable = true)).asInstanceOf[dom.Event])

  test("the diagram shows every module's classes; a class chosen there is edited and committed in its own module") {
    val central = Central(module("Main.java", mainText), module("Helper.java", helperText))
    mountedAsync(view(central.editor)) { root =>
      assertEquals(heading(root), "Main.main", "the editor opens at the start, in its module")
      assertEquals(all(root, ".uml-class").map(_.getAttribute("data-uml-class")).filterNot(_ == "Turtle"), List("Main", "Helper"))
      click(entry(root, "Helper"))
      assertEquals(heading(root), "class Helper")
      assertEquals(valueOf(field(root)), helperText.trim)
      typeInto(field(root), helperText.trim.replace("size = 3", "size = 4"))
      eventually(central.text("Helper.java").contains("size = 4"), "the class commits into its module").map { _ =>
        assertEquals(central.paths, Vector("Main.java", "Helper.java"))
        assertEquals(central.text("Main.java"), mainText, "the other module stays as written")
        click(entry(root, "Main"))
        assertEquals(heading(root), "class Main")
        assertEquals(valueOf(field(root)), mainText.trim)
      }
    }
  }

  test("a class added in the diagram is a module of its own, named after the class") {
    val central = Central(module("Main.java", mainText), module("Helper.java", helperText))
    mountedAsync(view(central.editor)) { root =>
      click(buttonNamed(root, "Add class"))
      val dialog = one(root, "dialog")
      typeInto(withText(dialog, "label", "Class name").map(one(_, "input")).head, "SecondMain")
      click(buttonNamed(dialog, "Add class"))
      assertEquals(all(root, "dialog").size, 0)
      assertEquals(central.paths, Vector("Main.java", "Helper.java", "SecondMain.java"))
      assertEquals(central.text("SecondMain.java"), "class SecondMain {\n}\n")
      assertEquals(central.writes.now(), Vector(UpdateImportance.MAJOR))
      assertEquals(heading(root), "class SecondMain")
      click(buttonNamed(root, "Add class"))
      typeInto(withText(one(root, "dialog"), "label", "Class name").map(one(_, "input")).head, "Helper")
      click(buttonNamed(one(root, "dialog"), "Add class"))
      assertEquals(one(one(root, "dialog"), "[role=alert]").textContent, "A class with this name already exists.",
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
      eventually(central.paths.contains("Tool.java"), "the rename commits").flatMap { _ =>
        assertEquals(central.paths, Vector("Main.java", "Tool.java"), "one module, renamed in its place")
        assertEquals(central.text("Tool.java").trim, helperText.trim.replace("class Helper", "class Tool"))
        eventually(heading(root) == "class Tool", "the renamed class stays shown")
      }.map { _ =>
        // Renamed again, the module follows again.
        typeInto(field(root), helperText.trim.replace("class Helper", "class Gadget"))
        save(root)
      }.flatMap(_ => eventually(central.paths.contains("Gadget.java"), s"the next rename commits: ${central.paths}"))
        .flatMap { _ =>
          assertEquals(central.paths, Vector("Main.java", "Gadget.java"), "a path derived from the class follows it again")
          eventually(heading(root) == "class Gadget", s"the renamed class stays shown: ${root.textContent.take(200)}")
        }
    }
  }

  test("renaming a class in the full source of a one-module answer renames the module") {
    val central = Central(module("Helper.java", "public " + mainText.replace("public class Main", "class Helper")))
    mountedAsync(view(central.editor)) { root =>
      click(buttonNamed(root, "Program"))
      assertEquals(status(root), "Full source")
      typeInto(field(root), valueOf(field(root)).replace("class Helper", "class Start"))
      save(root)
      eventually(central.paths == Vector("Start.java"), s"the module follows its class: ${central.paths}").map { _ =>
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
      eventually(central.text("Helper.java").contains("class TOOL"), "the rename commits").map { _ =>
        assertEquals(central.paths, Vector("Main.java", "Helper.java", "Tool.java"))
        assertEquals(one(root, ".java-function-editor__module-clash").textContent,
          "The module keeps its file name: TOOL.java is already another module's.")
      }
    }
  }

  test("the full source of several modules asks first; merging writes them as one module, a MINOR change") {
    val central = Central(module("Main.java", mainText), module("Helper.java", helperText))
    mountedAsync(view(central.editor)) { root =>
      click(buttonNamed(root, "Program"))
      assertEquals(one(root, ".eva-state-dialog__title").textContent, "Several modules")
      assert(one(root, ".eva-state-dialog").textContent.contains("Main.java, Helper.java"), one(root, ".eva-state-dialog").textContent)
      click(buttonNamed(root, "Show the classes"))
      assertEquals(status(root), "Class view")
      click(buttonNamed(root, "Program"))
      eventually(!isDisabled(buttonNamed(root, "Merge and display")), "merging is analysed").flatMap { _ =>
        click(buttonNamed(root, "Merge and display"))
        eventually(central.value.now().modules.size == 1, "the modules are merged")
      }.flatMap(_ => eventually(status(root) == "Full source", "the full source shows the merged module")).map { _ =>
        assertEquals(central.writes.now(), Vector(UpdateImportance.MINOR))
        assert(valueOf(field(root)).contains("class Main") && valueOf(field(root)).contains("class Helper"), valueOf(field(root)))
      }
    }
  }
}
