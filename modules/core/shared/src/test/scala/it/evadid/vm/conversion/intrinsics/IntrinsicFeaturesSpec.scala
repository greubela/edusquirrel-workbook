package it.evadid.vm.conversion.intrinsics

import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.vm.conversion.ProgrammingStateConverter

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSourcePlaceholder}
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite
import it.evadid.vm.execution.ExecutionOutcome

class IntrinsicFeaturesSpec extends FunSuite {
  private def check(source: String, expected: String, snap: Boolean = true): Unit = {
    val original = ProgramFixtures.python(source).toBeExpression
    val languages = if snap then Seq(Java, Python, SnapLanguage) else Seq(Java, Python)
    (original +: languages.map { language =>
      val converted = ProgrammingStateConverter.convertToLanguage(original, language)
      assert(!converted.losesFunctionality, s"$language: ${converted.messages}")
      converted.toOption.getOrElse(fail(s"No $language state")).toBeExpression
    }).foreach { state =>
      assert(!state.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), state.toString)
      val execution = state.startupRun
      assert(execution.completed, execution.status.toString)
      assertEquals(execution.stdout, expected)
    }
  }

  test("text length, positions, case and trimming survive the language routes") {
    check("t = '  Ab c  '\nprint(len(t.strip()))\nprint(t[2].lower())\nprint(t.upper())\n", "4\na\n  AB C  \n")
  }
  test("text containment and literal splitting preserve empty and trailing pieces") {
    check("t = 'a..b.'\nif '.' in t:\n    print(len(t.split('.')))\nif '' in t:\n    print('empty')\n", "4\nempty\n")
  }
  test("character codes survive the language routes, and Python's isalpha those but Snap, which has no letter class") {
    check("print(chr(ord('a') + 1))\nprint(ord('Ä'))\n", "b\n196\n")
    val letters = "def shift(c, n):\n    if c.isalpha():\n        return chr(ord(c.upper()) + n)\n    return c\n" +
      "print(shift('h', 3) + shift('!', 3))\nif 'äb'.isalpha():\n    print('letters')\nif not ''.isalpha() and not 'a1'.isalpha():\n    print('none')\n"
    check(letters, "K!\nletters\nnone\n", snap = false)
    val snap = ProgrammingStateConverter.convertToLanguage(ProgramFixtures.python(letters).toBeExpression, SnapLanguage)
    assert(snap.losesFunctionality, snap.toString)
  }
  test("list searching and editing use zero-based positions") {
    check("from workbook_helper import index_of\nitems = [2, 4, 6]\nitems.insert(1, 3)\nitems.pop(2)\nprint(index_of(items, 6))\nprint(index_of(items, 9))\nprint(items[1])\n", "2\n-1\n3\n")
  }
  test("pi and rounding halves up are the same in all three languages") {
    check("import math\nprint(math.floor(-2.5 + 0.5))\nif math.pi > 3:\n    print('pi')\n", "-2\npi\n")
  }
  test("None is a missing value, distinct from zero and empty text") {
    check("value = None\nif value is None:\n    print('missing')\nif 0 is not None:\n    print('zero')\nif '' != None:\n    print('text')\n", "missing\nzero\ntext\n", snap = false)
  }
  test("a part of a list (slice) is a new list in every language") {
    check("items = [2, 4, 6, 8]\nmiddle = items[1:3]\nprint(len(middle))\nprint(middle[0])\nrest = items[2:]\nprint(rest[1])\n" +
      "print(len(items[:1]))\nlast = items[-2:]\nprint(last[0])\nmiddle.append(9)\nprint(len(items))\n", "2\n4\n8\n1\n6\n4\n")
  }
  test("a part of a text (slice) is the same in every language, and its text is computed once") {
    check("t = 'ISBN 978'\nprint(t[0:4])\nprint(t[5:])\nprint(t[:2] + t[-2:])\nprint(t[3:3] + '.')\n",
      "ISBN\n978\nIS78\n.\n")
    check("t = ' isbn 978 '\nprint(t.upper()[1:])\nprint(t.strip()[5:])\nprint(t[1:][4:])\nprint(chr(65)[0:])\n", "ISBN 978 \n978\n 978 \nA\n")
    val called = "def word():\n    print('asked')\n    return 'squirrel'\n\nprint(word()[2:])\n"
    check(called, "asked\nuirrel\n", snap = false)
    // Snap's block would call the function again for the end.
    val snap = ProgrammingStateConverter.convertToLanguage(ProgramFixtures.python(called).toBeExpression, SnapLanguage)
    assert(snap.toString.contains("SnapTextPart"), snap.toString)
  }
  test("one cell of a list of lists is set in every language") {
    check("grid = [[1, 2], [3, 4]]\nrow = 1\ngrid[row][0] = 7\ngrid[0][row] += 5\nprint(grid[1][0])\nprint(grid[0][1])\nprint(grid[1][1])\n", "7\n7\n4\n")
  }
  test("a table's rows are changed on their own, unlike one row repeated") {
    check("grid = [[0] * 3 for _ in range(2)]\ngrid[0][1] = 5\nprint(grid[0][1])\nprint(grid[1][1])\nprint(len(grid[1]))\n", "5\n0\n3\n")
    check("def size():\n    print('asked')\n    return 2\n\nword = 'ab'\ngrid = [[word[1]] * 3 for _ in range(size())]\nprint(len(grid))\nprint(grid[1][2])\n", "asked\n2\nb\n")
    val sameRow = "grid = [[0] * 3] * 2\ngrid[0][1] = 5\nprint(grid[1][1])\n"
    check(sameRow, "5\n", snap = false)
    val snap = ProgrammingStateConverter.convertToLanguage(ProgramFixtures.python(sameRow).toBeExpression, SnapLanguage)
    assert(snap.toString.contains("SnapRepeatedList"), snap.toString)
    val reshape = """<project><blocks/><scripts><script><block s="receiveGo"/><block s="doSetVar"><l>xs</l><block s="reportReshape">""" +
      """<block s="reportNewList"><list><l>1</l><l>2</l></list></block><list><l>4</l></list></block></block></script></scripts></project>"""
    val reasons = ProgrammingState.fromRaw(reshape, SnapLanguage).toBeExpression.expression.subtree.collect { case part: BeExpressionUnsupported => part.reason }
    assertEquals(reasons.toSeq, Seq(UnsupportedReason.SnapRepeatedList))
  }
  test("removing a list item returns it as well as changing the list") {
    check("items = [2, 4, 6]\nprint(items.pop(1))\nprint(len(items))\nprint(items[1])\n", "4\n2\n6\n")
  }
  test("Python removes the first equal item and the last item in every language and keeps its spelling") {
    val source = "items = [2, 4, 6, 4]\nitems.remove(4)\nprint(items[1])\nitems.pop()\nprint(len(items))\nprint(items[1])\n"
    check(source, "6\n2\n6\n")
    val python = ProgrammingStateConverter.convertToLanguage(ProgramFixtures.python(source).toBeExpression, Python)
    val written = python.toOption.collect { case text: ProgrammingStateTextBased => text.moduleTexts.mkString }.getOrElse(fail(python.toString))
    assert(written.contains("items.remove(4)") && written.contains("items.pop()") && !written.contains("index_of"), written)
  }
  test("a function named like a built-in of another class is the program's own, and a variable beside a function of its name in Java") {
    def main(body: String) = ProgramFixtures.java("class Main {\n  static int max(int a, int b) { return 0; }\n  static int size() { return 7; }\n" +
      s"  public static void main(String[] args) {\n    $body\n  }\n}")
    assertEquals(main("int size = size(); System.out.println(size);").toBeExpression.startupRun.stdout, "7\n")
    for language <- Seq(Java, Python) do
      assertEquals(ProgrammingStateConverter.convertToLanguage(main("System.out.println(max(1, 2) + Math.max(3, 4));"), language).orThrow
        .toBeExpression.startupRun.stdout, "4\n", language)
  }
  test("literal separators also work when Snap has a splitting mode of that name") {
    check("print(len('a,wordb,word'.split(',word')))\nprint(len('csvcsv'.split('csv')))\nif 'word' in 'a word b':\n    print('found')\n", "3\n3\nfound\n")
  }

  test("numeric text and math results can drive the turtle through every route") {
    val source = ProgramFixtures.python("from turtle import *\nimport math\nforward(len('  Ab c  '.strip()))\nforward(math.pi)\nforward(math.floor(-2.5 + 0.5))\n").toBeExpression
    for language <- Seq(Python, Java, SnapLanguage) do {
      val state = ProgrammingStateConverter.convertToLanguage(source, language).toOption.getOrElse(fail(s"No $language state"))
      assertEquals(drawing(state).flatMap(_.args), List(4.0, math.Pi, -2.0))
    }
  }
  test("splitting observes the interpreter's item limit") {
    val program = ProgramFixtures.java(
      """class Main { public static void main(String[] args) {
        |  java.util.List<Integer> items = Collections.nCopies(1000000, 0);
        |  java.util.List<String> parts = WorkbookHelper.split("a,b,c", ",");
        |} }""".stripMargin).toBeExpression
    val result = program.startupRun
    assertEquals(result.status, ExecutionOutcome.LimitExceeded)
  }

}
