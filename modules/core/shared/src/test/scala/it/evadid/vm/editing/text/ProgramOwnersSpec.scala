package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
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
      val program = ProgrammingStateInternalRepresentation.fromRaw(text, Java)
      val written = ProgramOwners.written(program.parsed, text, program.owners)
      assertEquals(written.text, text)
      assertPlaced(written, program.owners)
      val edited = program.owners.map((owner, source) => owner -> source.replace("int x;", "int x;\n  int y;"))
      val after = ProgramOwners.written(program.parsed, text, edited)
      assertEquals(after.text, text.replace("int x;", "int x;\n  int y;"))
      assertPlaced(after, edited)
      assertEquals(after.offsetIn(name("B"), after.text.indexOf("int y")), Some(edited.last._2.indexOf("int y")))
      assertEquals(after.offsetIn(name("B"), after.text.indexOf("class A")), None, "another owner's text")
    }
  }

  test("Python's module code is placed piece by piece, also when added owners join the text with its imports first") {
    val text = "import turtle\n\nclass Box:\n    size = 1\n\nb = Box()\n"
    val program = ProgrammingStateInternalRepresentation.fromRaw(text, Python)
    assertEquals(program.mainScript, "import turtle\n\nb = Box()")
    val written = ProgramOwners.written(program.parsed, text, program.owners)
    assertPlaced(written, program.owners)
    assertEquals(written.at(PythonMethodEditing.module, program.mainScript.indexOf("b = ")), Some(text.indexOf("b = ")))
    val added = program.owners.init :+ (name("Ball") -> "class Ball:\n    pass") :+ program.owners.last
    val joined = ProgramOwners.written(program.parsed, text, added)
    assert(joined.text.startsWith("import turtle\n\nclass Box:"), joined.text)
    assertPlaced(joined, added)
    assertEquals(joined.offsetIn(PythonMethodEditing.module, joined.text.indexOf("b = ")), Some(program.mainScript.indexOf("b = ")))
  }

  test("a change at the blank line joining two pieces of Python's module code goes to the piece it reads back from") {
    val text = "def f():\n    pass\n\n\nclass Box:\n    size = 1\n\n\nf()"
    val program = ProgrammingStateInternalRepresentation.fromRaw(text, Python)
    val edited = program.owners.map((owner, source) => owner -> source.replace("pass\n\nf()", "pass\n\n\ndef g():\n    pass\n\nf()"))
    val written = ProgramOwners.written(program.parsed, text, edited)
    assertEquals(written.text, text.replace("pass\n\n\nclass", "pass\n\n\ndef g():\n    pass\n\n\nclass"))
    assertEquals(ProgrammingStateInternalRepresentation.fromRaw(written.text, Python).owners, edited, "it reads back as written")
    assertPlaced(written, edited)
  }
}
