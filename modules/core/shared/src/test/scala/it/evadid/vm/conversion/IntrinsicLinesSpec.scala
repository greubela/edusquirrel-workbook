package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.intrinsics.IntrinsicThemeId
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

/** Where reading binds code to shared built-ins, per line ([[ConversionAnalysis.intrinsics]]). */
class IntrinsicLinesSpec extends FunSuite {
  private def lines(text: String, language: ProgrammingLanguage, turtle: Boolean = false): Map[Int, Vector[String]] =
    ProgrammingStateConverter.conversionAnalysis(ProgrammingStateInternalRepresentation.fromRaw(text, language,
        if turtle then Set(KnownDependencies.turtle) else Set.empty), Nil)
      .intrinsics.map(line => line.location.span.startLine -> line.uses.map(_.meaning.getInLanguage(English))).toMap

  test("Java arrays mean the shared lists: creating, reading, setting and their length") {
    assertEquals(lines(
      """int p = 3;
        |boolean[] prime = new boolean[p];
        |prime[0] = true;
        |boolean first = prime[0];
        |int n = prime.length;
        |int x = 1;""".stripMargin, Java), Map(
      2 -> Vector("new list of p items"),
      3 -> Vector("list item (set)"),
      4 -> Vector("list item (get)"),
      5 -> Vector("list length")))
  }

  test("Python lists, dictionaries and sets") {
    assertEquals(lines(
      """xs = [1, 2]
        |xs.append(3)
        |d = {"a": 1}
        |v = d["a"]
        |s = {1, 2}
        |s.add(3)
        |n = len(xs)
        |""".stripMargin, Python), Map(
      1 -> Vector("new list"),
      2 -> Vector("append to list"),
      3 -> Vector("new dictionary"),
      4 -> Vector("dictionary value (get)"),
      5 -> Vector("new set"),
      6 -> Vector("add to set"),
      7 -> Vector("list length")))
  }

  test("turtle calls in Java and Python name their command; print is the system's") {
    assertEquals(lines("forward(10);\nTurtle.turnLeft(90);\nSystem.out.println(1);", Java, turtle = true),
      Map(1 -> Vector("turtle command forward"), 2 -> Vector("turtle command left"), 3 -> Vector("print")))
    assertEquals(lines("forward(10)\nturtle.penup()\nprint(1)\n", Python, turtle = true),
      Map(1 -> Vector("turtle command forward"), 2 -> Vector("turtle command pen_up"), 3 -> Vector("print")))
  }

  test("a line with several built-ins lists each once, in the page's language, with its theme") {
    val analysis = ProgrammingStateConverter.conversionAnalysis(ProgrammingStateInternalRepresentation.fromRaw(
      "xs = [1, 2]\nprint(xs[0], xs[1], len(xs))\n", Python), Nil)
    val line = analysis.intrinsics.find(_.location.span.startLine == 2).getOrElse(fail("no line 2"))
    assertEquals(line.uses.map(_.intrinsic), Vector(BeIntrinsic.Print, BeIntrinsic.ListGet, BeIntrinsic.ListLength))
    assertEquals(line.uses.map(_.theme), Vector(IntrinsicThemeId.System, IntrinsicThemeId.Lists, IntrinsicThemeId.Lists))
    assertEquals(line.uses.map(_.meaning.getInLanguage(German)), Vector("Ausgabe", "Listenelement (lesen)", "Listenlänge"))
  }

  test("built-ins inside nested statements stand on their own lines, a method's within its definition") {
    val analysis = ProgrammingStateConverter.conversionAnalysis(ProgrammingStateInternalRepresentation.fromRaw(
      """class Main {
        |  static int[] values = new int[2];
        |  static void show() {
        |    if (values[0] > 0) {
        |      System.out.println(values.length);
        |    }
        |  }
        |}""".stripMargin, Java), Nil)
    assertEquals(analysis.intrinsics.map(line => line.location.span.startLine -> line.uses.map(_.meaning.getInLanguage(English))), Vector(
      2 -> Vector("new list of 2 items"), 4 -> Vector("list item (get)"), 5 -> Vector("print", "list length")))
    assertEquals(analysis.intrinsics.find(_.location.span.startLine == 5).flatMap(_.path).map(_.label), Some("Main.show()"))
  }

  test("a parameter named like a turtle command shadows it: its call is the program's own") {
    assertEquals(lines("def apply(fd):\n    fd(2)\n\nforward(1)\n", Python, turtle = true), Map(4 -> Vector("turtle command forward")))
  }

  test("without the turtle library a turtle command's call is no built-in") {
    assertEquals(lines("forward(1)\n", Python), Map.empty[Int, Vector[String]])
  }
}
