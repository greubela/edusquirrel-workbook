package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import scala.concurrent.ExecutionContext.Implicits.global
import munit.FunSuite
import ProgrammingPermissionsGrader.Violation
import upickle.default.*

class ProgrammingPermissionsGraderSpec extends FunSuite {
  private val dependencies = Set(KnownDependencies.turtle, KnownDependencies.system)
  private val forwardOnly = ProgrammingEditorConfig(allowedCommands = Some(Set(TurtleOperations.reference("forward"))))

  private def state(code: String, java: Boolean = false): ProgrammingState =
    ProgrammingState.fromRaw(code, if java then Java else Python, dependencies)

  test("configuration round-trips with canonical callable identities rather than source spellings") {
    assertEquals(read[ProgrammingEditorConfig](write(forwardOnly)), forwardOnly)
    assertEquals(TurtleOperations.reference("fd"), TurtleOperations.reference("forward"))
    assertEquals(forwardOnly.availableFunctions.map(_.signature.reference), Seq(TurtleOperations.reference("forward")))
    intercept[IllegalArgumentException](forwardOnly.copy(allowedLanguages = Nil))
    intercept[IllegalArgumentException](forwardOnly.copy(allowedLanguages = Seq(Java, Java)))
  }

  test("manually typed forbidden commands remain saved and receive an incorrect grade") {
    val source = state("from turtle import *\nforward(10)\nleft(90)\n")
    val before = ProgrammingState.serializer.serialize(source)
    val grader = ProgrammingPermissionsGrader(forwardOnly, "permissions")
    grader.resultFor(source, ExecutionContextInformation.default).map { result =>
      assertEquals(result.verdict, Some(Verdict.Incorrect))
      assertEquals(ProgrammingState.serializer.serialize(source), before)
      assert(grader.violations(source).contains(Violation.Command("left")))
    }
  }

  test("the same call permissions apply to Python, Java and converted Snap programs") {
    val grader = ProgrammingPermissionsGrader(forwardOnly, "permissions")
    val allowed = state("from turtle import *\nfd(5)\n")
    assertEquals(grader.violations(allowed), Nil)
    assertEquals(grader.violations(state("class Main { public static void main(String[] args) { Turtle.forward(5); } }", true)), Nil)
    assertEquals(grader.violations(allowed.toSnapStructured), Nil)
    assert(grader.violations(state("class Main { public static void main(String[] args) { Turtle.left(90); } }", true)).nonEmpty)
  }

  test("loop restrictions inspect program structure, including unreachable function bodies") {
    val noLoops = ProgrammingEditorConfig(allowedStructures = ProgramStructure.values.toSet -- Set(
      ProgramStructure.Repeat, ProgramStructure.WhileLoop, ProgramStructure.ForLoop, ProgramStructure.ForEachLoop))
    val grader = ProgrammingPermissionsGrader(noLoops, "no-loops")
    assert(grader.violations(state("from turtle import *\ndef unused():\n    for i in range(3):\n        forward(10)\n\nforward(1)\n")).nonEmpty)
    assertEquals(grader.violations(state("from turtle import *\nforward(1)\n")), Nil)
  }

  test("a typed call cannot bypass the exercise's dependency policy") {
    val grader = ProgrammingPermissionsGrader(ProgrammingEditorConfig(allowedDependencies = Seq(KnownDependencies.turtle)), "libraries")
    assert(grader.violations(state("print(3)\n")).nonEmpty)
    assertEquals(grader.violations(state("from turtle import *\nforward(3)\n")), Nil)
  }

  test("unknown or unsupported code cannot receive a successful permission grade") {
    val source = state("missing(3)\n")
    val grader = ProgrammingPermissionsGrader(ProgrammingEditorConfig(), "permissions")
    grader.resultFor(source, ExecutionContextInformation.default).map { result =>
      assert(result.verdict != Some(Verdict.Correct))
    }
  }
  test("required entry wrappers are allowed while learner-defined functions still need permission") {
    val rules = forwardOnly.copy(allowedStructures = Set.empty)
    val grader = ProgrammingPermissionsGrader(rules, "minimal")
    assertEquals(grader.violations(state("class Main { public static void main(String[] args) { Turtle.forward(5); } }", true)), Nil)
    assert(grader.violations(state("from turtle import *\ndef helper():\n    forward(5)\n\nhelper()\n")).contains(Violation.Structure(ProgramStructure.Functions)))
  }

