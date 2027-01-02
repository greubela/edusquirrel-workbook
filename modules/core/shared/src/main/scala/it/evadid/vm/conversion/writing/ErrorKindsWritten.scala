package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeTry
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.modules.ErrorFunctionality
import it.evadid.vm.naming.{ErrorKind, ErrorNames}

/** An error of a kind `language` has no class for is written as one of the nearest broader kind
  * ([[ErrorNames.nearest]]), which the writer's names follow by themselves: a thrown error is caught by more, and a
  * handler catches more. This pattern reports each, and rejects a handler that another one then covers.
  */
private[conversion] final class ErrorKindsWritten(language: ProgrammingLanguage, prefix: String) extends WritingRewrite {
  override val id: String = s"$prefix-error-kinds"
  override val relevant = true

  override val patternDescription: MessageText = Messages("Pattern-error-kinds", Messages.code(language.toString))

  override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
    def name(kind: ErrorKind) = Messages.code(ErrorNames.nameIn(kind, language).mkString)

    def elsewhere(kind: ErrorKind) = Messages.code(ErrorNames.nameElsewhere(kind))

    WritingPattern.Rewritten(expression, expression.subtree.toVector.flatMap {
      case call: BeFunctionCall => ErrorFunctionality.made(call).filter(changes).map(kind =>
        Messages("ErrorKindThrown", elsewhere(kind), Messages.code(language.toString), name(kind))).toVector
      case attempt: BeTry =>
        val caught = attempt.handlers.flatMap(handler => ErrorKind.named(handler.caught.name))
        ErrorKind.covered(caught, ErrorNames.nearest(_, language)).foreach((covered, earlier) => throw ProgrammingConversionException.unsupported(
          UnsupportedReason.CoveredHandlerIn(ErrorNames.nameElsewhere(covered), ErrorNames.nameElsewhere(earlier), language.toString,
            ErrorNames.nameIn(earlier, language).mkString)))
        caught.toVector.filter(changes).map(kind => Messages("ErrorKindCaught", elsewhere(kind), Messages.code(language.toString), name(kind)))
      case _ => Vector.empty
    }.distinct)
  }

  private def changes(kind: ErrorKind): Boolean = ErrorNames.nearest(kind, language) != kind
}
