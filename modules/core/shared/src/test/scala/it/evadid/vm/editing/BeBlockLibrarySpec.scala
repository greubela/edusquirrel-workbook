package it.evadid.vm.editing

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeForEach, BeSequence}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import munit.FunSuite

/** The block editor's templates: each is a shared construct that converts to every language and runs. */
class BeBlockLibrarySpec extends FunSuite {
  private def intrinsics(expression: BeExpression): Set[BeIntrinsic] =
    expression.subtree.collect { case call: BeFunctionCall => call.funcDef.intrinsic }.flatten.toSet

  test("the value templates cover lists, for-each, texts, π, rounding and random numbers") {
    val templates = BeBlockLibrary.values.templates.map(_.statement)
    templates.foreach(template => assert(!template.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), template.toString))
    assert(templates.exists(_.isInstanceOf[BeForEach]))
    val used = templates.flatMap(intrinsics).toSet
    for intrinsic <- Seq(BeIntrinsic.ListOf, BeIntrinsic.ListInsert, BeIntrinsic.ListRemoveAt, BeIntrinsic.ListContains,
        BeIntrinsic.ListIndexOf, BeIntrinsic.TextLength, BeIntrinsic.TextLetter, BeIntrinsic.TextUpperCase,
        BeIntrinsic.TextLowerCase, BeIntrinsic.TextTrim, BeIntrinsic.TextContains, BeIntrinsic.Pi, BeIntrinsic.RoundHalfUp,
        BeIntrinsic.RandomInteger) do
      assert(used.contains(intrinsic), s"$intrinsic in $used")
    assertEquals(BeBlockLibrary.standard.templates, BeBlockLibrary.turtle.templates ++ BeBlockLibrary.values.templates)
  }

  test("a program of all value templates runs and converts to every language") {
    def of(templates: Seq[BeBlockTemplate]) = ProgrammingStateBeExpression.of(BeStartProgram(Some(BeSequence.optionalBody(templates.map(_.statement).toList))))
    val program = of(BeBlockLibrary.values.templates)
    // A random number is no result known in advance, so the run leaves it out.
    val execution = of(BeBlockLibrary.values.templates.filterNot(template => intrinsics(template.statement)(BeIntrinsic.RandomInteger))).programExecution
    assert(execution.completed, execution.status.toString)
    val lines = execution.stdout.linesIterator.toList
    assertEquals(lines.take(3), List("3", "1", "2"))
    for printed <- Seq("5", "H", "HALLO", "hallo", "Hallo") do assert(lines.contains(printed), s"$printed in $lines")
    for language <- Seq(Python, Java, SnapLanguage) do {
      val converted = program.convertToLanguage(language)
      assert(converted.finalState.nonEmpty && !converted.hasLostFunctionality, s"$language: ${converted.conversionInfo}")
    }
  }
}
