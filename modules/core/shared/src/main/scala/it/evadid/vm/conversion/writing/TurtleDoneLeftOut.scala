package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.LanguageProfile
import it.evadid.vm.conversion.layer.Messages

/** Python's `turtle.done()` ([[BeIntrinsic.TurtleDone]]) keeps the window open at the program's end. `language` has no
  * such command, as its drawing stays anyway, so the statement is left out.
  */
private[conversion] final class TurtleDoneLeftOut(language: ProgrammingLanguage, prefix: String) extends WritingRewrite {
  override val id: String = s"$prefix-turtle-done-left-out"
  override val relevant = true

  override def patternDescription: MessageText = Messages("Pattern-turtle-done-left-out", Messages.code(LanguageProfile.displayName(language)))

  override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
    def isDone(statement: BeExpression) = statement match {
      case call: BeFunctionCall => call.signature.intrinsic.contains(BeIntrinsic.TurtleDone)
      case _ => false
    }

    def without(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
      case sequence: BeSequence if sequence.body.exists(isDone) => without(sequence.copy(body = sequence.body.filterNot(isDone)))
    }

    if !expression.subtree.exists(isDone) then WritingPattern.Rewritten(expression, Vector.empty)
    else WritingPattern.Rewritten(without(expression), Vector(patternDescription))
  }
}
