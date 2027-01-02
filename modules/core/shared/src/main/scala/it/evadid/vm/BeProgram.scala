package it.evadid.vm


import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineFunction, BeFunctionWithBody, BeNamedFunction, BeDefineVariable, BeFunctionSignature}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.naming.BeEntityName

import scala.annotation.tailrec

case class BeProgram(fullProgram: BeExpression) {
  override val toString: String = s"BeProgram($fullProgram)"
}

object BeProgram {
  /** Reserved source name of the `number`th Snap script without a startup hat (counted from 1):
    * `unused_code`, `unused_code_2`, … in Python and `unusedCode`, `unusedCode2`, … in Java.
    */
  def unusedCodeName(number: Int): BeEntityName =
    BeEntityName.fromUniversalNameInParts(if number == 1 then "unused_code" else s"unused_code_$number")

  /** Java's `unusedCode2` reads back as `unused_code2`, so the separator before the number is optional. */
  private val UnusedCodeUniversalName = "unused_code(?:_?[0-9]+)?".r

  /** Whether a universal (snake case) name is reserved for a script without a startup hat. */
  def isUnusedCodeName(universalName: String): Boolean = UnusedCodeUniversalName.matches(universalName)

  def isUnusedCode(function: BeNamedFunction): Boolean =
    isUnusedCodeName(function.signature.universalName)

  /** `expression` and its descendants, depth first in source order, that a run reaching `reach` runs: code outside
    * every function when it reaches the startup, a function's code when it reaches that function and every function
    * around it ([[Reach.runs]]). Static checks of what a program does judge only this code.
    */
  def usedCode(expression: BeExpression, reach: Reach): Vector[BeExpression] = {
    def walk(node: BeExpression, running: Boolean): Vector[BeExpression] = node match {
      case function: BeNamedFunction => if reach.runs(function) then function +: function.children.flatMap(walk(_, true)) else Vector.empty
      case other => (if running then Vector(other) else Vector.empty) ++ other.children.flatMap(walk(_, running))
    }

    walk(expression, reach.startup)
  }

  /** The code a run reaches: the startup (code outside every function) or not, and the program's own functions by name
    * and number of parameters. A call reaches every function of its name and number of parameters, so
    * an override reaches with the method it overrides. The unused code (scripts without a startup hat,
    * [[isUnusedCode]]) is never reached.
    */
  final case class Reach(startup: Boolean, functions: Set[(String, Int)]) {
    def runs(function: BeNamedFunction): Boolean = !isUnusedCode(function) && functions(Reach.key(function.signature))
  }

  object Reach {
    private def key(function: BeFunctionSignature): (String, Int) = (function.universalName, function.inputs.size)

    /** What a run of `program` from its start reaches: the startup and the functions it calls, transitively. */
    def fromStart(program: BeExpression): Reach = Reach(startup = true, closure(program, calledOutsideFunctions(program)))

    /** What a call of `function`, one of `program`'s, reaches: `function` and the functions it calls, transitively. */
    def fromCall(program: BeExpression, function: BeNamedFunction): Reach =
      Reach(startup = false, closure(program, Set(key(function.signature))))

    /** The keys of the functions `node` calls outside the functions it defines. */
    private def calledOutsideFunctions(node: BeExpression): Set[(String, Int)] = node.children.flatMap {
      case _: BeDefineFunction => Set.empty
      case call: BeFunctionCall => calledOutsideFunctions(call) + key(call.signature)
      case other => calledOutsideFunctions(other)
    }.toSet

    /** `start` and every function of `program` they call, transitively. */
    private def closure(program: BeExpression, start: Set[(String, Int)]): Set[(String, Int)] = {
      val functions = program.subtree.collect { case function: BeFunctionWithBody if !isUnusedCode(function) => function }
        .groupBy(function => key(function.signature))

      @tailrec def grow(pending: List[(String, Int)], reached: Set[(String, Int)]): Set[(String, Int)] = pending match {
        case Nil => reached
        case next :: rest =>
          val called = functions.getOrElse(next, Vector.empty).flatMap(function => calledOutsideFunctions(function.body))
            .toSet.filter(functions.contains).diff(reached)
          grow(called.toList ++ rest, reached ++ called)
      }

      val known = start.filter(functions.contains)
      grow(known.toList, known)
    }
  }

  lazy val empty: BeProgram = BeProgram(BeStartProgram(BeExpression.pass))

  def miniProgramExpression(): BeExpression = {
    val forwardName: BeEntityName = BeEntityName.fromMapInCodeNotation(Map(AppLanguage.German -> "vorwärts", AppLanguage.English -> "forward"))

    val distanceName: BeEntityName = BeEntityName.fromMapInCodeNotation(Map(AppLanguage.German -> "distanz", AppLanguage.English -> "distance"))

    val parameter: BeDefineVariable = BeDefineVariable(distanceName, BeDataType.Numeric)

    val forwardFunc = BeFunctionSignature.function(forwardName, List(parameter), None)

    BeStartProgram(
      BeSequence.optionalBody(
        List[BeExpression](
          BeFunctionCall(
            forwardFunc,
            Map(parameter -> BeUseValue(BeDataValueLiteral("100"), Some(parameter)))
          ),
          BeFunctionCall(
            forwardFunc,
            Map(parameter -> BeUseValue(BeDataValueLiteral("100"), Some(parameter)))
          )
        )
      )
    )
  }

  def miniProgram(): BeProgram =
    BeProgram(miniProgramExpression())

}
