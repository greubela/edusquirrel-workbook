package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

/** [[DefinitionOrder]] as Python's module texts read it: definitions move above the script statements in source order,
  * unless their definition-time code needs what a script statement before them binds or could change.
  */
class DefinitionOrderSpec extends FunSuite {
  /** The first line of each top-level statement of `text`, in the definition order. */
  private def order(text: String): Vector[String] = {
    val program = ProgrammingStateInternalRepresentation.fromRaw(text, Python)
    program.parsed.definitionOrder.getOrElse(fail("no order")).all.map(span => program.text.substring(span.start, span.end).linesIterator.next())
  }

  test("definitions keep their source order, so a class follows the constant it uses") {
    assertEquals(order("DEFAULT = 5\n\nclass Box:\n    size = DEFAULT\n\nprint(Box.size)"),
      Vector("DEFAULT = 5", "class Box:", "print(Box.size)"))
    assertEquals(order("print(1)\n\nDEFAULT = 5\n\nclass Box:\n    size = DEFAULT\n\nprint(Box.size)"),
      Vector("DEFAULT = 5", "class Box:", "print(1)", "print(Box.size)"))
  }

  test("imports lead, and a value that calls something is a script statement") {
    assertEquals(order("print(1)\n\nimport fractions\n\nclass Circle:\n    unit = fractions.Fraction\n\nr = abs(-2)\n\ndef area():\n    return r"),
      Vector("import fractions", "class Circle:", "def area():", "print(1)", "r = abs(-2)"))
  }

  test("a definition that needs a name a script statement binds stays after it, and so does what needs it") {
    assertEquals(order("n = int(input())\n\nclass Grid:\n    size = n\n\nclass Cell(Grid):\n    pass\n\nclass Free:\n    pass\n\nprint(Grid.size)"),
      Vector("class Free:", "n = int(input())", "class Grid:", "class Cell(Grid):", "print(Grid.size)"))
  }

  test("decorators, default values and annotations are definition-time code; method bodies are not") {
    assertEquals(order("print(1)\n\nfrom dataclasses import dataclass\n\n@dataclass\nclass Point:\n    x: int = 0\n\n" +
      "def scale(p: Point, factor=2):\n    return p.x * factor * later\n\nlater = 3"),
      Vector("from dataclasses import dataclass", "@dataclass", "def scale(p: Point, factor=2):", "later = 3", "print(1)"))
    assertEquals(order("limit = int(input())\n\ndef clamp(x, top=limit):\n    return min(x, top)\n\nclass Box:\n    def size(self):\n        return limit"),
      Vector("class Box:", "limit = int(input())", "def clamp(x, top=limit):"))
  }

  test("after a script statement, a definition that calls a module function, rebinds a name or has unreadable decorators stays") {
    // `make` may read what the script statement bound, `x = 2` would change what it printed, `@register(...)` is not read.
    val text = "def make():\n    return n\n\ndef register(k):\n    return lambda c: c\n\nx = 1\n\nn = int(input())\n\nprint(x)\n\n" +
      "class Made:\n    value = make()\n\nx = 2\n\n@register(1)\nclass Registered:\n    pass\n\n@register\nclass Plain:\n    pass"
    assertEquals(order(text), Vector("def make():", "def register(k):", "x = 1", "n = int(input())", "print(x)", "class Made:", "x = 2",
      "@register(1)", "@register"))
  }

  test("comments move with the statement after them, or the statement on whose line they stand") {
    assertEquals(order("print(1)  # first\n\n# the box\nclass Box:\n    pass"), Vector("# the box", "print(1)  # first"))
  }

  test("a module with an unreadable line has no order") {
    assertEquals(ProgrammingStateInternalRepresentation.fromRaw("print(1)\n\nclass Box:\n    pass\n\n)(", Python).parsed.definitionOrder, None)
  }
}
