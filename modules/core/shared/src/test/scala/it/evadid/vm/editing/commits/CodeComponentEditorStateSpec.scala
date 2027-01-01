package it.evadid.vm.editing.commits

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.uml.UmlEntityKey
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.project.*
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased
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
    assertEquals(opened.diagram.moduleOf(UmlEntityKey("Helper", None)), Some(path("Helper.java")))
    val focused = opened.focusedOn(path("Helper.java"))
    assertEquals(focused.text, helper("Helper").text)
    val edited = focused.withText(focused.text.replace("2 * x", "x + x"))
    assertEquals(edited.focusedOn(path("Main.java")), edited, "drafts keep the focus until committed")
    val committed = edited.committed(edited.forcedCommit)
    assertEquals(committed.fullProgram.modules.map(_.text), Vector(helper("Helper").text.replace("2 * x", "x + x"), main.text))
    assertEquals(names(committed), Vector("Helper.java", "Main.java"))
  }

  test("formatting lays out the focused module as committed, keeps the other modules and waits for drafts to be committed") {
    val focused = CodeComponentEditorState.of(program(main, helper("Helper"))).focusedOn(path("Helper.java"))
    val formatted = focused.formatted.toOption.getOrElse(fail("the helper formats"))
    val laidOut = ProgrammingStateConverter.formatted(focused.focused).toOption.getOrElse(fail("the helper formats")).text
    assertNotEquals(laidOut, helper("Helper").text)
    assertEquals(formatted.fullProgram.modules.map(_.text), Vector(main.text, laidOut))
    assertEquals(formatted.focus, focused.focus)
    val drafted = focused.withText(focused.text.replace("2 * x", "x + x"))
    assertEquals(drafted.formatted.toOption, Some(drafted), "drafts changing the module are committed first")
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

  test("a function the template defines differently resets to the template's text alone; drafts count, the rest stays") {
    import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
    val template = program(main, helper("Helper"))
    // Main's main and Helper's twice differ from the template; Helper's half is not the template's.
    val changed = program(main.copy(text = main.text.replace("twice(2)", "twice(5)")), module(path("Helper.java"), java,
      "class Helper {\n    static int twice(int x) { return x + x; }\n\n    static int half(int x) { return x / 2; }\n}\n"))
    val state = CodeComponentEditorState.of(changed)

    def function(owner: String, name: String) = state.diagram.classes.find(_.name == owner).flatMap(_.functions.find(_.name == name)).get.key

    assertEquals(state.differingFrom(template), Set(function("Main", "main"), function("Helper", "twice")))
    val reset = state.withTemplateFunction(template, function("Helper", "twice"))
    assertEquals(reset.fullProgram.moduleTexts, Vector(changed.modules(0).text,
      "class Helper {\n    static int twice(int x) { return 2 * x; }\n\n    static int half(int x) { return x / 2; }\n}\n"))
    assertEquals(reset.differingFrom(template), Set(function("Main", "main")))
    assertEquals(reset.withTemplateFunction(template, function("Helper", "half")), reset, "a function the template lacks stays")
    // A draft is what the editor shows: one differing from the template is offered, and the reset drops it.
    val drafted = CodeComponentEditorState.of(template).withText(main.text.replace("twice(2)", "twice(7)"))
    assertEquals(drafted.differingFrom(template), Set(function("Main", "main")))
    val undone = drafted.withTemplateFunction(template, function("Main", "main"))
    assertEquals((undone.fullProgram, undone.uncommittedChanges), (template, Map.empty))
    // Python's module functions are compared as well; the module code's statements are no function.
    val script = ProgrammingStateTextBased.fromRaw("def twice(x):\n    return 2 * x\n\nprint(twice(2))\n", Python)
    val scriptChanged = ProgrammingStateTextBased.fromRaw("def twice(x):\n    return x + x\n\nprint(twice(3))\n", Python)
    val Seq(twice) = TemplateFunctions.differing(scriptChanged, script).keys.toSeq: @unchecked
    assertEquals(TemplateFunctions.reset(scriptChanged, script, twice).map(_.moduleTexts),
      Some(Vector("def twice(x):\n    return 2 * x\n\nprint(twice(3))")))
    // A template of another language converts through the shared tree, as the program converted from it does.
    val converted = TemplateFunctions.of(script, Java).getOrElse(fail("the template converts"))
    assertEquals(converted.associatedLanguages, Set[AppLanguage.ProgrammingLanguage](Java))
    assertEquals(TemplateFunctions.differing(script.toJavaState, converted), Map.empty)
    assertEquals(TemplateFunctions.of(template, Java), Some(template))
  }

  test("Python: each module holding module code has its box, the script module's named __main__; classes of every module are drawn") {
    val box = module(path("Box.py"), python, "class Box:\n    side = 1\n")
    val script = module(path("main.py"), python, "from Box import Box\n\nprint(Box().side)\n")
    val tools = module(path("lib/tools.py"), python, "def double(x):\n    return 2 * x\n")
    val state = CodeComponentEditorState.of(program(box, script, tools))

    def key(name: String) = UmlEntityKey(name, None)

    assertEquals(state.diagram.classes.map(found => found.name -> found.origin.definingModule).toSet,
      Set[(String, Option[it.evadid.vm.conversion.project.ModuleId])]("__main__" -> Some(path("main.py")), "tools" -> Some(path("lib/tools.py")), "Box" -> Some(path("Box.py"))))
    assertEquals(state.diagram.moduleOf(key("tools")), Some(path("lib/tools.py")))
    val focused = state.focusedOn(path("lib/tools.py"))
    assertEquals(focused.boxOf(PythonMethodEditing.module).map(_.name), Some("tools"))
    assertEquals(focused.inDiagram(key("__main__")), key("tools"), "the module's own diagram names its module code __main__")
    assertEquals(focused.functionsOf(PythonMethodEditing.module, tools.text).map((found, function) => (found, function.name)),
      Vector((focused.boxOf(PythonMethodEditing.module).get.functions.head.key, "double")), "its functions are the box's entries")
    val crate = renamed(state, path("Box.py"), "Box", "Crate")
    assertEquals(names(crate), Vector("Crate.py", "main.py", "lib/tools.py"))
  }

  test("Java: classes a commit adds to a module get modules of their own; the module keeps its class") {
    val state = CodeComponentEditorState.of(program(main, helper("Helper"))).focusedOn(path("Helper.java"))
    val drafted = state.withText(state.text + "\nclass Tool {\n    int size;\n}\n\nclass Gadget {\n}\n")
    val committed = drafted.committed(drafted.forcedCommit)
    assertEquals(names(committed), Vector("Main.java", "Helper.java", "Tool.java", "Gadget.java"))
    assertEquals(committed.fullProgram.modules(1).text.trim, helper("Helper").text.trim)
    assertEquals(committed.fullProgram.modules(2).text, "class Tool {\n    int size;\n}\n")
    assertEquals(committed.focus, path("Helper.java"))
    assertEquals(committed.uncommittedChanges, Map.empty)
    // A class replaced by two: the module is renamed after the first, the second gets its own.
    val replaced = state.withText("class Box {\n}\n\nclass Crate {\n}\n")
    assertEquals(names(replaced.committed(replaced.forcedCommit)), Vector("Main.java", "Box.java", "Crate.java"))
    // In a module of two classes, a renamed class stays: the gained class in the place of the lost one.
    val single = CodeComponentEditorState.of(program(module(path("Main.java"), java, main.text + "\n" + helper("Helper").text)))
    val renaming = single.withText(single.text.replace("class Helper", "class Tool"))
    assertEquals(names(renaming.committed(renaming.forcedCommit)), Vector("Main.java"))
    // A class's overloads are its box's entries in declaration order, also in text typed beyond the state.
    val overloads = "class Helper {\n    static int twice(int x) { return 2 * x; }\n    static int twice(int x, int y) { return x + y; }\n}\n"
    val found = state.functionsOf(BeEntityName.fromCodeString("Helper"), overloads)
    assertEquals(found.map((key, function) => (key.className, key.member.map(_.occurrence), function.parameters.size)),
      Vector(("Helper", Some(0), 1)), "the second overload has no entry until it is in the state")
    val bothDrafted = state.withText(overloads)
    assertEquals(bothDrafted.functionsOf(BeEntityName.fromCodeString("Helper"), overloads).map((key, function) => (key.member.map(_.occurrence), function.parameters.size)),
      Vector((Some(0), 1), (Some(1), 2)))
  }

  test("a .jsh module's loose statements are its module code: a box Main of its methods, edited back as loose statements") {
    import it.evadid.vm.uml.UmlEntityKey
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    import it.evadid.vm.editing.text.PythonMethodEditing
    val statements = ModuleFormat(SourceKind.JavaStatements, ModuleEncoding.Source)
    val text = "static int count = 0;\n\nint twice(int x) {\n    count = count + 1;\n    return 2 * x;\n}\n\nSystem.out.println(Helper.twice(twice(3)));"
    val state = CodeComponentEditorState.of(program(helper("Helper"), module(path("draw.jsh"), statements, text))).focusedOn(path("draw.jsh"))
    assertEquals((state.definedClasses.keys.toVector, state.mainScript), (Vector.empty, text))
    val box = state.diagram.classes.find(_.origin.definingModule.contains(path("draw.jsh"))).get
    assertEquals((box.name, box.sourceKey, box.path), ("Main", PythonMethodEditing.module, Some(StructurePath.moduleCode)))
    assertEquals((box.attributes.map(_.name), box.functions.map(_.name)), (Vector("count"), Vector("twice")))
    val twice = StructurePath.moduleCode / StructureDefinition(StructureType.Function, "twice", Some(Vector("int")))
    assertEquals(box.functions.head.path, Some(twice))
    assertEquals(state.functionsOf(PythonMethodEditing.module, text).map((key, function) => (key, function.name)), Vector((box.functions.head.key, "twice")))
    assertEquals(state.inDiagram(UmlEntityKey("Main", None)).className, "Main", "the module's own diagram names it Main as well")
    // A method's edit is a draft of the method within the module code, committed into the loose statements.
    val edited = text.replace("return 2 * x;", "return 3 * x;")
    val drafted = state.withOwners(Vector(PythonMethodEditing.module -> edited))
    assertEquals(drafted.uncommittedChanges.keySet, Set(twice))
    val committed = drafted.committed(drafted.forcedCommit)
    assertEquals(committed.fullProgram.modules(1), module(path("draw.jsh"), statements, edited), "no class wraps the statements")
    assertEquals(committed.fullProgram.toBeExpression.startupRun.stdout, "18\n")
    // A class typed there stays in the module; a class added in the diagram gets a compilation unit of its own.
    val withClass = committed.withOwners(Vector(BeEntityName.fromCodeString("Box") -> "class Box {\n}", PythonMethodEditing.module -> edited))
    assertEquals(withClass.committed(withClass.forcedCommit).fullProgram.modules.map(_.id.name), Vector("Helper.java", "draw.jsh"))
    assertEquals(committed.withModule("Tool", "class Tool {\n}\n").fullProgram.modules.map(_.format.kind),
      Vector(SourceKind.JavaCompilationUnit, SourceKind.JavaStatements, SourceKind.JavaCompilationUnit))
  }
}
