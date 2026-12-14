package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.interactions.programming.AllowedChanges.*
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

class ProtectedFunctionsGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val template = ProgrammingStateTextBased.fromRaw(
    "def quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n\ndef main():\n    quadrat(100)\n\nmain()", Python)
  // Reordered, reformatted, a comment and a new helper; quadrat's body changed.
  private val reformatted = ProgrammingStateTextBased.fromRaw(
    "# Hauptprogramm\ndef main():\n    quadrat( 100 )\n\ndef quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n        forward(0)\n\ndef helfer():\n    pass\n\nmain()", Python)
  private val changedMain = ProgrammingStateTextBased.fromRaw(
    "def quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n\ndef main():\n    quadrat(50)\n\nmain()", Python)
  private val renamedParameter = ProgrammingStateTextBased.fromRaw(
    "def quadrat(laenge):\n    for i in range(4):\n        forward(laenge)\n        right(90)\n\ndef main():\n    quadrat(100)\n\nmain()", Python)

  private def changed(allowed: AllowedChanges, state: ProgrammingState, reference: ProgrammingState = template): Future[(GradingStatus, Seq[String])] = {
    val grader = ProtectedFunctionsGrader(allowed, reference, "protected")
    grader.gradeStateSafe(state, true, UpdateImportance.MAJOR, TestExecutionContext()).map(_.gradingStatus -> grader.changed(state))
  }

  test("locked functions must keep parameters and body in every language; free and new functions may change") {
    val main = BlacklistedMethods(Set(FunctionRef("main")))
    val onlyQuadrat = WhitelistedMethods(Set(FunctionRef("quadrat")))
    for {
      same <- Future.traverse(Seq(template, template.toSnapStructured, reformatted))(changed(main, _))
      mainChanged <- changed(main, changedMain)
      whitelisted <- Future.traverse(Seq(reformatted, renamedParameter, changedMain))(changed(onlyQuadrat, _))
      quadratLocked <- Future.traverse(Seq(reformatted, renamedParameter))(changed(BlacklistedMethods(Set(FunctionRef("quadrat"))), _))
    } yield {
      assertEquals(same.map(_._1), Seq.fill(3)(GradingStatus.Correct))
      assertEquals(mainChanged, GradingStatus.Incorrect -> Seq("main"))
      assertEquals(whitelisted, Seq(GradingStatus.Correct -> Nil, GradingStatus.Correct -> Nil, GradingStatus.Incorrect -> Seq("main")))
      assertEquals(quadratLocked, Seq.fill(2)(GradingStatus.Incorrect -> Seq("quadrat")))
    }
  }

  test("a Java helper may move or change while main stays locked") {
    val javaTemplate = ProgrammingStateTextBased.fromRaw("public class Main {\n  static void greet(int times) {\n    System.out.println(\"Hallo\");\n  }\n\n  public static void main(String[] args) {\n    greet(2);\n  }\n}\n", Java)
    val helperChanged = ProgrammingStateTextBased.fromRaw("public class Main {\n  public static void main(String[] args) {\n    greet(2);\n  }\n\n  static void greet(int times) {\n    System.out.println(\"Moin\");\n  }\n}\n", Java)
    for {
      main <- changed(BlacklistedMethods(Set(FunctionRef("main"))), helperChanged, javaTemplate)
      greet <- changed(BlacklistedMethods(Set(FunctionRef("greet"))), helperChanged, javaTemplate)
    } yield {
      assertEquals(main._1, GradingStatus.Correct)
      assertEquals(greet._1, GradingStatus.Incorrect)
    }
  }

  test("an exercise adds the protection check only when changes are restricted, and only for functions it defines") {
    val restricted = ProgrammingExercise("protected", template,
      ProgrammingEditorConfig(allowedChanges = BlacklistedMethods(Set(FunctionRef("main")))))
    assertEquals(restricted.gradingElements.collect { case grader: ProtectedFunctionsGrader => grader.testId }, Seq("protected-protected"))
    assert(ProgrammingExercise("free", template).gradingElements.forall(!_.isInstanceOf[ProtectedFunctionsGrader]))
    intercept[IllegalArgumentException](ProgrammingExercise("missing", template,
      ProgrammingEditorConfig(allowedChanges = WhitelistedMethods(Set(FunctionRef("fehlt"))))))
    val config = upickle.default.read[ProgrammingEditorConfig](upickle.default.write(restricted.editorConfig))
    assertEquals(config.allowedChanges, restricted.editorConfig.allowedChanges)
    assertEquals(restricted.copy(editorConfig = config).gradingElements.map(_.key), restricted.gradingElements.map(_.key))
  }

  test("editors lock the spans of the starting program's locked functions; functions the answer adds stay free") {
    val javaTemplate = ProgrammingStateTextBased.fromRaw("public class Main {\n  static void greet() {\n    System.out.println(\"Hallo\");\n  }\n\n  public static void main(String[] args) {\n    greet();\n  }\n}\n", Java)
    val answer = "public class Main {\n  static void greet() {\n    System.out.println(\"Moin\");\n  }\n\n  static void extra() {\n  }\n\n  public static void main(String[] args) {\n    greet();\n  }\n}\n"
    val module = ProgrammingStateTextBased.fromRaw(answer, Java).asInstanceOf[ProgrammingStateTextBased]
    def lockedTexts(allowed: AllowedChanges) = allowed.lockedSpans(javaTemplate, module).map(span => span.text(answer).linesIterator.next().trim)
    assertEquals(lockedTexts(BlacklistedMethods(Set(FunctionRef("main")))), Seq("public static void main(String[] args) {"))
    assertEquals(lockedTexts(WhitelistedMethods(Set(FunctionRef("main")))), Seq("static void greet() {"))
    assertEquals(lockedTexts(NonModuleMethods), Nil)
    assertEquals(BlacklistedMethods(Set(FunctionRef("main"))).lockedSpans(javaTemplate,
      ProgrammingStateTextBased.fromRaw("def main():\n    pass\n", Python).asInstanceOf[ProgrammingStateTextBased]).size, 1)
  }

  test("a method is named by its class as the code spells it") {
    val program = ProgrammingStateTextBased.fromRaw("public class Main {\n  public static void main(String[] args) {\n  }\n}\n\n" +
      "class Helper {\n  void other() {}\n}", Java)
    val locked = BlacklistedMethods(Set(FunctionRef("other", Some("Helper")))).lockedFunctions(program)
    assertEquals(locked.map(_.label), Seq("Helper.other"))
    assert(locked.head.matches("other", "Helper"))
    assert(!locked.head.matches("other", "Main"))
    assertEquals(BlacklistedMethods(Set(FunctionRef("other", Some("Main")))).lockedFunctions(program), Nil)
  }
}
