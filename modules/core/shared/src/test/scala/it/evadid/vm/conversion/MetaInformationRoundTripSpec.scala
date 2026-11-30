package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Every variable keeps its place (the program's, a local of a function or of `main`, a static member of a class), its
  * type and the program's start on every route between Java, Python and Snap, for module code and for a Java class
  * `Main`: the meta information of each state carries what its language cannot show.
  */
class MetaInformationRoundTripSpec extends FunSuite {
  private val languages = Seq(Java, Python, SnapLanguage)
  private val routes: Seq[Seq[ProgrammingLanguage]] =
    languages.map(Seq(_)) ++ (for first <- languages; second <- languages yield Seq(first, second)) ++
      Seq(Seq(SnapLanguage, Python, Java), Seq(Python, SnapLanguage, Java), Seq(Java, SnapLanguage, Python), Seq(SnapLanguage, Java, SnapLanguage))

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = state.toBeExpression.convertToLanguage(language)
    result.finalState.getOrElse(fail(s"no $language state: ${result.conversionInfo}\n$state"))
  }
  private def program(state: ProgrammingState) = state.toBeExpression.expression.asInstanceOf[BeStartProgram]
  private def drawing(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args)

  /** Each variable with its place and type; parameters are their function's signature, not places. */
  private def places(state: ProgrammingState): Set[(String, String, String)] = {
    val start = program(state)
    def name(entity: it.evadid.vm.naming.BeEntityName) = entity.universalInterpretation()
    def locals(owner: String, function: BeDefineFunction) = SnapMetaHeader.variableTypes(function.body.body)
      .filterNot((variable, _) => function.inputs.exists(input => name(input.name) == variable))
      .map((variable, dataType) => (variable, s"local of $owner${name(function.functionTypeInfo.displayName)}", dataType.toString))
    val body = start.startSequence.toSeq.flatMap(_.body)
    (SnapMetaHeader.programVariables(start).map((variable, dataType) => (variable, "program", dataType.toString)) ++
      body.collect { case function: BeDefineFunction => locals("", function) }.flatten ++
      body.collect { case owner: BeDefineClass =>
        owner.staticAttributes.map(attribute => (name(attribute.name), s"static of ${name(owner.name)}", attribute.variableType.toString)) ++
          owner.methods.flatMap(locals(s"${name(owner.name)}.", _))
      }.flatten).toSet
  }
  /** How the program starts: its entry function, or a class's static `main`. */
  private def start(state: ProgrammingState): String =
    EntryFunction.entryClass(program(state)).map(owner => s"${owner.name.universalInterpretation()}.main()")
      .orElse(EntryFunction.of(program(state)).map(_ => "main()")).getOrElse("startup")

  private def assertKept(source: ProgrammingState, expectedStart: String)(using munit.Location): Unit = {
    val (expectedPlaces, expectedDrawing) = (places(source), drawing(source))
    assertEquals(start(source), expectedStart)
    val problems = routes.flatMap { route =>
      val clue = route.mkString(" -> ")
      scala.util.Try(route.foldLeft(source)(converted)).fold(error => Seq(s"$clue: ${error.getMessage}"), result =>
        Option.when(places(result) != expectedPlaces)(s"$clue: places ${places(result).diff(expectedPlaces)} instead of ${expectedPlaces.diff(places(result))}").toSeq ++
          Option.when(start(result) != expectedStart)(s"$clue: starts with ${start(result)}").toSeq ++
          Option.when(drawing(result) != expectedDrawing)(s"$clue: draws ${drawing(result)}").toSeq)
    }
    assertEquals(problems, Nil)
  }

  private val python = ProgrammingState.fromRaw(
    """from turtle import *
      |
      |count: int = 3
      |ratio: float = 1.5
      |
      |def step(times: int) -> float:
      |    k: int = times * count
      |    scaled: float = k * ratio
      |    return scaled
      |
      |def main():
      |    y: int = count + 1
      |    size: float = step(y)
      |    forward(size)
      |
      |main()
      |""".stripMargin, Python)

  private val javaClass = ProgrammingState.fromRaw(
    """class Main {
      |    static int count = 3;
      |    static double ratio = 1.5;
      |
      |    static double step(int times) {
      |        int k = times * count;
      |        double scaled = k * ratio;
      |        return scaled;
      |    }
      |
      |    public static void main(String[] args) {
      |        int y = count + 1;
      |        double size = step(y);
      |        Turtle.forward(size);
      |    }
      |}""".stripMargin, Java)

  test("Python module code: program variables, locals of a function and of main, and the entry function") {
    assertEquals(places(python).map((variable, place, _) => variable -> place), Set("count" -> "program", "ratio" -> "program",
      "k" -> "local of step", "scaled" -> "local of step", "y" -> "local of main", "size" -> "local of main"))
    assertKept(python, "main()")
  }

  test("Java module code (a converted Main) keeps the same places and entry function") {
    val module = converted(python, Java).asInstanceOf[ProgrammingStateJavaStructured]
    assert(module.metaInformation.mainIsModule)
    assertEquals(places(module), places(python))
    assertKept(module, "main()")
  }

  test("raw Java's class Main: static members, locals of its methods, started by Main.main()") {
    assertEquals(places(javaClass).map((variable, place, _) => variable -> place), Set("count" -> "static of main",
      "ratio" -> "static of main", "k" -> "local of main.step", "scaled" -> "local of main.step", "y" -> "local of main.main",
      "size" -> "local of main.main"))
    assertKept(javaClass, "main.main()")
  }

  test("Snap states made from each keep their places through the other languages") {
    for source <- Seq(python, javaClass) do assertKept(converted(source, SnapLanguage), start(source))
  }
}
