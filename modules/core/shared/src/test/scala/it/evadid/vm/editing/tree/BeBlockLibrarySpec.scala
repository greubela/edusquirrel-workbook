package it.evadid.vm.editing.tree

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeForEach, BeSequence}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.state.ProgrammingStateBeExpression
import munit.FunSuite

/** The block editor's templates: each is a shared construct that converts to every language and runs. */
class BeBlockLibrarySpec extends FunSuite {
  private def intrinsics(expression: BeExpression): Set[BeIntrinsic] =
    expression.subtree.collect { case call: BeFunctionCall => call.signature.intrinsic }.flatten.toSet

  test("the value templates cover lists and for-each") {
    val templates = BeBlockLibrary.values.templates.map(_.statement)
    templates.foreach(template => assert(!template.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), template.toString))
    assert(templates.exists(_.isInstanceOf[BeForEach]))
    val used = templates.flatMap(intrinsics).toSet
    for intrinsic <- Seq(BeIntrinsic.ListOf, BeIntrinsic.ListAppend, BeIntrinsic.ListLength, BeIntrinsic.ListInsert, BeIntrinsic.ListRemoveAt,
      BeIntrinsic.ListContains, BeIntrinsic.ListIndexOf, BeIntrinsic.TextLength, BeIntrinsic.TextLetter, BeIntrinsic.TextUpper,
      BeIntrinsic.TextLower, BeIntrinsic.TextTrim, BeIntrinsic.TextContains, BeIntrinsic.TextSplit, BeIntrinsic.Pi,
      BeIntrinsic.RoundHalfUp, BeIntrinsic.RandomInteger) do
      assert(used.contains(intrinsic), s"$intrinsic in $used")
    assertEquals(BeBlockLibrary.standard.templates, BeBlockLibrary.turtle.templates ++ BeBlockLibrary.values.templates)
  }

  test("a program of all value templates runs and converts to every language") {
    def of(templates: Seq[BeBlockTemplate]) = ProgrammingStateBeExpression.of(BeStartProgram(Some(BeSequence.optionalBody(templates.map(_.statement).toList))))

    val program = of(BeBlockLibrary.values.templates)
    val deterministic = of(BeBlockLibrary.values.templates.filterNot(template => intrinsics(template.statement)(BeIntrinsic.RandomInteger)))
    val execution = deterministic.startupRun
    assert(execution.completed, execution.status.toString)
    assertEquals(execution.stdout.linesIterator.toList, List("3", "1", "2", "4", "True", "3", "5", "H", "HELLO", "hello", "Hello", "True", "2", math.Pi.toString, "3"))
    for language <- Seq(Python, Java, SnapLanguage) do {
      val converted = ProgrammingStateConverter.convertToLanguage(program, language)
      assert(converted.toOption.nonEmpty && !converted.losesFunctionality, s"$language: ${converted.messages}")
    }
  }
}
