package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased
import munit.FunSuite

/** Where the owners of a written program text lie in it ([[ProgramOwners.Written]]). */
class ProgramOwnersSpec extends FunSuite {
  private def name(text: String) = BeEntityName.fromCodeString(text)

  /** Each owner's trimmed text is its pieces, joined by a blank line, and each piece is written where it says. */
  private def assertPlaced(written: ProgramOwners.Written, owners: ProgramOwners.Owners): Unit = owners.foreach { (owner, source) =>
    val pieces = written.pieces.find(_._1 == owner).fold(Vector.empty)(_._2)
    assertEquals(pieces.map(piece => source.substring(piece.from, piece.from + piece.length)).mkString("\n\n"), source.trim, owner.toString)
    pieces.foreach(piece => assertEquals(written.text.substring(piece.at, piece.at + piece.length), source.substring(piece.from, piece.from + piece.length)))
  }

  test("owners separated by no or several blank lines are found where they are written, before and after an edit") {
    Seq("class A {\n}\nclass B {\n  int x;\n}", "class A {\n}\n\n\n\nclass B {\n  int x;\n}").foreach { text =>
      val program = ProgrammingStateTextBased.readModule(text, Java)
      val written = ProgramOwners.written(program.parsed, text, program.owners, program.holdsModuleCode)
      assertEquals(written.text, text)
      assertPlaced(written, program.owners)
      val edited = program.owners.map((owner, source) => owner -> source.replace("int x;", "int x;\n  int y;"))
      val after = ProgramOwners.written(program.parsed, text, edited, program.holdsModuleCode)
      assertEquals(after.text, text.replace("int x;", "int x;\n  int y;"))
      assertPlaced(after, edited)
      assertEquals(after.offsetIn(name("B"), after.text.indexOf("int y")), Some(edited.last._2.indexOf("int y")))
      assertEquals(after.offsetIn(name("B"), after.text.indexOf("class A")), None, "another owner's text")
    }
  }

  test("Python's module code is placed piece by piece, also when added owners join the text with its imports first") {
    val text = "import turtle\n\nclass Box:\n    size = 1\n\nb = Box()\n"
    val program = ProgrammingStateTextBased.readModule(text, Python)
    assertEquals(program.mainScript, "import turtle\n\nb = Box()")
    val written = ProgramOwners.written(program.parsed, text, program.owners, program.holdsModuleCode)
    assertPlaced(written, program.owners)
    assertEquals(written.at(PythonMethodEditing.module, program.mainScript.indexOf("b = ")), Some(text.indexOf("b = ")))
    val added = program.owners.init :+ (name("Ball") -> "class Ball:\n    pass") :+ program.owners.last
    val joined = ProgramOwners.written(program.parsed, text, added, program.holdsModuleCode)
    assert(joined.text.startsWith("import turtle\n\nclass Box:"), joined.text)
    assertPlaced(joined, added)
    assertEquals(joined.offsetIn(PythonMethodEditing.module, joined.text.indexOf("b = ")), Some(program.mainScript.indexOf("b = ")))
  }

  /** Where each of `lines` starts in `text`, which must be in increasing order. */
  private def assertInOrder(text: String, lines: String*): Unit =
    assertEquals(lines.map(text.indexOf).toVector, lines.map(text.indexOf).sorted.toVector.filter(_ >= 0), text)

  test("adding or removing a Python class keeps the module code it needs before it") {
    val text = "DEFAULT = 5\n\nclass Box:\n    size = DEFAULT\n\nprint(Box.size)"
    val program = ProgrammingStateTextBased.readModule(text, Python)
    val added = program.owners.init :+ (name("Ball") -> "class Ball:\n    size = DEFAULT + 1") :+ program.owners.last
    val joined = ProgramOwners.written(program.parsed, text, added, program.holdsModuleCode)
    assertInOrder(joined.text, "DEFAULT = 5", "class Box:", "class Ball:", "print(Box.size)")
    assertPlaced(joined, added)
    val removed = ProgramOwners.written(program.parsed, text, program.owners.tail, program.holdsModuleCode)
    assertEquals(removed.text, "DEFAULT = 5\n\nprint(Box.size)")
    // Without classes, a new one joins the definitions before the first script statement.
    val plain = ProgrammingStateTextBased.readModule("LIMIT = 3\n\ndef main():\n    print(Box.size)\n\nmain()", Python)
    val first = ProgramOwners.written(plain.parsed, plain.text, (name("Box") -> "class Box:\n    size = LIMIT") +: plain.owners, plain.holdsModuleCode)
    assertEquals(first.text, "LIMIT = 3\n\ndef main():\n    print(Box.size)\n\nclass Box:\n    size = LIMIT\n\nmain()")
    assertPlaced(first, (name("Box") -> "class Box:\n    size = LIMIT") +: plain.owners)
  }

  test("a change of Python's module code across a class joins the classes before its first script statement") {
    val text = "DEFAULT = 5\n\nclass Box:\n    size = DEFAULT\n\nprint(Box.size)"
    val program = ProgrammingStateTextBased.readModule(text, Python)
    val edited = program.owners.init :+ (PythonMethodEditing.module -> "DEFAULT = 6\n\nprint(Box.size + 1)")
    val written = ProgramOwners.written(program.parsed, text, edited, program.holdsModuleCode)
    assertEquals(written.text, "DEFAULT = 6\n\nclass Box:\n    size = DEFAULT\n\nprint(Box.size + 1)")
    assertPlaced(written, edited)
  }

  test("an opened Python program whose module code sits on both sides of a class is put in definition order once") {
    def ordered(text: String) = ProgrammingStateTextBased.readModule(text, Python).inDefinitionOrder.map(_.text)

    assertEquals(ordered("print(1)\n\nclass Box:\n    pass\n\nprint(Box())"), Some("class Box:\n    pass\n\nprint(1)\n\nprint(Box())"))
    assertEquals(ordered("n = int(input())\n\nclass Grid:\n    size = n\n\nprint(Grid.size)"), None, "the class needs the script's name")
    assertEquals(ordered("import math\n\nclass Box:\n    pass\n\ndef main():\n    print(Box())\n\nmain()"), None, "already in order")
    assertEquals(ordered("print(1)\n\nLIMIT = 2"), None, "no class")
  }

  test("a change at the blank line joining two pieces of Python's module code goes to the piece it reads back from") {
    val text = "def f():\n    pass\n\n\nclass Box:\n    size = 1\n\n\nf()"
    val program = ProgrammingStateTextBased.readModule(text, Python)
    val edited = program.owners.map((owner, source) => owner -> source.replace("pass\n\nf()", "pass\n\n\ndef g():\n    pass\n\nf()"))
    val written = ProgramOwners.written(program.parsed, text, edited, program.holdsModuleCode)
    assertEquals(written.text, text.replace("pass\n\n\nclass", "pass\n\n\ndef g():\n    pass\n\n\nclass"))
    assertEquals(ProgrammingStateTextBased.readModule(written.text, Python).owners, edited, "it reads back as written")
    assertPlaced(written, edited)
  }
}
