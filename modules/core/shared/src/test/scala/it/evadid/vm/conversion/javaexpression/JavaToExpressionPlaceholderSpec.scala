package it.evadid.vm.conversion.javaexpression

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage

import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, ProgrammingConversionException}
import munit.FunSuite

class JavaToExpressionPlaceholderSpec extends FunSuite {
  private def program(body: String, members: String = "") =
    s"class Main {\n$members\n    public static void main(String[] args) {\n$body\n    }\n}\n"
  private def placeholders(java: String): Seq[String] =
    SourceParsing.parse(java, SourceLanguage.Java).parsed().fold(error => throw error, _.expression).expression.subtree.collect {
      case BeExpressionUnsupported(source, _, reason, _) => s"$source | $reason"
      case BeExpressionUnparsable(source, reason, _, _) => s"$source | $reason"
    }.toSeq
  private def drawn(java: String): List[Double] =
    SourceParsing.parse(java, SourceLanguage.Java).parsed().fold(error => throw error, _.expression).turtleCommandExecutionInfo.completedCommands.map(_.args.head)

  test("statements and expressions without a shared form stay visible placeholders") {
    val cases = Seq(
      program("int c = (char) 65;") -> "(char) ...",
      program("for (int i = 0; i < 3; Turtle.forward(i)) { }") -> "For-loop updates",
      program("do { Turtle.forward(1); } while (false);") -> "do-while loops",
      // A loop over the items of something that is not a list.
      program("for (double d : v) { Turtle.forward(d); }") -> "Only lists can be looped over item by item.",
      program("switch (1) { case 1: Turtle.forward(1); break; default: Turtle.forward(2); }") -> "switch statements",
      program("double x = 1;\nTurtle.forward(x > 0 ? x : -x);") -> "? ... :",
      program("Runnable r = () -> Turtle.forward(1);") -> "(...) -> ...")
    val outcomes = cases.map((source, expected) => source -> scala.util.Try(placeholders(source)).fold(error => s"rejected: ${error.getMessage}",
      found => if found.exists(_.contains(expected)) then "ok" else s"placeholders $found"))
    assertEquals(outcomes.filterNot(_._2 == "ok").toList, Nil)
    // Arrays of arrays have no shared form; their creation stays a visible placeholder.
    assert(placeholders(program("double[][] v = new double[2][2];")).exists(_.contains("new double[...]")))
    assert(placeholders(program("double[][] v = {{1}, {2}};")).exists(_.contains("{...}")))
  }

  test("class bodies with initializer blocks are placeholders and mixed static and instance entry classes are rejected") {
    assert(placeholders("class Box { { Turtle.forward(1); } double size = 1; }").exists(_.contains("instance initializers are not supported")))
    // Only a Main holding module code must be all static; read as a class (raw Java), it may mix them.
    val mixed = SourceParsing.parse(program("Turtle.forward(1);", "    double size = 1;"), SourceLanguage.Java).parsed(mainIsModule = true)
      .fold(error => throw error, _.expression).expression.subtree.collect { case part: BeExpressionUnsupported => part }.toList
    assert(SourceParsing.parse(program("Turtle.forward(1);", "    double size = 1;"), SourceLanguage.Java).parsed().isRight)
    assertEquals(mixed.map(_.originalSource), List("double size = 1;"))
    assert(mixed.head.reason.contains("Instance members beside static ones"), mixed.head.reason)
  }

  test("general for loops, compound updates and text emptiness translate to equivalent loops") {
    assertEquals(drawn(program("for (int i = 10; i > 0; i -= 4) { Turtle.forward(i); }")), List(10.0, 6.0, 2.0))
    assertEquals(drawn(program("int n = 0;\nfor (int i = 1; n < 3; i = i * 2) { Turtle.forward(i); n++; }")), List(1.0, 2.0, 4.0))
    assertEquals(drawn(program("for (int i = 0; i < 2; ) { Turtle.forward(i); i++; }")), List(0.0, 1.0))
    val emptiness = SourceParsing.parse(program("String s = \"\";\nif (s.isEmpty()) { Turtle.forward(1); }"), SourceLanguage.Java).parsed().fold(error => throw error, _.expression).toPythonCode
    assert(emptiness.contains("s == \"\""), emptiness)
  }

  test("multidimensional arrays stay unsupported, while following executable statements survive") {
    Seq("new int[2][3]", "new int[][] {{1}, {2}}").foreach { array =>
      val source = program(s"Object data = $array;\nTurtle.forward(5);")
      val parsed = SourceParsing.parse(source, SourceLanguage.Java)
      assert(parsed.syntax.toOption.get.unreadable.isEmpty, source)
      val expression = parsed.parsed().fold(error => throw error, _.expression)
      val unsupported = expression.expression.subtree.collect { case value: BeExpressionUnsupported => value }
      assert(unsupported.exists(_.originalSource.contains("new int[")), source)
      assert(!expression.expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]), source)
      assert(expression.expression.subtree.exists {
        case call: it.evadid.vm.code.usage.BeFunctionCall =>
          call.funcDef.functionTypeInfo.displayName.universalInterpretation() == "forward"
        case _ => false
      })
    }
  }
}
