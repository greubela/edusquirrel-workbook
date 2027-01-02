package it.evadid.vm.editing.tree

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeFunctionWithBody, BeFunctionSignature}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.types.BeChildRole.{BodySequence, ExpressionInSequence}

/** Scripts lying freely in a block workspace, as Snap!'s scripts without a startup hat: uncalled functions
  * `unused_code`, `unused_code_2`, … in the main sequence (see [[BeProgram.unusedCodeName]]). They are not run,
  * and every conversion keeps them as such functions.
  */
object BeFreeScripts {
  val main: BeNodePath = BeNodePath.root / BodySequence(0)

  /** The free scripts in program order, with the path of each function. */
  def of(program: BeProgram): Seq[(BeNodePath, BeFunctionWithBody)] =
    mainSequence(program).toSeq.flatMap(_.body.zipWithIndex.collect {
      case (function: BeFunctionWithBody, index) if BeProgram.isUnusedCode(function) => (main / ExpressionInSequence(index), function)
    })

  def isFreeScript(program: BeProgram, path: BeNodePath): Boolean = of(program).exists(_._1 == path)

  /** The statement at `from` becomes a free script of its own. */
  def detach(program: BeProgram, from: BeNodePath): Either[String, BeProgram] =
    for {
      statement <- BeProgramEditing.find(program, from).toRight(s"No statement at $from.")
      removed <- BeProgramEditing.remove(program, from)
      added <- add(removed, statement)
    } yield added

  /** Appends a free script holding `statement`. */
  def add(program: BeProgram, statement: BeExpression): Either[String, BeProgram] = {
    val sequence = mainSequence(program).getOrElse(BeExpression.pass)
    val number = of(program).size + 1
    val script = unused(number).defined(BeSequence.optionalBody(List(statement)))
    withMain(program, sequence.copy(body = sequence.body :+ script)).map(tidy)
  }

  private def unused(number: Int): BeFunctionSignature = BeFunctionSignature.function(BeProgram.unusedCodeName(number), Nil, None)

  /** Removes free scripts that became empty and numbers the others `unused_code`, `unused_code_2`, … in order. */
  def tidy(program: BeProgram): BeProgram = mainSequence(program).fold(program) { sequence =>
    val kept = sequence.body.filter {
      case function: BeFunctionWithBody if BeProgram.isUnusedCode(function) => function.body.body.nonEmpty
      case _ => true
    }
    val numbered = kept.foldLeft((1, Vector.empty[BeExpression])) {
      case ((number, done), function: BeFunctionWithBody) if BeProgram.isUnusedCode(function) =>
        (number + 1, done :+ function.copy(signature = unused(number)))
      case ((number, done), other) => (number, done :+ other)
    }._2.toList
    if numbered == sequence.body then program else withMain(program, sequence.copy(body = numbered)).getOrElse(program)
  }

  private def mainSequence(program: BeProgram): Option[BeSequence] =
    BeProgramEditing.find(program, main).collect { case sequence: BeSequence => sequence }

  private[editing] def withMain(program: BeProgram, sequence: BeSequence): Either[String, BeProgram] = program.fullProgram match {
    case BeStartProgram(None) => Right(BeProgram(BeStartProgram(Some(sequence))))
    case _ => BeProgramEditing.replace(program, main, sequence)
  }
}
