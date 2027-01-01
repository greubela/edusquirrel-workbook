package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage}
import it.evadid.vm.conversion.intrinsics.{OperatorIntrinsics, SourceForm}
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralExpression}
import it.evadid.vm.conversion.neutral.NeutralExpression as E

/** Writes a shared operation's form ([[SourceForm]]) in a text language: the counterpart of reading it. How the operands
  * are written there is the language's writer's ([[FormWriter.Written]]).
  */
private[conversion] final class FormWriter(language: ProgrammingLanguage) {

  import FormWriter.Written

  /** The source of `form` with `operands`; none for syntax of its own, which the language's writer writes. */
  def apply(form: SourceForm, operands: Seq[Written]): Option[String] = form match {
    case SourceForm.Call(path, _) => Some(s"${path.mkString(".")}(${operands.map(_.value).mkString(", ")})")
    case SourceForm.Method(name) => Some(s"${operands.head.operand}.$name(${operands.tail.map(_.value).mkString(", ")})")
    case SourceForm.Field(path) => Some((operands.map(_.operand) ++ path).mkString("."))
    case SourceForm.Operator(symbol) => Some(operands match {
      case Seq(only) => symbol + (if symbol.last.isLetter then " " else "") + only.operand
      case several => several.zipWithIndex.map((operand, index) => if several.size == 2 then operand.operandOf(symbol, index) else operand.operand).mkString(s" $symbol ")
    })
    case SourceForm.Index => Some(s"${operands.head.operand}[${operands(1).value}]${operands.lift(2).fold("")(assigned => s" = ${assigned.value}")}")
    case SourceForm.Shape(source) => Some(written(source, operands).value)
    case SourceForm.Syntax => None
  }

  /** The [[SourceForm.Shape]] `source`, its gaps filled with `operands`. */
  private def written(source: NeutralExpression, operands: Seq[Written]): Written = {
    def inner(part: NeutralExpression) = written(part, operands)

    source match {
      case SourceForm.Operand(index) => operands(index)
      case E.Literal(raw) => Written(raw)
      case E.NoneValue => Written(if language == Java then "null" else "None")
      case E.Call(path, arguments) => apply(SourceForm.Call(path), arguments.map(inner)).fold(Written(""))(Written(_))
      case E.MethodCall(receiver, name, arguments) => apply(SourceForm.Method(name), (receiver +: arguments).map(inner)).fold(Written(""))(Written(_))
      case E.Binary(operator, left, right) =>
        val text = Seq(left, right).map(inner).zipWithIndex.map((part, index) => part.operandOf(operator.symbol, index)).mkString(s" ${operator.symbol} ")
        new Written(text, s"($text)", (outer, index) => if OperatorIntrinsics.bare(outer, index, operator.symbol) then text else s"($text)")
      case E.CollectionOperation(NeutralCollectionOperation.Contains, collection, Seq(item)) =>
        val text = s"${inner(item).operand} in ${inner(collection).operand}"
        new Written(text, s"($text)", (_, _) => s"($text)")
      case E.CollectionOperation(NeutralCollectionOperation.ToList, collection, Nil) =>
        Written(if language == Java then s"new ArrayList<>(${inner(collection).value})" else s"list(${inner(collection).value})")
      case other => throw IllegalArgumentException(s"$other is no part of a form.")
    }
  }
}

private[conversion] object FormWriter {
  /** An operand as its language writes it standing alone, with parentheses where an operator call needs them, and as
    * argument `index` of a binary operator; each is written only where it stands.
    */
  final class Written(alone: => String, grouped: => String, inOperator: (String, Int) => String) {
    def value: String = alone

    def operand: String = grouped

    def operandOf(operator: String, index: Int): String = inOperator(operator, index)
  }

  object Written {
    /** A part that never needs parentheses. */
    def apply(text: String): Written = new Written(text, text, (_, _) => text)
  }
}
