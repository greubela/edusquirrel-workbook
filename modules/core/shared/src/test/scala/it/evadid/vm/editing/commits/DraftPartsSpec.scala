package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

/** Automatic commits of the parts of held-back drafts ([[DraftParts]]). */
class DraftPartsSpec extends FunSuite {
  private val main = BeEntityName.fromCodeString("Main")
  private val mainClass = ProgramCommits.ownerPath(main)
  private def java(source: String) = ProgrammingStateInternalRepresentation.single(Java, source, Set.empty)
  private def python(source: String) = ProgrammingStateInternalRepresentation.single(Python, source, Set.empty)
  private def javaMethod(name: String) = mainClass / StructureDefinition(StructureType.Function, name, Some(Vector.empty))
  private def pythonFunction(name: String) = StructurePath.moduleCode / StructureDefinition(StructureType.Function, name)

  /** Asserts that the automatic commit of `program` showing `owner` as `edited` writes `committed` as that owner's text
    * and leaves drafts at `left`, with which it shows what `program` showed.
    */
  private def commitsPart(program: ProgrammingStateInternalRepresentation, owner: BeEntityName, edited: String, committed: String,
      left: Set[StructurePath], clue: String): Unit = {
    val shown = program.owners.map((key, text) => key -> (if key == owner then edited else text))
    val drafts = ProgramCommits.drafts(program, shown)
    val automatic = ProgramCommits.automatic(program, drafts)
    assertEquals(automatic.program.owners.find(_._1 == owner).map(_._2), Some(committed), clue)
    assertEquals(automatic.drafts.keySet, left, clue)
    assertEquals(ProgramCommits.shown(automatic.program, automatic.drafts), shown, s"$clue: a commit keeps what the editor shows")
  }

  private val javaClass = "class Main {\n  void a() {\n    int x = 1;\n  }\n\n  void b() {\n    int y = 2;\n  }\n}"
  private val javaProgram = java(javaClass)
  private val field = "int z = 0;\n\n  void a()"

  test("a Java class draft commits its outline with the methods that read; a broken method stays a draft") {
    val outlined = javaClass.replace("void a()", field).replace("int y = 2;", "int y = 3;")
    commitsPart(javaProgram, main, outlined.replace("int x = 1;", "int x = = ;"), outlined, Set(javaMethod("a")), "a broken method")
    commitsPart(javaProgram, main, outlined.replace("int x = 1;", "int x = 1;\n    x += 2;"), outlined, Set(javaMethod("a")),
      "a method whose reading applies a pattern")
  }

  test("a broken Java outline commits the methods that read alone") {
    val edited = javaClass.replace("void a()", "int z = = 0;\n\n  void a()").replace("int y = 2;", "int y = 3;")
    commitsPart(javaProgram, main, edited, javaClass.replace("int y = 2;", "int y = 3;"), Set(mainClass), "a broken field")
  }

  test("a renamed Java method commits as a change of its class") {
    val renamed = javaClass.replace("void a()", "void c()")
    commitsPart(javaProgram, main, renamed.replace("int y = 2;", "int y = = ;"), renamed, Set(javaMethod("b")), "renamed beside a broken method")
  }

  private val pythonModule = "def a():\n    x = 1\n\n\ndef b():\n    y = 2\n\n\na()"

  test("Python module code commits its outline with the functions that read; a broken function stays a draft") {
    val outlined = pythonModule.replace("def a()", "count = 0\n\n\ndef a()").replace("y = 2", "y = 3")
    commitsPart(python(pythonModule), PythonMethodEditing.module, outlined.replace("x = 1", "x = = 1"), outlined,
      Set(pythonFunction("a")), "a broken function")
  }

  test("a broken Python class outline commits the methods that read alone") {
    val box = BeEntityName.fromCodeString("Box")
    val source = "class Box:\n    size = 1\n\n    def a(self):\n        x = 1\n\n    def b(self):\n        y = 2"
    val edited = source.replace("size = 1", "size = = 1").replace("y = 2", "y = 3")
    commitsPart(python(source), box, edited, source.replace("y = 2", "y = 3"), Set(ProgramCommits.ownerPath(box)), "a broken attribute")
  }

  private val javaBody = javaClass.replace("int x = 1;", "int x = 1;\n    int w = 2;\n    int v = 3;")

  test("a held-back Java method commits the runs of statements that read") {
    val changed = javaBody.replace("int x = 1;", "int x = 5;")
    commitsPart(java(javaBody), main, changed.replace("int v = 3;", "int v = = 3;"), changed, Set(javaMethod("a")), "a broken statement")
    commitsPart(java(javaBody), main, changed.replace("int w = 2;", "int w = 2;\n    w += 1;"), changed, Set(javaMethod("a")),
      "a statement whose reading applies a pattern")
  }

  test("a held-back Java method whose runs only apply a pattern together stays a draft") {
    val counting = javaClass.replace("int x = 1;",
      "int i = 0;\n    while (i < 3) {\n      i = i + 1;\n    }\n    int j = i;\n    int k = 0;\n    int m = i;")
    val program = java(counting)
    val edited = counting.replace("\n    int j = i;", "").replace("\n    int m = i;", "")
    val drafts = ProgramCommits.drafts(program, Vector(main -> edited))
    val automatic = ProgramCommits.automatic(program, drafts)
    assertEquals(automatic.rewritten.keySet, Set(javaMethod("a")), "the whole draft makes a counting loop")
    assertEquals((automatic.program, automatic.drafts), (program, drafts), "each run alone commits, together they do not")
    val alone = counting.replace("\n    int j = i;", "")
    commitsPart(program, main, alone, alone, Set.empty, "one run alone is no rewrite")
  }

  private val pythonBody = "def f():\n    x = 1\n    w = 2\n    v = 3\n\n\nf()"

  test("a held-back Python function commits the runs of statements that read") {
    val changed = pythonBody.replace("x = 1", "x = 5")
    commitsPart(python(pythonBody), PythonMethodEditing.module, changed.replace("v = 3", "v = = 3"), changed, Set(pythonFunction("f")),
      "a broken statement")
  }

  test("a held-back Python function whose runs only apply a pattern together stays a draft") {
    val counting = "def f():\n    i = 0\n    while i < 3:\n        i = i + 1\n    j = i\n    k = 0\n    m = i\n\n\nf()"
    val program = python(counting)
    val edited = counting.replace("\n    j = i", "").replace("\n    m = i", "")
    val drafts = ProgramCommits.drafts(program, Vector(PythonMethodEditing.module -> edited))
    val automatic = ProgramCommits.automatic(program, drafts)
    assertEquals(automatic.rewritten.keySet, Set(pythonFunction("f")), "the whole draft makes a counting loop")
    assertEquals((automatic.program, automatic.drafts), (program, drafts), "each run alone commits, together they do not")
  }
}
