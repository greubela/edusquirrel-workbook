package it.evadid.vm.state

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.BeProgram
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import munit.{Assertions, Location}
import scala.util.Try

/** Programs and what they do, for specs of reading, converting and running programs on every platform. */
object ProgramFixtures extends Assertions {

  /** `source` read as Python with the known libraries. */
  def python(source: String): ProgrammingStateTextBased = ProgrammingStateTextBased.fromRaw(source, Python, KnownDependencies.libraries)

  /** `source` read as Java with the known libraries. */
  def java(source: String): ProgrammingStateTextBased = ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)

  /** A Java class `Main` holding `members` (left out when empty) and a `main` method running the statements `main`. */
  def javaMainSource(main: String, members: String = ""): String = {
    val memberLines = if members.isEmpty then "" else members + "\n"
    s"class Main {\n$memberLines    public static void main(String[] args) {\n$main\n    }\n}\n"
  }

  /** [[javaMainSource]] read as Java with the known libraries. */
  def javaMain(main: String, members: String = ""): ProgrammingStateTextBased = java(javaMainSource(main, members))

  /** The block tree of the Python `source` read with the known libraries. */
  def pythonProgram(source: String): BeProgram =
    BeProgram(ProgrammingStateConverter.toBeExpression(ProgrammingStateTextBased.single(Python, source, KnownDependencies.libraries)).orThrow.expression)

  /** `state` written in `language` from its shared tree (so also its own language is written anew), without losing anything; fails the test with the conversion's messages otherwise. */
  def converted(state: ProgrammingState, language: ProgrammingLanguage)(using Location): ProgrammingState = {
    val result = ProgrammingStateConverter.convertToLanguage(state.toBeExpression, language)
    assert(!result.losesFunctionality, s"$language lost functionality: ${result.messages}\n$state")
    result.toOption.getOrElse(fail(s"no $language state for\n$state\n${result.messages}"))
  }

  /** `state` written in `language` from its shared tree, whatever converting loses; fails the test only when there is no result. */
  def convertedAllowingLoss(state: ProgrammingState, language: ProgrammingLanguage)(using Location): ProgrammingState =
    ProgrammingStateConverter.convertToLanguage(state.toBeExpression, language).toOption
      .getOrElse(fail(s"no $language state for\n$state"))

  /** The turtle commands of `state`'s startup run, in order, as graders compare them ([[ProgramAnalysis.completedCommands]]);
    * fails the test when the run does not complete.
    */
  def drawing(state: ProgrammingState)(using Location): List[TurtleCommand[Double]] =
    ProgramAnalysis.of(state).completedCommands.fold(reason => fail(s"no drawing: $reason\n$state"), _.toList)

  /** The arguments of the turtle commands a run of `state` completes, in order. */
  def distances(state: ProgrammingState)(using Location): List[Double] = drawing(state).flatMap(_.args)

  /** Snap's XML for the Python `source`, or why it has none. */
  def snapOf(source: String): Either[String, String] = Try(python(source).toSnapXml).toEither.left.map(_.toString)
}
