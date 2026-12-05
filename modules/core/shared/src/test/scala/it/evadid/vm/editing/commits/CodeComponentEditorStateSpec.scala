package it.evadid.vm.editing.commits

import it.evadid.vm.conversion.project.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased
import munit.FunSuite

class CodeComponentEditorStateSpec extends FunSuite {
  private val java = ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source)
  private val python = ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source)
  private def module(id: ModuleId, format: ModuleFormat, text: String) = TextBasedProgramModule(id, format, text)
  private def path(name: String): ModuleId = ModuleIdPathBased(name)
  private val main = module(path("Main.java"), java,
    "class Main {\n    public static void main(String[] args) {\n        System.out.println(Helper.twice(2));\n    }\n}\n")
  private def helper(name: String, id: ModuleId = path("Helper.java"), visibility: String = "") =
    module(id, java, s"${visibility}class $name {\n    static int twice(int x) { return 2 * x; }\n}\n")
  private def program(modules: TextBasedProgramModule*) = ProgrammingStateTextBased(modules.toVector, Set.empty)
  private def names(state: CodeComponentEditorState) = state.fullProgram.modules.map(_.id.name)

  /** `state` focused on `id` with its class `from` renamed to `to` as typed, committed by force. */
  private def renamed(state: CodeComponentEditorState, id: ModuleId, from: String, to: String): CodeComponentEditorState = {
    val focused = state.focusedOn(id)
    val drafted = focused.withText(focused.text.replace(s"class $from", s"class $to"))
    drafted.committed(drafted.forcedCommit)
  }

  test("the editor edits one module at a time: opened on the module holding the start, the diagram shows every module's classes") {
    val opened = CodeComponentEditorState.of(program(helper("Helper"), main))
    assertEquals(opened.focus, path("Main.java"))
    assertEquals(opened.definedClasses.keys.map(_.spelling()).toVector, Vector("Main"))
    assertEquals(opened.diagram.classes.map(_.name).toSet, Set("Main", "Helper"))
    assertEquals(opened.moduleOf(BeEntityName.fromCodeString("Helper")), Some(path("Helper.java")))
    val focused = opened.focusedOn(path("Helper.java"))
    assertEquals(focused.text, helper("Helper").text)
    val edited = focused.withText(focused.text.replace("2 * x", "x + x"))
    assertEquals(edited.focusedOn(path("Main.java")), edited, "drafts keep the focus until committed")
    val committed = edited.committed(edited.forcedCommit)
    assertEquals(committed.fullProgram.modules.map(_.text), Vector(helper("Helper").text.replace("2 * x", "x + x"), main.text))
    assertEquals(names(committed), Vector("Helper.java", "Main.java"))
  }

  test("renaming a class renames its module in place, one module: a derived path or a UUID follows, a path of its own stays") {
    val state = CodeComponentEditorState.of(program(main, helper("Helper")))
    val tool = renamed(state, path("Helper.java"), "Helper", "Tool")
    assertEquals(names(tool), Vector("Main.java", "Tool.java"))
    assertEquals(tool.fullProgram.modules(1).text.trim, helper("Tool").text.trim, "the same content apart from the rename")
    assertEquals(tool.focus, path("Tool.java"))
    val uuid = ModuleIdUuidBased(_root_.java.util.UUID.randomUUID())
    assertEquals(names(renamed(CodeComponentEditorState.of(program(main, helper("Helper", uuid))), uuid, "Helper", "Tool")),
      Vector("Main.java", "Tool.java"))
    val own = renamed(CodeComponentEditorState.of(program(main, helper("Helper", path("util/Tools.java")))), path("util/Tools.java"), "Helper", "Tool")
    assertEquals(names(own), Vector("Main.java", "util/Tools.java"))
    val public = renamed(CodeComponentEditorState.of(program(main, helper("Helper", path("util/Tools.java"), "public "))), path("util/Tools.java"), "Helper", "Tool")
    assertEquals(names(public), Vector("Main.java", "util/Tool.java"), "Java names a public class's file after it")
  }

  test("a rename to another module's path keeps the path and names the clash") {
    val state = CodeComponentEditorState.of(program(main, helper("Helper"), helper("Tool", path("Tool.java"))))
    val clashing = renamed(state, path("Helper.java"), "Helper", "TOOL")
    assertEquals(names(clashing), Vector("Main.java", "Helper.java", "Tool.java"))
    assertEquals(clashing.clashing, Some("TOOL.java"))
  }

  test("a new module is named after its class, and an outside change keeps the focused module's drafts") {
    val state = CodeComponentEditorState.of(program(main))
    val added = state.withModule("SecondMain", "class SecondMain {\n}\n")
    assertEquals(names(added), Vector("Main.java", "SecondMain.java"))
    assertEquals(added.focus, path("SecondMain.java"))
    val drafted = added.withText("class SecondMain {\n    int size;\n}\n")
    val outside = program(main.copy(text = main.text.replace("2)", "3)")), added.fullProgram.modules(1))
    val rebased = drafted.rebasedOn(outside)
    assertEquals(rebased.uncommittedChanges, drafted.uncommittedChanges)
    assertEquals(rebased.fullProgram, outside)
  }

  test("Python: the module code box is the first module's holding module code; classes of every module are drawn") {
    val box = module(path("Box.py"), python, "class Box:\n    side = 1\n")
    val script = module(path("main.py"), python, "from Box import Box\n\nprint(Box().side)\n")
    val state = CodeComponentEditorState.of(program(box, script))
    assertEquals(state.diagram.classes.map(_.sourceKey.spelling()).toSet, Set(it.evadid.vm.editing.text.PythonMethodEditing.module.spelling(), "Box"))
    assertEquals(state.moduleOf(it.evadid.vm.editing.text.PythonMethodEditing.module), Some(path("main.py")))
    val crate = renamed(state, path("Box.py"), "Box", "Crate")
    assertEquals(names(crate), Vector("Crate.py", "main.py"))
  }
}