  test("permissions are checked in untaken branches and for collection operations") {
    val grader = ProgrammingPermissionsGrader(forwardOnly.copy(allowedStructures = Set.empty), "minimal")
    assert(grader.violations(state("from turtle import *\nif False:\n    left(90)\n")).contains(Violation.Command("left")))
    assert(grader.violations(state("values = [1, 2]\nvalues.append(3)\n")).contains(Violation.Structure(ProgramStructure.Collections)))

    val noLists = ProgrammingPermissionsGrader(ProgrammingEditorConfig.allLibraries.copy(
      allowedStructures = ProgramStructure.values.toSet - ProgramStructure.Collections), "no-lists")
    assertEquals(noLists.violations(state("for c in \"ab\":\n    print(c)\n")), Nil, "a loop over a text needs only the loop")
    assertEquals(noLists.violations(state("letters = list(\"ab\")\n")), Seq(Violation.Structure(ProgramStructure.Collections)))
  }

  test("rule identities are deterministic and ignore unrelated presentation and limit settings") {
    val config = ProgrammingEditorConfig.allLibraries
    val original = ProgrammingPermissionsGrader(config, "same")
    val reordered = ProgrammingPermissionsGrader(config.copy(allowedDependencies = config.allowedDependencies.reverse), "same")
    assertEquals(original.key, reordered.key)
    val differentLimits = config.copy(allowedLanguages = Seq(Java),
      maxCommandUsage = MaxCommandUsage(occurrencesInCode = Map(TurtleOperations.reference("forward") -> 0)))
    assertEquals(original.key, ProgrammingPermissionsGrader(differentLimits, "same").key)
    assertNotEquals(original.key, ProgrammingPermissionsGrader(config.copy(allowedStructures = Set.empty), "same").key)
    assertEquals(read[ProgrammingPermissionsGrader](write(original)).key, original.key)
  }

  test("typing a math built-in cannot bypass operator restrictions") {
    val source = state("from turtle import *\nforward(abs(4))\n")
    val noOperators = ProgrammingPermissionsGrader(forwardOnly.copy(allowedStructures = Set.empty), "no-math")
    assert(noOperators.violations(source).contains(Violation.Structure(ProgramStructure.Operators)))
    assertEquals(ProgrammingPermissionsGrader(forwardOnly, "math").violations(source), Nil)
  }

  test("a negative number is no operator in any language, while negating anything else is") {
    val noOperators = ProgrammingPermissionsGrader(forwardOnly.copy(allowedStructures = Set.empty), "no-operators")
    val negative = state("from turtle import *\nforward(-45)\nforward(-2.5)\n")
    Seq(negative, negative.toSnapStructured, negative.toJavaState).foreach(program =>
      assertEquals(noOperators.violations(program), Nil, program.associatedLanguage.name))
    Seq("from turtle import *\nforward(-abs(4))\n", "from turtle import *\nforward(0 - 45)\n", "from turtle import *\nforward(--45)\n").foreach(code =>
      assert(noOperators.violations(state(code)).contains(Violation.Structure(ProgramStructure.Operators)), code))
  }

  test("inline console output is a system command, independently of operator permissions") {
    val source = state("class Main { public static void main(String[] args) { System.out.print(1); System.err.print(2); } }", true)
    val rules = ProgrammingEditorConfig(allowedStructures = Set.empty)
    assertEquals(ProgrammingPermissionsGrader(rules, "console").violations(source), Nil)
    assert(ProgrammingPermissionsGrader(rules.copy(allowedDependencies = Seq(KnownDependencies.turtle)),
      "no-console").violations(source).nonEmpty)
  }

}
