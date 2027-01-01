package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.{MessageArg, MessageText}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.Messages

/** A negative position in a list or text counts from its end in the shared tree, as in Python, but not in `language`:
  * the position is written as it stands and reported, so that whoever needs the program to run there rewrites it with the
  * length. Python's reader already writes `xs[-1]` of a variable as `xs[len(xs) - 1]`; what it leaves (`make()[-1]`,
  * `xs[-n]`) is reported here. The bounds of a part (`t[-n:]`) are no such positions: a bound the length takes before
  * the start (`xs[len(xs) - 5:]` of three items) must not count from the end again, so the reader rejects them.
  *
  * @param outcome what `language` does at such a position, given as its code
  */
private[conversion] final class PositionsFromEnd(language: ProgrammingLanguage, prefix: String, outcome: MessageArg => MessageText) extends WritingRewrite {
  override val id: String = s"$prefix-positions-from-end"
  override val relevant = true

  override val patternDescription: MessageText = Messages("Pattern-positions-from-end", Messages.code(language.toString))

  override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
    def written(call: BeFunctionCall) = Seq(language, Python).flatMap(ProgrammingStateConverter.fragment(call, _, humanLanguage)).headOption.mkString

    WritingPattern.Rewritten(expression, expression.subtree.toVector.collect {
      case call: BeFunctionCall if PositionsFromEnd.position(call).exists(BeUseValue.startsNegative) =>
        outcome(Messages.code(written(call).trim.stripSuffix(";")))
    }.distinct)
  }
}

private[conversion] object PositionsFromEnd {
  /** The position `call` takes in a list or text. */
  private def position(call: BeFunctionCall): Option[BeExpression] = call.signature.intrinsic.flatMap {
    case BeIntrinsic.ListGet | BeIntrinsic.ListSet | BeIntrinsic.ListRemoveAt | BeIntrinsic.ListInsert => call.arguments.headOption
    case BeIntrinsic.TextLetter => call.arguments.lift(1)
    case _ => None
  }
}
