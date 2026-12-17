package it.evadid.workbook.review

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.test.CPythonRuntime
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

/** The review's own checks run on a real CPython against one program in Java, Python and Snap, and against variants
  * that break what each check asks for.
  */
class ReviewChecksSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  override def munitIgnore: Boolean = !CPythonRuntime.available

  private val python = Seq(CPythonRuntime.client)

  private val solved =
    """class Drawing {
      |    static void springe(double weite) {
      |        Turtle.penUp();
      |        Turtle.forward(weite);
      |        Turtle.penDown();
      |    }
      |    static void stufen(int n) {
      |        if (n == 0) { return; }
      |        Turtle.forward(10);
      |        Turtle.turnLeft(90);
      |        Turtle.forward(10);
      |        Turtle.turnRight(90);
      |        stufen(n - 1);
      |    }
      |    public static void main(String[] args) {
      |        stufen(3);
      |        springe(50);
      |        stufen(2);
      |    }
      |}""".stripMargin

  private def java(source: String) = ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)

  private val checks = Seq(
    ReviewChecks.drawsNothing("jump", "springe", Seq(50)),
    ReviewChecks.drawsRecursively("steps", "stufen", 3,
      List.fill(3)(List(TurtleCommand.Forward(10.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(10.0), TurtleCommand.Right(90.0))).flatten),
    ReviewChecks.startCalls("main", Seq("stufen" -> Seq(3), "springe" -> Seq(50), "stufen" -> Seq(2))))

  private def statuses(answer: ProgrammingState): Future[Seq[GradingStatus]] =
    Future.traverse(checks)(_.gradeState(answer, python).map(_.gradingStatus))

  test("a solved program passes every check in Java, Python and Snap; each check fails what breaks its rule") {
    val answer = java(solved)
    val broken = Seq(
      solved.replace("Turtle.penUp();", "Turtle.penDown();"),
      solved.replace("stufen(n - 1);", "").replace("if (n == 0) { return; }", "for (int i = 0; i < n; i++) {")
        .replace("Turtle.turnRight(90);", "Turtle.turnRight(90); }"),
      solved.replace("stufen(2);", "stufen(1);")).map(java)
    for {
      solvedResults <- Future.traverse(Seq(answer, answer.toPythonState, answer.toSnapStructured))(statuses)
      brokenResults <- Future.traverse(broken)(statuses)
    } yield {
      solvedResults.foreach(results => assertEquals(results, Seq.fill(checks.size)(GradingStatus.Correct)))
      assertEquals(brokenResults.map(_.map(_ == GradingStatus.Correct)),
        Seq(Seq(false, true, true), Seq(true, false, true), Seq(true, true, false)))
    }
  }
}
