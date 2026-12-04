package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

class ProgramCommitsSpec extends FunSuite {
  private val main = BeEntityName.fromCodeString("Main")
  private def java(source: String) = ProgrammingStateInternalRepresentation.single(Java, source, Set.empty)
  private def python(source: String) = ProgrammingStateInternalRepresentation.single(Python, source, Set.empty)
  private def drafts(program: ProgrammingStateInternalRepresentation, source: String) =
    ProgramCommits.drafts(program, Vector(main -> source))

  private val mainClass = ProgramCommits.ownerPath(main)
  private def method(name: String) = mainClass / StructureDefinition(StructureType.Function, name, Some(Vector.empty))
  private val original = "class Main {\n  void a() {\n    int x = 1;\n  }\n\n  void b() {\n    int y = 2;\n  }\n}"
  private val program = java(original)

  test("drafts are keyed by the committed methods they change and show the owners as written") {
    val edited = original.replace("int x = 1", "int x = 3")
    val found = drafts(program, edited)
    assertEquals(found.keySet, Set(method("a")))
    assertEquals(ProgramCommits.shown(program, found), Vector(main -> edited))
    assertEquals(drafts(program, original), Map.empty, "the committed owners are no drafts")
    assert(ProgramCommits.pending(program, found))
  }

  test("a change outside the methods is a draft of its owner; a new class one of the whole program") {
    val renamed = original.replace("class Main {", "class Main extends Object {")
    assertEquals(drafts(program, renamed).keySet, Set(mainClass))
    val added = ProgramCommits.drafts(program, Vector(main -> original, BeEntityName.fromCodeString("Box") -> "\n\nclass Box {\n}"))
    assertEquals(added.keySet, Set(StructurePath.program))
    val (committed, left) = ProgramCommits.committed(program, added, added.keySet)
    assertEquals(committed.definedClasses.keys.toSeq.map(_.spelling()), Seq("Main", "Box"))
    assertEquals(left, Map.empty)
  }

  test("forced commits take easy and unreadable drafts; automatic ones only the easy ones") {
    val edited = original.replace("int x = 1;", "int x = 3;").replace("int y = 2;", "int y = = ;")
    val found = drafts(program, edited)
    assertEquals(ProgramCommits.sizes(program, found), Map(method("a") -> CommitSize.Easy, method("b") -> CommitSize.Unreadable))
    val automatic = ProgramCommits.automatic(program, found)
    assertEquals(automatic.program.definedClasses(main), original.replace("int x = 1;", "int x = 3;"))
    assertEquals(automatic.drafts.keySet, Set(method("b")), "the unreadable method stays a draft, keyed in the committed program")
    assertEquals(ProgramCommits.shown(automatic.program, automatic.drafts), Vector(main -> edited), "a commit keeps what the editor shows")
    val forced = ProgramCommits.forced(program, found)
    assertEquals(forced.program.definedClasses(main), edited)
    assertEquals(forced.drafts, Map.empty)
  }

  test("a method that changes how the rest of its class reads is impossible and never commits") {
    val edited = original.replace("int x = 1;\n  }", "int x = 1;\n  if (true) {\n  }")
    val found = drafts(program, edited)
    assertEquals(ProgramCommits.sizes(program, found).values.toSet, Set(CommitSize.Impossible))
    val forced = ProgramCommits.forced(program, found)
    assertEquals(forced.program, program)
    assertEquals(forced.drafts, found)
  }

  test("text added next to a method, such as an import before Python's main, is a draft of its owner and commits") {
    // The GdP workbook's first Python answer: its main starts the module code, so text typed before it lies at its start.
    val start = python("def main():\n    pass\nmain()")
    val imported = "import turtle\ndef main():\n    turtle.forward(100)\nmain()"
    val found = ProgramCommits.drafts(start, Vector(PythonMethodEditing.module -> imported))
    assertEquals(found.keySet, Set(StructurePath.moduleCode))
    assertEquals(ProgramCommits.sizes(start, found).values.toSet, Set(CommitSize.Easy))
    val forced = ProgramCommits.forced(start, found)
    assertEquals((forced.program.text, forced.drafts), (imported, Map.empty))
    val field = original.replace("  void a() {", "  int count = 0;\n\n  void a() {")
    assertEquals(drafts(program, field).keySet, Set(mainClass), "a Java field before a method is its class's")
    assertEquals(ProgramCommits.forced(program, drafts(program, field)).program.definedClasses(main), field)
    // What does not read may swallow what follows it: it stays the method's, which cannot commit.
    val unfinished = ProgramCommits.drafts(start, Vector(PythonMethodEditing.module -> "import turtle\ndef main():\n    turtle.forward(\nmain()"))
    assertEquals(ProgramCommits.sizes(start, unfinished), Map(StructurePath.moduleCode / StructureDefinition(StructureType.Function, "main") -> CommitSize.Impossible))
    assertEquals(ProgramCommits.forced(start, unfinished).drafts, unfinished)
  }

  test("automatic commits hold back drafts whose reading applies a new replacement pattern") {
    val compound = original.replace("int x = 1;", "int x = 1;\n    x += 2;")
    val found = drafts(program, compound)
    val automatic = ProgramCommits.automatic(program, found)
    assertEquals(automatic.program, program)
    assertEquals(automatic.drafts, found)
    assertEquals(automatic.rewritten.keySet, Set(method("a")))
    assert(automatic.rewritten(method("a")).nonEmpty)
    val committed = ProgramCommits.forced(program, found).program
    assertEquals(committed.definedClasses(main), compound, "a forced commit takes it")
    val again = drafts(committed, compound.replace("x += 2;", "x += 3;"))
    assertEquals(ProgramCommits.automatic(committed, again).drafts, Map.empty, "a pattern applied before is no new rewrite")
  }

