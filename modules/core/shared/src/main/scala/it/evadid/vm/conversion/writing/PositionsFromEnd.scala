package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.Messages

/** A negative position in a list or text counts from its end in the shared tree, as in Python, but not in `language`:
  * the position is written as it stands and reported, so that whoever needs the program to run there rewrites it with the
  * length. Python's reader already writes `xs[-1]` of a variable as `xs[len(xs) - 1]`; what it leaves (`make()[-1]`,
  * `xs[-n]`) is reported here. The bounds of a part (`t[-n:]`) are no such positions: the reader rejects what it cannot
  * write with the length.
  *
  * @param outcome the entry (`Message-<outcome>`) saying what `language` does at such a position
  */
private[conversion] final class PositionsFromEnd(language: ProgrammingLanguage, prefix: String, outcome: String) extends WritingRewrite {
  override val id: String = s"$prefix-positions-from-end"
  override val relevant = true

  override val patternDescription: MessageText = Messages("Pattern-positions-from-end", Messages.code(language.toString))

  override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
    def written(call: BeFunctionCall) = Seq(language, Python).flatMap(ProgrammingStateConverter.fragment(call, _, humanLanguage)).headOption.mkString

    WritingPattern.Rewritten(expression, expression.subtree.toVector.collect {
      case call: BeFunctionCall if PositionsFromEnd.position(call).exists(PositionsFromEnd.startsNegative) =>
        Messages(outcome, Messages.code(written(call).trim.stripSuffix(";")))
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

  /** Whether `position` is taken for a negative number: a negative literal, or a calculation that starts with a minus
    * (`-n - 1`, `-2 * n`) unless it adds a length (`-n + len(t)`) or adds to a number (`-1 + n`). Whether another one
    * (`i - 1`) gets negative only running the program shows.
    */
  private def startsNegative(position: BeExpression): Boolean = BeUseValue.wholeNumber(position) match {
    case Some(number) => number < 0
    case None => position match {
      case call: BeFunctionCall => (call.operatorSymbol, call.arguments) match {
        case (Some("-"), Seq(_)) => true
        case (Some("+"), Seq(left, right)) => !isLength(right) && BeUseValue.wholeNumber(left).isEmpty && startsNegative(left)
        case (Some("-" | "*" | "//"), Seq(left, _)) => startsNegative(left)
        case _ => false
      }
      case _ => false
    }
  }

  private def isLength(value: BeExpression): Boolean = value match {
    case call: BeFunctionCall => call.signature.intrinsic.exists(Set(BeIntrinsic.ListLength, BeIntrinsic.TextLength))
    case _ => false
  }
}
