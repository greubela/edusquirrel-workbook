package it.evadid.vm.editing.commits

import it.evadid.vm.conversion.project.ModuleIdPathBased
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.diagnostics.DiagnosticPlaces.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing, PythonStructureWriter}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule
import munit.FunSuite

class ProgramCommitsSpec extends FunSuite {
  private val main = BeEntityName.fromCodeString("Main")

  private def java(source: String) = SingleModule.of(Java, source, Set.empty)

  private def python(source: String) = SingleModule.of(Python, source, Set.empty)

  private def drafts(program: SingleModule, source: String) =
    ProgramCommits.drafts(program, Vector(main -> source))

  private val mainClass = ProgramOwners.path(main)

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
    Seq(
      "an unclosed block in the last method" -> original.replace("int y = 2;", "int y = 2;\n    if (true) {"),
      "an unclosed method before a method" -> original.replace("void b()", "void c() {\n\n  void b()")
    ).foreach((clue, edited) => assertEquals(ProgramCommits.sizes(program, drafts(program, edited)), Map(method("b") -> CommitSize.Impossible), clue))
  }

  test("a class renamed or added under another class's name never commits and is marked at its header") {
    val classes = "class Box:\n    size = 1\n\nclass Crate:\n    size = 2\n\nb = Box()\n"
    val committed = python(classes)
    Seq("renamed" -> classes.replace("class Crate:", "class Box:"), "added" -> (classes + "\nclass Box:\n    size = 3\n")).foreach { (clue, typed) =>
      val found = ProgramCommits.typed(committed, typed)
      assertEquals(ProgramCommits.sizes(committed, found).values.toSet, Set(CommitSize.Impossible), clue)
      assertEquals(ProgramCommits.forced(committed, found).program, committed, clue)
      assertEquals(ProgramCommits.automatic(committed, found).program, committed, clue)
      val shown = ProgramCommits.shown(committed, found)
      val marked = UncommittedChanges.of(Python, ModuleIdPathBased("main.py"), committed.text, shown, ProgramCommits.written(committed, found, shown)).clashing
      assertEquals(marked.map(found => (found.startLine, found.subject, found.kind)),
        Vector(((if clue == "renamed" then 4 else 9), "Box", DiagnosticKind.Redeclared)), clue)
    }
    // Renamed to a free name, the class commits.
    val free = ProgramCommits.typed(committed, classes.replace("class Crate:", "class Chest:"))
    assertEquals(ProgramCommits.forced(committed, free).program.text, classes.replace("class Crate:", "class Chest:").trim)
  }

  test("an import typed before the GdP workbook's main is a draft of the module code, which commits, unfinished only when forced") {
    // The GdP workbook's first Python answer: its main starts the module code, so text typed before it lies at its start.
    val start = python("def main():\n    pass\nmain()")
    val imported = "import turtle\ndef main():\n    turtle.forward(100)\nmain()"
    val found = ProgramCommits.drafts(start, Vector(PythonMethodEditing.module -> imported))
    assertEquals(found.keySet, Set(StructurePath.moduleCode))
    assertEquals(ProgramCommits.sizes(start, found).values.toSet, Set(CommitSize.Easy))
    val forced = ProgramCommits.forced(start, found)
    assertEquals((forced.program.text, forced.drafts), (imported, Map.empty))
    // Unfinished, the module code does not read: a forced commit (Run) writes it as it is.
    val text = "import turtle\ndef main():\n    turtle.forward(\nmain()"
    val unfinished = ProgramCommits.drafts(start, Vector(PythonMethodEditing.module -> text))
    assertEquals(ProgramCommits.sizes(start, unfinished), Map(StructurePath.moduleCode -> CommitSize.Unreadable))
    val automatic = ProgramCommits.automatic(start, unfinished)
    assertEquals(automatic.program.text, "import turtle\ndef main():\n    pass\nmain()", "the import commits as the module code's outline")
    assertEquals(automatic.drafts.keySet, Set(StructurePath.moduleCode / StructureDefinition(StructureType.Function, "main")),
      "the unfinished main stays a draft")
    val written = ProgramCommits.forced(start, unfinished)
    assertEquals((written.program.text, written.drafts), (text, Map.empty))
  }

  test("automatic commits take drafts whose reading applies a replacement pattern, as typed") {
    val compound = original.replace("int x = 1;", "int x = 1;\n    x += 2;")
    val found = drafts(program, compound)
    val automatic = ProgramCommits.automatic(program, found)
    assertEquals((automatic.program.definedClasses(main), automatic.drafts, automatic.rewritten), (compound, Map.empty, Map.empty))
    val forced = ProgramCommits.forced(program, found)
    assertEquals(forced.program.definedClasses(main), compound)
    assert(forced.rewritten(method("a")).nonEmpty, "a forced commit reports the rewrite for converting the editor's state")
    val again = drafts(forced.program, compound.replace("x += 2;", "x += 3;"))
    assertEquals(ProgramCommits.forced(forced.program, again).rewritten, Map.empty, "a pattern applied before is no new rewrite")
  }

  test("a loop the shared tree has to restructure commits automatically, as the text holds it without loss") {
    val withLoop = original.replace("int x = 1;", "int x = 1;\n    for (int i = 2; i < 10; i++) {\n      return;\n    }")
    val automatic = ProgramCommits.automatic(program, drafts(program, withLoop))
    assertEquals((automatic.program.definedClasses(main), automatic.drafts, automatic.rewritten), (withLoop, Map.empty, Map.empty))
  }

  test("a draft whose reading only moves Java's main methods to global code commits automatically") {
    val start = java("class Main {\n  public static void main(String[] args) {\n    int x = 1;\n  }\n}")
    val edited = "class Main {\n  public static void main(String[] args) {\n    int x = 1;\n  }\n\n  static int count = 0;\n\n" +
      "  static void step() {\n    count = count + 1;\n  }\n}"

    def moved(program: SingleModule) = ProgrammingStateConverter.read(program.state).orThrow.appliedPatterns
      .count(_.patternId.value == "java-move-main-methods-to-global-code")

    val found = drafts(start, edited)
    assertEquals(found.keySet, Set(mainClass))
    val automatic = ProgramCommits.automatic(start, found)
    assertEquals(automatic.rewritten, Map.empty)
    assertEquals(automatic.drafts, Map.empty)
    assertEquals(automatic.program.definedClasses(main), edited)
    assertEquals(moved(automatic.program) - moved(start), 2, "reading moves the new members to global code")
    val increment = drafts(automatic.program, edited.replace("count = count + 1;", "count++;"))
    assertEquals(ProgramCommits.automatic(automatic.program, increment).drafts, Map.empty, "a relevant pattern commits as well")
  }

  /** `source` with `member` inserted right before the first `at`. */
  private def inserted(source: String, at: String, member: String) = {
    val index = source.indexOf(at)
    assert(index >= 0, s"$at in $source")
    source.substring(0, index) + member + source.substring(index)
  }

  /** Asserts that `program` showing `shown` is one draft at `path` that commits after the pause as shown. */
  private def commitsAfterPause(program: SingleModule, shown: ProgramOwners.Owners, path: StructurePath,
      clue: String): Unit = {
    val found = ProgramCommits.drafts(program, shown)
    assertEquals(found.keySet, Set(path), clue)
    assertEquals(ProgramCommits.sizes(program, found).values.toSet, Set(CommitSize.Easy), clue)
    val automatic = ProgramCommits.automatic(program, found)
    assertEquals((automatic.rewritten, automatic.drafts), (Map.empty, Map.empty), clue)
    assertEquals(automatic.program.owners, shown, clue)
  }

  /** Asserts that `owner`'s text in `program` edited to `edited` is a draft of the owner that commits after the pause. */
  private def addsToOwner(program: SingleModule, owner: BeEntityName, edited: String, clue: String): Unit =
    commitsAfterPause(program, program.owners.map((key, text) => key -> (if key == owner then edited else text)), ProgramOwners.path(owner), clue)

  test("a Java member inserted between members, also right before a method or its annotation, is an addition to its class") {
    val annotated = java("class Main {\n  int count = 0;\n\n  void a() {\n    int x = 1;\n  }\n\n  /** Doc. */\n  @Deprecated\n  void b() {\n    int y = 2;\n  }\n}")
    val field = "int z = 0;\n\n  "
    val method = "void c() {\n    int z = 3;\n  }\n\n  "
    Seq(
      "a field before a method" -> inserted(original, "void b()", field),
      "a method before a method" -> inserted(original, "void b()", method),
      "a method named like the next one's start" -> inserted(original, "void b()", "void b2() {\n  }\n\n  "),
      "a constructor before a method" -> inserted(original, "void b()", "Main() {\n    int z = 3;\n  }\n\n  "),
      "a field before the first member" -> inserted(original, "void a()", field),
      "a method before the first member" -> inserted(original, "void a()", method),
      "a method after the last member" -> inserted(original, "\n}", "\n\n  void c() {\n  }"),
      "a field and a change of the next method" -> inserted(original, "void b()", field).replace("int y = 2;", "int y = 4;")
    ).foreach((clue, edited) => addsToOwner(program, main, edited, clue))
    Seq(
      "a field before a method's annotation" -> inserted(annotated.text, "@Deprecated", field),
      "a method before a method's annotation" -> inserted(annotated.text, "@Deprecated", method),
      "a method before a method's doc comment" -> inserted(annotated.text, "/** Doc.", method),
      "a field between a field and a method" -> inserted(annotated.text, "void a()", field)
    ).foreach((clue, edited) => addsToOwner(annotated, main, edited, clue))
  }

  test("a method renamed, given other parameters or removed is a change of its class") {
    Seq(
      "renamed" -> original.replace("void b()", "void c()"),
      "given a parameter" -> original.replace("void b()", "void b(int n)"),
      "removed" -> original.replace("void b() {\n    int y = 2;\n  }", "")
    ).foreach((clue, edited) => addsToOwner(program, main, edited, clue))
  }

  test("an annotation or modifier typed at a method's start is the method's draft; its annotations stay with it") {
    val annotation = inserted(original, "void b()", "@Deprecated\n  ")
    val annotated = drafts(program, annotation)
    assertEquals(annotated, Map(method("b") -> "@Deprecated\n  void b() {\n    int y = 2;\n  }"))
    assertEquals(ProgramCommits.automatic(program, annotated).drafts, Map.empty, "unsupported annotations commit as typed")
    assertEquals(ProgramCommits.forced(program, annotated).rewritten.keySet, Set(method("b")), "annotations are not supported")
    assertEquals(ProgramCommits.forced(program, annotated).program.definedClasses(main), annotation)
    val modifier = drafts(program, inserted(original, "void b()", "static "))
    assertEquals(modifier.keySet, Set(method("b")))
    assertEquals(ProgramCommits.automatic(program, modifier).drafts, Map.empty)
    val start = java("class Main {\n  @Deprecated\n  public static void main(String[] args) {\n    int x = 1;\n  }\n}")
    val mainMethod = mainClass / StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))
    assertEquals(drafts(start, inserted(start.text, "public static", "@SuppressWarnings(\"all\")\n  ")).keySet, Set(mainMethod),
      "an annotation beside a main's annotation, before its signature, is the main's")
    addsToOwner(start, main, inserted(start.text, "@Deprecated", "static int z = 0;\n\n  "), "a field before an annotated main")
  }

  test("a Python member inserted between members, also right before a method or its decorator, is an addition to its owner") {
    val box = BeEntityName.fromCodeString("Box")
    val classText = "class Box:\n    size = 1\n\n    def a(self):\n        x = 1\n\n    def b(self):\n        y = 2\n\n" +
      "    @staticmethod\n    def c():\n        z = 3"
    Seq(
      "an attribute before a method" -> inserted(classText, "    def b", "    count = 0\n\n"),
      "a method before a method" -> inserted(classText, "    def b", "    def d(self):\n        y = 3\n\n"),
      "a constructor before the first method" -> inserted(classText, "    def a", "    def __init__(self):\n        self.size = 2\n\n"),
      "a method before a method's decorator" -> inserted(classText, "    @staticmethod", "    def d(self):\n        x = 1\n\n"),
      "a method after the last method" -> (classText + "\n\n    def d(self):\n        z = 3")
    ).foreach((clue, edited) => addsToOwner(python(classText), box, edited, clue))
    val script = "def a():\n    x = 1\n\ndef b():\n    y = 2\n\na()"
    Seq(
      "a function before a function" -> inserted(script, "def b", "def c():\n    y = 3\n\n"),
      "a function before the first function" -> inserted(script, "def a", "def c():\n    z = 3\n\n"),
      "a variable before a function" -> inserted(script, "def b", "count = 0\n\n")
    ).foreach((clue, edited) => addsToOwner(python(script), PythonMethodEditing.module, edited, clue))
  }

  test("a full source typed before a method or class is shown and committed as typed, after the pause") {
    def typedAs(program: SingleModule, text: String, path: StructurePath, clue: String): Unit = {
      val found = ProgramCommits.typed(program, text)
      assertEquals(found.keySet, Set(path), clue)
      assertEquals(ProgramCommits.showing(program, found).text, text, clue)
      val automatic = ProgramCommits.automatic(program, found)
      assertEquals((automatic.rewritten, automatic.drafts, automatic.program.text), (Map.empty, Map.empty, text), clue)
    }

    val javaProgram = java("class Main {\n  void a() {\n  }\n}")
    typedAs(javaProgram, inserted(javaProgram.text, "void a()", "int z = 0;\n\n  "), mainClass, "a field before the only method")
    typedAs(javaProgram, inserted(javaProgram.text, "class Main", "class Box {\n}\n\n"), StructurePath.program, "a class before a class")
    val source = "def f():\n    pass\n\n\nclass Box:\n    def a(self):\n        pass\n\n\nf()"
    val pythonProgram = python(source)
    val box = ProgramOwners.path(BeEntityName.fromCodeString("Box"))
    typedAs(pythonProgram, inserted(source, "    def a", "    def b(self):\n        pass\n\n"), box, "a method before the only method")
    typedAs(pythonProgram, inserted(source, "def f", "def g():\n    pass\n\n\n"), StructurePath.moduleCode, "a function before the first one")
    typedAs(pythonProgram, inserted(source, "class Box", "def g():\n    pass\n\n\n"), StructurePath.moduleCode,
      "a function before a class, with a blank line more than joins module code: its owner writes it there")
    typedAs(pythonProgram, inserted(source, "\n\n\nclass Box", "\n\ndef g():\n    pass"), StructurePath.program,
      "a function before a class, which its owner would write after the class")
    typedAs(pythonProgram, inserted(source, "\n\n\nclass Box", "\n\nx = 1") + "\nprint(x)", StructurePath.program,
      "module code changed before and after a class")
    typedAs(pythonProgram, inserted(source, "class Box", "class Ball:\n    pass\n\n\n"), StructurePath.program, "a class before a class")
  }

  test("a full source replaced by a block being typed is read like raw text: its open block with pass, nothing of the old text") {
    val old = python("import turtle\n\ndef main():\n    turtle.forward(60)\n    turtle.left(90)\n    turtle.forward(20)\nmain()")
    val typed = "import turtle\n\ndef main():\n    turtle.forward(60)\n    if 1 > 0:\n        "
    val read = "import turtle\n\ndef main():\n    turtle.forward(60)\n    if 1 > 0:\n        pass"
    val found = ProgramCommits.typed(old, typed)
    assertEquals(found, Map(StructurePath.moduleCode -> read))
    assertEquals(ProgramCommits.sizes(old, found), Map(StructurePath.moduleCode -> CommitSize.Easy))
    val automatic = ProgramCommits.automatic(old, found)
    assertEquals((automatic.program.text, automatic.drafts, automatic.rewritten), (read, Map.empty, Map.empty), "it commits after the pause")

    def code(text: String) = text.filterNot(_.isWhitespace)

    // Every prefix ending a line, before and after each line's first word: where a typed block is unfinished.
    val ends = (0 to typed.length).filter(at => at == typed.length || typed(at) == '\n' || (at > 0 && typed(at - 1) == '\n')) ++
      typed.indices.filter(at => at > 0 && typed(at) == ' ' && typed(at - 1) != ' ')
    ends.distinct.sorted.map(typed.take).foreach { prefix =>
      assertEquals(code(ProgramCommits.showing(old, ProgramCommits.typed(old, prefix)).text), code(old.withText(prefix).text),
        s"typed up to: $prefix")
    }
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
    val after = PythonStructureWriter.insert(code, "count: int = 5", false)
    val found = ProgramCommits.drafts(before, Vector(key -> after, PythonMethodEditing.module -> ""))
    assertEquals(found.keySet, Set(ProgramOwners.path(key)))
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

    def commit(owners: ProgramOwners.Owners) = ProgramCommits.forced(state, ProgramCommits.drafts(state, owners)).program.text

    val method = state.owners.map((owner, text) => owner -> (if owner == box then text.replace("forward", "backward") else text))
    assertEquals(commit(method), written.replace("forward", "backward"), "a method draft")
    val constant = state.owners.map((owner, text) => owner -> (if owner == module then text.replace("SIZE = 50", "SIZE = 60") else text))
    assertEquals(commit(constant), written.replace("SIZE = 50", "SIZE = 60"), "module code before the class stays before it")
    val imported = state.owners.map((owner, text) => owner -> (if owner == module then text.replace("import turtle", "import turtle\nimport math") else text))
    assertEquals(commit(imported), written.replace("import turtle", "import turtle\nimport math"), "an import joins the imports")
    val added = state.owners.dropRight(1) :+ (BeEntityName.fromCodeString("Ball") -> "class Ball:\n    pass") :+ state.owners.last
    val joined = commit(added)
    assert(joined.startsWith("import turtle\n\nSIZE = 50\n\nclass Box:") && joined.endsWith("class Ball:\n    pass\n\nBox().draw()"),
      s"an added class joins the owners after the class before it, the constant they use first: $joined")
  }

  test("an outside change keeps the drafts of definitions it leaves alone and drops the others") {
    val edited = original.replace("int x = 1;", "int x = 3;").replace("int y = 2;", "int y = 4;")
    val found = drafts(program, edited)
    val outside = java(original.replace("int y = 2;", "int y = 5;"))
    assertEquals(ProgramCommits.rebased(program, outside, found), Map(method("a") -> "void a() {\n    int x = 3;\n  }"))
    assertEquals(ProgramCommits.rebased(program, program, found), found)
  }
}
