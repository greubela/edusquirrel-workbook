package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.{BeDependency, BeIntrinsic}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.intrinsics.{IntrinsicMeanings, IntrinsicThemeId}
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite
import it.evadid.core.datastructures.language.MapTexts.getInLanguage

/** Where reading binds code to shared built-ins, per line ([[ConversionAnalysis.intrinsics]]). */
class IntrinsicLinesSpec extends FunSuite {
  private def lines(text: String, language: ProgrammingLanguage, libraries: BeDependency*): Map[Int, Vector[String]] =
    ProgrammingStateConverter.conversionAnalysis(ProgrammingStateTextBased.fromRaw(text, language, libraries.toSet), Nil)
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
    assertEquals(lines("forward(10);\nTurtle.turnLeft(90);\nSystem.out.println(1);", Java, KnownDependencies.turtle),
      Map(1 -> Vector("turtle command forward"), 2 -> Vector("turtle command left"), 3 -> Vector("print")))
    assertEquals(lines("import turtle\nfrom turtle import *\nforward(10)\nturtle.penup()\nprint(1)\n", Python, KnownDependencies.turtle),
      Map(1 -> Vector("turtle command forward"), 2 -> Vector("turtle command pen_up"), 3 -> Vector("print")))
  }

  test("every built-in has a meaning, so that analysing a program that calls it does not fail") {
    BeIntrinsic.values.foreach(IntrinsicMeanings.of)
  }

  test("robot calls name their command by its canonical name, whichever spelling the program uses") {
    assertEquals(lines("from robot import Robot\nRobot.turn_left()\nRobot.schritt()\nwhile not Robot.is_wall():\n    Robot.move()\n", Python, KnownDependencies.robot),
      Map(1 -> Vector("robot command turn_left"), 2 -> Vector("robot command move"), 3 -> Vector("robot command is_wall"),
        4 -> Vector("robot command move")))
    assertEquals(lines("from robot import Robot\nRobot.turnLeft();", Java, KnownDependencies.robot), Map(1 -> Vector("robot command turn_left")))
  }

  test("a line with several built-ins lists each once, in the page's language, with its theme") {
    val analysis = ProgrammingStateConverter.conversionAnalysis(ProgrammingStateTextBased.fromRaw(
      "xs = [1, 2]\nprint(xs[0], xs[1], len(xs))\n", Python), Nil)
    val line = analysis.intrinsics.find(_.location.span.startLine == 2).getOrElse(fail("no line 2"))
    assertEquals(line.uses.map(_.intrinsic), Vector(BeIntrinsic.Print, BeIntrinsic.ListGet, BeIntrinsic.ListLength))
    assertEquals(line.uses.map(_.theme), Vector(IntrinsicThemeId.System, IntrinsicThemeId.Lists, IntrinsicThemeId.Lists))
    assertEquals(line.uses.map(_.meaning.getInLanguage(German)), Vector("Ausgabe", "Listenelement (lesen)", "Listenlänge"))
  }

  test("built-ins inside nested statements stand on their own lines, a method's within its definition") {
    val analysis = ProgrammingStateConverter.conversionAnalysis(ProgrammingStateTextBased.fromRaw(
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
    assertEquals(lines("from turtle import *\ndef apply(fd):\n    fd(2)\n\nforward(1)\n", Python, KnownDependencies.turtle), Map(4 -> Vector("turtle command forward")))
  }

  test("without the turtle library a turtle command's call is no built-in") {
    assertEquals(lines("from turtle import *\nforward(1)\n", Python), Map.empty[Int, Vector[String]])
  }
}
