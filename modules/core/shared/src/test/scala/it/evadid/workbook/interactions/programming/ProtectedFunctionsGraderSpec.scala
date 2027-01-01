package it.evadid.workbook.interactions.programming

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.programming.AllowedChanges.*
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

class ProtectedFunctionsGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val template = ProgrammingStateTextBased.fromRaw(
    "from turtle import *\n\ndef quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n\ndef main():\n    quadrat(100)\n\nmain()", Python)
  // Reordered, reformatted, a comment and a new helper; quadrat's body changed.
  private val reformatted = ProgrammingStateTextBased.fromRaw(
    "from turtle import *\n\n# Hauptprogramm\ndef main():\n    quadrat( 100 )\n\ndef quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n        forward(0)\n\ndef helfer():\n    pass\n\nmain()", Python)
  private val changedMain = ProgrammingStateTextBased.fromRaw(
    "from turtle import *\n\ndef quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n\ndef main():\n    quadrat(50)\n\nmain()", Python)
  private val renamedParameter = ProgrammingStateTextBased.fromRaw(
    "from turtle import *\n\ndef quadrat(laenge):\n    for i in range(4):\n        forward(laenge)\n        right(90)\n\ndef main():\n    quadrat(100)\n\nmain()", Python)

  private def changed(allowed: AllowedChanges, state: ProgrammingState, reference: ProgrammingState = template): Future[(Verdict, Seq[String])] = {
    val grader = ProtectedFunctionsGrader(allowed, reference, "protected")
    grader.resultFor(state, TestExecutionContext()).map(_.verdict.get -> grader.changed(state))
  }

  test("locked functions must keep parameters and body in every language; free and new functions may change") {
    val main = BlacklistedMethods(functionsNamed(template, "main"))
    val onlyQuadrat = WhitelistedMethods(functionsNamed(template, "quadrat"))
    for {
      same <- Future.traverse(Seq(template, template.toSnapStructured, reformatted))(changed(main, _))
      mainChanged <- changed(main, changedMain)
      whitelisted <- Future.traverse(Seq(reformatted, renamedParameter, changedMain))(changed(onlyQuadrat, _))
      quadratLocked <- Future.traverse(Seq(reformatted, renamedParameter))(changed(BlacklistedMethods(functionsNamed(template, "quadrat")), _))
    } yield {
      assertEquals(same.map(_._1), Seq.fill(3)(Verdict.Correct))
      assertEquals(mainChanged, Verdict.Incorrect -> Seq("main"))
      assertEquals(whitelisted, Seq(Verdict.Correct -> Nil, Verdict.Correct -> Nil, Verdict.Incorrect -> Seq("main")))
      assertEquals(quadratLocked, Seq.fill(2)(Verdict.Incorrect -> Seq("quadrat")))
    }
  }

  test("a locked function compares equal whatever types the rest of the program gives its attributes") {
    val node = "class Node:\n    def __init__(self):\n        self.next = None\n\n"
    val linkTemplate = ProgrammingStateTextBased.fromRaw(node + "def link():\n    pass\n\nlink()", Python)
    val linked = ProgrammingStateTextBased.fromRaw(node + "def link():\n    n: Node = Node()\n    n.next = Node()\n\nlink()", Python)
    changed(WhitelistedMethods(functionsNamed(linkTemplate, "link")), linked, linkTemplate).map(assertEquals(_, Verdict.Correct -> Nil))
  }

  test("a Java helper may move or change while main stays locked") {
    val javaTemplate = ProgrammingStateTextBased.fromRaw("public class Main {\n  static void greet(int times) {\n    System.out.println(\"Hallo\");\n  }\n\n  public static void main(String[] args) {\n    greet(2);\n  }\n}\n", Java)
    val helperChanged = ProgrammingStateTextBased.fromRaw("public class Main {\n  public static void main(String[] args) {\n    greet(2);\n  }\n\n  static void greet(int times) {\n    System.out.println(\"Moin\");\n  }\n}\n", Java)
    for {
      main <- changed(BlacklistedMethods(functionsNamed(javaTemplate, "main")), helperChanged, javaTemplate)
      greet <- changed(BlacklistedMethods(functionsNamed(javaTemplate, "greet")), helperChanged, javaTemplate)
    } yield {
      assertEquals(main._1, Verdict.Correct)
      assertEquals(greet._1, Verdict.Incorrect)
    }
  }

  test("an exercise adds the protection check only when changes are restricted, and only for functions it defines") {
    val restricted = ProgrammingExercise(ElementId("protected"), template,
      ProgrammingEditorConfig(allowedChanges = BlacklistedMethods(functionsNamed(template, "main"))))
    assertEquals(restricted.gradingElements.collect { case grader: ProtectedFunctionsGrader => grader.testId }, Seq("protected-protected"))
    assert(ProgrammingExercise(ElementId("free"), template, ProgrammingEditorConfig(keepGivenFunctions = false)).gradingElements
      .forall(!_.isInstanceOf[ProtectedFunctionsGrader]))
    val onlyMain = ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef main():\n    forward(10)\n\nmain()", Python)
    assert(ProgrammingExercise(ElementId("main only"), onlyMain).gradingElements.forall(!_.isInstanceOf[ProtectedFunctionsGrader]),
      "main alone is no given function: it only runs the program")
    intercept[IllegalArgumentException](functionsNamed(template, "fehlt"))
    val elsewhere = functionsNamed(ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef fehlt():\n    forward(1)\n\nfehlt()", Python), "fehlt")
    intercept[IllegalArgumentException](ProgrammingExercise(ElementId("missing"), template,
      ProgrammingEditorConfig(allowedChanges = WhitelistedMethods(elsewhere))))
    val config = upickle.default.read[ProgrammingEditorConfig](upickle.default.write(restricted.editorConfig))
    assertEquals(config.allowedChanges, restricted.editorConfig.allowedChanges)
    assertEquals(restricted.copy(editorConfig = config).gradingElements.map(_.key), restricted.gradingElements.map(_.key))
  }

  test("given functions stay by name and number of parameters in every language, unless the exercise frees them") {
    val exercise = ProgrammingExercise(ElementId("given"), template)
    val grader = exercise.gradingElements.collectFirst { case grader: ProtectedFunctionsGrader => grader }.get
    val removed = ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef main():\n    for i in range(4):\n        forward(100)\n        right(90)\n\nmain()", Python)
    val extraParameter = ProgrammingStateTextBased.fromRaw(
      "from turtle import *\n\ndef quadrat(distanz, winkel):\n    for i in range(4):\n        forward(distanz)\n        right(winkel)\n\ndef main():\n    quadrat(100, 90)\n\nmain()", Python)
    val javaKept = ProgrammingStateTextBased.fromRaw("public class Main {\n  static void quadrat(int laenge) {\n    forward(laenge);\n  }\n\n" +
      "  public static void main(String[] args) {\n    quadrat(10);\n  }\n}\n", Java)

    def graded(state: ProgrammingState) = grader.resultFor(state, TestExecutionContext())
      .map(_.verdict.get -> grader.missing(state))

    for {
      kept <- Future.traverse(Seq(template, template.toSnapStructured, reformatted, renamedParameter, changedMain, javaKept))(graded)
      lost <- Future.traverse(Seq(removed, removed.toSnapStructured, extraParameter))(graded)
    } yield {
      assertEquals(kept, Seq.fill(6)(Verdict.Correct -> Nil))
      assertEquals(lost, Seq.fill(3)(Verdict.Incorrect -> Seq("quadrat")))
      val freed = ProtectedFunctionsGrader(BlacklistedMethods(functionsNamed(template, "main")), template, "protected")
      assertEquals(freed.missing(removed), Nil, "without keepGivenFunctions only locked functions count")
    }
  }

  test("editors lock the spans of the starting program's locked functions; functions the answer adds stay free") {
    val javaTemplate = ProgrammingStateTextBased.fromRaw("public class Main {\n  static void greet() {\n    System.out.println(\"Hallo\");\n  }\n\n  public static void main(String[] args) {\n    greet();\n  }\n}\n", Java)
    val answer = "public class Main {\n  static void greet() {\n    System.out.println(\"Moin\");\n  }\n\n  static void extra() {\n  }\n\n  public static void main(String[] args) {\n    greet();\n  }\n}\n"
    val module = ProgrammingStateTextBased.fromRaw(answer, Java).asInstanceOf[ProgrammingStateTextBased]

    def lockedTexts(allowed: AllowedChanges) = allowed.lockedSpans(javaTemplate, module).map(span => span.text(answer).linesIterator.next().trim)

    assertEquals(lockedTexts(BlacklistedMethods(functionsNamed(javaTemplate, "main"))), Seq("public static void main(String[] args) {"))
    assertEquals(lockedTexts(WhitelistedMethods(functionsNamed(javaTemplate, "main"))), Seq("static void greet() {"))
    assertEquals(lockedTexts(NonModuleMethods), Nil)
    assertEquals(BlacklistedMethods(functionsNamed(javaTemplate, "main")).lockedSpans(javaTemplate,
      ProgrammingStateTextBased.fromRaw("def main():\n    pass\n", Python).asInstanceOf[ProgrammingStateTextBased]).size, 1)
  }

  test("functions are named by name or by Class.name as the code spells them, and checked across languages") {
    val program = ProgrammingStateTextBased.fromRaw("public class Main {\n  public static void main(String[] args) {\n    forward(1);\n  }\n}\n\n" +
      "class Helper {\n  void other() {}\n}", Java)
    val other = functionsNamed(program, "Helper.other")
    assertEquals(other, functionsNamed(program, "other"))
    assertEquals(BlacklistedMethods(other).lockedFunctions(program).map(label), Seq("Helper.other"))
    assert(other.forall(isMember(_, "other", "Helper")) && !other.exists(isMember(_, "other", "Main")))
    intercept[IllegalArgumentException](functionsNamed(program, "Main.other"))
    val javaStart = ProgrammingStateTextBased.fromRaw("public class Main {\n  static void greet(int times) {\n    System.out.println(\"Hallo\");\n  }\n\n  public static void main(String[] args) {\n    greet(2);\n  }\n}\n", Java)
    changed(BlacklistedMethods(functionsNamed(javaStart, "main", "greet")), javaStart.toPythonState, javaStart)
      .map(result => assertEquals(result, Verdict.Correct -> Nil, "the same program in Python keeps the locked functions"))
  }
}
