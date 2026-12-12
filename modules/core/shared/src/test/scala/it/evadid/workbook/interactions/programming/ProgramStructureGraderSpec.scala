package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.sync.UpdateImportance

import munit.FunSuite
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import ProgramStructureRequirement.*
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.support.TestExecutionContext
import scala.concurrent.{ExecutionContext, Future}

class ProgramStructureGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  private def grade(state: ProgrammingState, requirement: ProgramStructureRequirement) =
    ProgramStructureGrader(requirement, "structure", LanguageMapContentId("test/structure"))
      .gradeStateSafe(state, true, UpdateImportance.MAJOR, TestExecutionContext())

  test("comments and strings do not satisfy structural requirements") {
    val source = ProgrammingStateTextBased.fromRaw("# def quadrat(distanz): for i in range(4):\nforward(100)", Python)
    Future.traverse(Seq(UsesLoop, DefinesFunction("quadrat", Seq("distanz")))) { requirement =>
      grade(source, requirement).map(result => assertEquals(result.gradingStatus, GradingStatus.Incorrect))
    }
  }

  test("nested loops and named parameters are recognized in Python and Snap") {
    val source = ProgrammingStateTextBased.fromRaw("def quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\nfor j in range(5):\n    quadrat(100)", Python)
    Future.traverse(Seq(source, source.toSnapStructured)) { state =>
      Future.traverse(Seq(UsesLoop, DefinesFunction("quadrat", Seq("distanz")))) { requirement =>
        grade(state, requirement).map(result => assertEquals(result.gradingStatus, GradingStatus.Correct))
      }
    }
  }

  test("manual constraints reject loops, helpers and additional turtle commands independently") {
    val cases = Seq(
      ProgrammingStateTextBased.fromRaw("for i in range(4):\n    forward(100)", Python) -> NoLoops,
      ProgrammingStateTextBased.fromRaw("def quadrat():\n    forward(100)\nquadrat()", Python) -> NoFunctions,
      ProgrammingStateTextBased.fromRaw("penup()\nforward(100)", Python) -> OnlyCommands(Seq("forward", "right")))
    Future.traverse(cases)((state, requirement) => grade(state, requirement).map(result =>
      assertEquals(result.gradingStatus, GradingStatus.Incorrect)))
  }

  test("unparsable source reports an error instead of passing absence requirements") {
    grade(ProgrammingStateTextBased.fromRaw("def ???", Python), NoLoops).map(result => assert(result.gradingStatus.isError))
  }

  test("an unchanged function passes in every language; a changed body or parameter fails") {
    val template = ProgrammingStateTextBased.fromRaw(
      "def quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n\ndef main():\n    quadrat(100)\n\nmain()", Python)
    val reformatted = ProgrammingStateTextBased.fromRaw(
      "# Hauptprogramm\ndef main():\n    quadrat( 100 )\n\ndef quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n        forward(0)\n\nmain()", Python)
    val changedMain = ProgrammingStateTextBased.fromRaw(
      "def quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n\ndef main():\n    quadrat(50)\n\nmain()", Python)
    val renamedParameter = ProgrammingStateTextBased.fromRaw(
      "def quadrat(laenge):\n    for i in range(4):\n        forward(laenge)\n        right(90)\n\ndef main():\n    quadrat(100)\n\nmain()", Python)
    val javaTemplate = ProgrammingStateTextBased.fromRaw("public class Main {\n  static void greet(int times) {\n    System.out.println(\"Hallo\");\n  }\n\n  public static void main(String[] args) {\n    greet(2);\n  }\n}\n", Java)
    val javaHelperChanged = ProgrammingStateTextBased.fromRaw("public class Main {\n  public static void main(String[] args) {\n    greet(2);\n  }\n\n  static void greet(int times) {\n    System.out.println(\"Moin\");\n  }\n}\n", Java)
    def status(state: ProgrammingState, name: String, reference: ProgrammingState = template) =
      grade(state, FunctionUnchanged(name, reference)).map(_.gradingStatus)
    for {
      java <- status(javaHelperChanged, "main", javaTemplate)
      javaHelper <- status(javaHelperChanged, "greet", javaTemplate)
      same <- Future.traverse(Seq(template, template.toSnapStructured, reformatted))(status(_, "main"))
      changed <- status(changedMain, "main")
      renamed <- status(renamedParameter, "quadrat")
      edited <- status(reformatted, "quadrat")
    } yield {
      assertEquals((java, javaHelper), (GradingStatus.Correct, GradingStatus.Incorrect))
      assertEquals(same, Seq(GradingStatus.Correct, GradingStatus.Correct, GradingStatus.Correct))
      assertEquals(Seq(changed, renamed, edited), Seq(GradingStatus.Incorrect, GradingStatus.Incorrect, GradingStatus.Incorrect))
    }
  }
}