  test("a draft whose reading only moves Java's main methods to global code commits automatically") {
    val start = java("class Main {\n  public static void main(String[] args) {\n    int x = 1;\n  }\n}")
    val edited = "class Main {\n  public static void main(String[] args) {\n    int x = 1;\n  }\n\n  static int count = 0;\n\n" +
      "  static void step() {\n    count = count + 1;\n  }\n}"
    def moved(program: ProgrammingStateInternalRepresentation) = ProgrammingStateConverter.read(program.raw).orThrow.appliedPatterns
      .count(_.patternId.value == "java-move-main-methods-to-global-code")
    val found = drafts(start, edited)
    assertEquals(found.keySet, Set(mainClass))
    val automatic = ProgramCommits.automatic(start, found)
    assertEquals(automatic.rewritten, Map.empty)
    assertEquals(automatic.drafts, Map.empty)
    assertEquals(automatic.program.definedClasses(main), edited)
    assertEquals(moved(automatic.program) - moved(start), 2, "reading moves the new members to global code")
    val increment = drafts(automatic.program, edited.replace("count = count + 1;", "count++;"))
    assert(ProgramCommits.automatic(automatic.program, increment).rewritten.nonEmpty, "a relevant pattern is still held back")
  }

  test("Python functions are drafts within the module code") {
    val source = "def a():\n    x = 1\n\ndef b():\n    y = 2\n\na()"
    val state = python(source)
    val edited = source.replace("x = 1", "x = 3").replace("y = 2", "y = = 2")
    val found = ProgramCommits.drafts(state, Vector(PythonMethodEditing.module -> edited))
    val function = (name: String) => StructurePath.moduleCode / StructureDefinition(StructureType.Function, name)
    assertEquals(found.keySet, Set(function("a"), function("b")))
    assertEquals(ProgramCommits.automatic(state, found).program.mainScript, source.replace("x = 1", "x = 3"))
    assertEquals(ProgramCommits.forced(state, found).program.mainScript, edited)
  }

  test("adding an attribute after the final Python method is an owner draft") {
    val key = BeEntityName.fromCodeString("Box")
    val code = "class Box:\n    @staticmethod\n    def size(n: float) -> float:\n        pass\n"
    val before = python(code)
    val after = PythonMethodEditing.insert(code, "count: int = 5", false)
    val found = ProgramCommits.drafts(before, Vector(key -> after, PythonMethodEditing.module -> ""))
    assertEquals(found.keySet, Set(ProgramCommits.ownerPath(key)))
    val committed = ProgramCommits.automatic(before, found)
    assertEquals(committed.program.definedClasses(key), after.trim)
    assert(!ProgramCommits.pending(committed.program, committed.drafts), "only the whitespace around the owner stays as written")
  }

  test("a commit keeps the rest of the program as written") {
    val written = "// Shapes\n\n\nclass Main {\n  void a() {\n    int x = 1;\n  }\n}\n\n\n\nclass Box {\n  int size;\n}"
    val state = java(written)
    val shownMain = state.owners.head._2.replace("int x = 1;", "int x = 2;")
    val committed = ProgramCommits.automatic(state, ProgramCommits.drafts(state, Vector(main -> shownMain, state.owners(1))))
    assertEquals(committed.program.text, written.replace("int x = 1;", "int x = 2;"))
    assertEquals(committed.drafts, Map.empty)
  }

  test("Python owners are committed where they are written; only new owners are joined") {
    val module = PythonMethodEditing.module
    val box = BeEntityName.fromCodeString("Box")
    val written = "import turtle\n\nSIZE = 50\n\n\nclass Box:\n    size = SIZE\n\n    def draw(self):\n        turtle.forward(self.size)\n\n\nBox().draw()"
    val state = python(written)
    assertEquals(state.owners.map(_._1), Vector(box, module))
    def commit(owners: ProgramCommits.Owners) = ProgramCommits.forced(state, ProgramCommits.drafts(state, owners)).program.text
    val method = state.owners.map((owner, text) => owner -> (if owner == box then text.replace("forward", "backward") else text))
    assertEquals(commit(method), written.replace("forward", "backward"), "a method draft")
    val constant = state.owners.map((owner, text) => owner -> (if owner == module then text.replace("SIZE = 50", "SIZE = 60") else text))
    assertEquals(commit(constant), written.replace("SIZE = 50", "SIZE = 60"), "module code before the class stays before it")
    val imported = state.owners.map((owner, text) => owner -> (if owner == module then text.replace("import turtle", "import turtle\nimport math") else text))
    assertEquals(commit(imported), written.replace("import turtle", "import turtle\nimport math"), "an import joins the imports")
    val added = state.owners.dropRight(1) :+ (BeEntityName.fromCodeString("Ball") -> "class Ball:\n    pass") :+ state.owners.last
    val joined = commit(added)
    assert(joined.startsWith("import turtle\n\nclass Box:") && joined.contains("class Ball:\n    pass"), s"an added class joins the owners, the imports first: $joined")
  }

  test("an outside change keeps the drafts of definitions it leaves alone and drops the others") {
    val edited = original.replace("int x = 1;", "int x = 3;").replace("int y = 2;", "int y = 4;")
    val found = drafts(program, edited)
    val outside = java(original.replace("int y = 2;", "int y = 5;"))
    assertEquals(ProgramCommits.rebased(program, outside, found), Map(method("a") -> "void a() {\n    int x = 3;\n  }"))
    assertEquals(ProgramCommits.rebased(program, program, found), found)
  }
}
