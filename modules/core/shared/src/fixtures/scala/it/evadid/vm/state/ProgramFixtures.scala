package it.evadid.vm.state

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.BeProgram
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import munit.{Assertions, Location}
import scala.util.Try

/** Programs and what they do, for specs of reading, converting and running programs on every platform. */
object ProgramFixtures extends Assertions {

  /** `source` read as Python with the known libraries. */
  def python(source: String): ProgrammingState = ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries)

  /** `source` read as Java with the known libraries. */
  def java(source: String): ProgrammingState = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)

  /** The block tree of the Python `source`, read without libraries. */
  def pythonProgram(source: String): BeProgram =
    BeProgram(ProgrammingStateConverter.toBeExpression(ProgrammingStateTextBased.single(Python, source, Set.empty)).orThrow.expression)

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

  /** The turtle commands a run of `state` completes, in order. */
  def drawing(state: ProgrammingState): List[TurtleCommand[Double]] =
    state.toBeExpression.turtleCommandExecutionInfo.completedCommands

  /** The arguments of the turtle commands a run of `state` completes, in order. */
  def distances(state: ProgrammingState): List[Double] = drawing(state).flatMap(_.args)

  /** Snap's XML for the Python `source`, or why it has none. */
  def snapOf(source: String): Either[String, String] = Try(python(source).toSnapXml).toEither.left.map(_.toString)
}
