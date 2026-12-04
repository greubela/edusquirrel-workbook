package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

import java.util.regex.Pattern

/** Variables of every supported Java type keep their place (the program's variable or a local of `main`), their type and
  * a sensible initialization order on every route through Snap and Python; a declaration and its initialization may
  * come back split. Python's declarations written apart from their initialization keep their type hint.
  */
class VariablePlacementRoundTripSpec extends FunSuite {
  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = ProgrammingStateConverter.convertToLanguage(state.toBeExpression, language)
    assert(!result.losesFunctionality, s"$language lost functionality: ${result.messages}")
    result.toOption.getOrElse(fail(s"no $language state: ${result.messages}"))
  }
  private def route(state: ProgrammingState, languages: Seq[ProgrammingLanguage]) = languages.foldLeft(state)(converted)
  private def commands(state: ProgrammingState) =
    state.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(command => command.getClass.getSimpleName -> command.args)

  /** A variable's name with its Java and Python types. */
  private final case class Variable(name: String, java: String, python: String)
  private val globals = Seq(Variable("title", "String", "str"), Variable("names", "List<String>", "list[str]"),
    Variable("sizes", "List<Integer>", "list[int]"), Variable("count", "int", "int"), Variable("active", "boolean", "bool"),
    Variable("ratio", "double", "float"), Variable("total", "int", "int"))
  private val locals = Seq(Variable("label", "String", "str"), Variable("words", "List<String>", "list[str]"),
    Variable("numbers", "List<Integer>", "list[int]"), Variable("x", "int", "int"), Variable("y", "int", "int"),
    Variable("on", "boolean", "bool"), Variable("d", "double", "float"))
  /** Each variable is initialized after those its value reads. */
  private val dependencies = Seq("title" -> "names", "count" -> "total", "sizes" -> "total", "title" -> "label",
    "label" -> "words", "count" -> "numbers", "total" -> "numbers", "x" -> "y", "y" -> "d", "ratio" -> "d", "x" -> "on")

  private val javaText =
    """import java.util.ArrayList;
      |import java.util.List;
      |
      |class Main {
      |    static String title = "Turtle";
      |    static List<String> names = new ArrayList<>(List.of("a", title));
      |    static List<Integer> sizes = new ArrayList<>(List.of(1, 2));
      |    static int count = 3;
      |    static boolean active = true;
      |    static double ratio = 1.5;
      |    static int total = count + sizes.size();
      |
      |    public static void main(String[] args) {
      |        String label = title + "!";
      |        List<String> words = new ArrayList<>(List.of(label, "c"));
      |        List<Integer> numbers = new ArrayList<>(List.of(count, total));
      |        int x = 3;
      |        int y = x + 2;
      |        boolean on = active && x < y;
      |        double d = y * ratio;
      |        Turtle.forward(d + numbers.size() + words.size() + names.size());
      |    }
      |}
      |""".stripMargin
  /** The program with Main as module code (`mainIsModule`), as converted Python module code is: its static fields
    * are the program's variables.
    */
  private val java = {
    val raw = ProgrammingStateInternalRepresentation.fromRaw(javaText, Java, KnownDependencies.libraries)
    raw
  }

  private def lines(text: String) = text.linesIterator.toVector
  /** Whether `line` assigns `name`, as a declaration with a value (`int x = …`, `x: int = …`) or an assignment. */
  private def initializes(line: String, name: String): Boolean =
    s"""(^|[^\\w.])${Pattern.quote(name)}(: [\\w\\[\\]]+)? = """.r.findFirstIn(line).nonEmpty
  private def initialized(text: String, name: String): Int = lines(text).indexWhere(initializes(_, name))

  private def assertPlaced(text: String, language: ProgrammingLanguage, clue: String): Unit = {
    def declared(variable: Variable, global: Boolean) = language match {
      case Java =>
        val pattern = s"""^\\s*${if global then "static " else ""}${Pattern.quote(variable.java)} ${variable.name}( = |;)""".r
        lines(text).exists(line => pattern.findFirstIn(line).nonEmpty && (global || !line.contains("static ")))
      case _ =>
        val pattern = s"""^${if global then "" else "    "}${variable.name}: ${Pattern.quote(variable.python)}( = .*)?$$""".r
        lines(text).exists(line => pattern.findFirstIn(line).nonEmpty)
    }
    globals.foreach(variable => assert(declared(variable, global = true), s"$clue: ${variable.name} is the program's ${variable.java}\n$text"))
    locals.foreach(variable => assert(declared(variable, global = false), s"$clue: ${variable.name} is a local ${variable.java} of main\n$text"))
    // None of them is reassigned, so each is initialized exactly once: Snap's saved values add no second assignment.
    (globals ++ locals).foreach { variable =>
      val count = lines(text).count(initializes(_, variable.name))
      assertEquals(count, 1, s"$clue: ${variable.name} is initialized once\n$text")
    }
    dependencies.foreach { (first, second) =>
      val (before, after) = (initialized(text, first), initialized(text, second))
      assert(before >= 0 && after >= 0 && before < after, s"$clue: $first is initialized before $second\n$text")
    }
  }

  test("variables of every Java type keep their place, type and initialization order through Snap and Python") {
    val expected = commands(java)
    val routes = Seq(Seq(Java), Seq(Python), Seq(SnapLanguage, Java), Seq(Python, Java), Seq(SnapLanguage, Python),
      Seq(SnapLanguage, SnapLanguage, Java), Seq(Python, SnapLanguage, Java))
    routes.foreach { languages =>
      val result = route(java, languages)
      val text = result match {
        case state: ProgrammingStateInternalRepresentation => state.toString
        case state => state.toPythonState.toString
      }
      assertPlaced(text, languages.last, s"via ${languages.mkString(" -> ")}")
      assertEquals(commands(result), expected, s"via ${languages.mkString(" -> ")}")
    }
  }

  test("char and byte variables are unsupported, as Python has neither type") {
    for declaration <- Seq("static char letter = 'x';", "static byte small = 2;") do {
      val program = ProgrammingState.fromRaw(s"class Main {\n    $declaration\n    public static void main(String[] args) {\n        Turtle.forward(1);\n    }\n}\n", Java, KnownDependencies.libraries)
      val result = ProgrammingStateConverter.convertToLanguage(program.toBeExpression, Python)
      assert(result.losesFunctionality && result.messages.exists(_.text.contains("is not supported")), s"$declaration: ${result.messages}")
    }
    for declaration <- Seq("char letter = 'x';", "byte small = 2;", "List<Character> letters = new ArrayList<>();") do {
      val program = ProgrammingState.fromRaw(s"class Main {\n    public static void main(String[] args) {\n        $declaration\n    }\n}\n", Java, KnownDependencies.libraries)
      val result = ProgrammingStateConverter.convertToLanguage(program.toBeExpression, SnapLanguage)
      assert(result.losesFunctionality && result.messages.exists(_.text.contains("is not supported")), s"$declaration: ${result.messages}")
    }
  }

  test("Python declarations apart from their initialization keep their type hint through Snap and Java") {
    val python = ProgrammingState.fromRaw(
      """from turtle import *
        |
        |x: int
        |x = 3
        |
        |def main():
        |    y: float
        |    y = x * 2.5
        |    forward(y)
        |
        |main()
        |""".stripMargin, Python, KnownDependencies.libraries)
    for languages <- Seq(Seq(Python), Seq(SnapLanguage, Python), Seq(Java, Python), Seq(SnapLanguage, Java, Python), Seq(Java, SnapLanguage, Python)) do {
      val text = route(python, languages).toPythonState.toString
      val clue = s"via ${languages.mkString(" -> ")}\n$text"
      // The declaration stays, with its type, also when a route joins it with the initialization.
      assert(lines(text).exists(line => line == "x: int" || line.startsWith("x: int = ")), s"x stays the program's int: $clue")
      assert(lines(text).exists(line => line == "    y: float" || line.startsWith("    y: float = ")), s"y stays main's float: $clue")
      assert(initialized(text, "x") < initialized(text, "y"), s"x is initialized before y: $clue")
      assertEquals(commands(route(python, languages)), commands(python), clue)
    }
  }

  test("read as raw Java, Main's static fields are the program's variables and main's locals its locals") {
    val raw = ProgrammingState.fromRaw(javaText, Java, KnownDependencies.libraries)
    val expected = commands(raw)
    assertEquals(expected, commands(java))
    for languages <- Seq(Seq(Java), Seq(Python), Seq(SnapLanguage, Java), Seq(Python, Java), Seq(SnapLanguage, Python), Seq(Python, SnapLanguage, Java)) do {
      val result = route(raw, languages)
      val clue = s"via ${languages.mkString(" -> ")}"
      assertEquals(commands(result), expected, clue)
      result match {
        case state: ProgrammingStateInternalRepresentation if state.associatedLanguage == Java =>
          globals.foreach(variable => assert(lines(state.toString).exists(_.trim.startsWith(s"static ${variable.java} ${variable.name}")), s"$clue\n$state"))
          locals.foreach(variable => assert(lines(state.toString).exists(_.startsWith(s"        ${variable.java} ${variable.name}")), s"$clue\n$state"))
        case state =>
          val text = state.toPythonState.toString
          globals.foreach(variable => assert(lines(text).exists(_.startsWith(s"${variable.name}: ${variable.python}")), s"$clue\n$text"))
          locals.foreach(variable => assert(lines(text).exists(_.startsWith(s"    ${variable.name}: ${variable.python}")), s"$clue\n$text"))
      }
    }
  }
}
