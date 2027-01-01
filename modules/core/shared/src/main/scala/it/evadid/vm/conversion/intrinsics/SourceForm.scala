package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.SharedFunction
import it.evadid.vm.conversion.neutral.NeutralExpression
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.types.StringLiteral

/** A form in a language's source, which knows no operation: a [[SharedOperation]] says what it means there. Its operands
  * are, in order, the value a method is called on and the arguments.
  */
private[vm] enum SourceForm {
  /** A call by name, `math.sqrt(x)` or a Snap block's selector. A Snap block that names its function in a menu
    * (`sqrt of`) has those `options` before its operands.
    */
  case Call(path: Seq[String], options: Seq[String] = Nil)

  /** A call on the first operand: `xs.append(v)`. */
  case Method(name: String)

  /** A name or field without operands, `math.pi`, or an attribute of the only operand, `xs.length`. */
  case Field(path: Seq[String])

  /** A symbol between its operands or before its only one: `a + b`, `not a`; `a |= b` changes the first operand. */
  case Operator(symbol: String)

  /** An item of the first operand, `xs[i]`, or with a third operand its assignment, `xs[i] = v`. */
  case Index

  /** A form made of others: an expression as the language's reading sees it, with the operands as [[SourceForm.operand]]
    * (`math.floor(x + 0.5)`).
    */
  case Shape(source: NeutralExpression)

  /** Syntax of its own (`[a, b]`, `(int) x`), which the language's lowering reads and its writer writes. */
  case Syntax
}

private[vm] object SourceForm {
  /** Operand `index` in a [[SourceForm.Shape]]. */
  def operand(index: Int): NeutralExpression = E.Name(operandPrefix + index)

  /** No source name starts so. */
  private val operandPrefix = "\u0000operand"

  object Operand {
    def unapply(expression: NeutralExpression): Option[Int] = expression match {
      case E.Name(name) if name.startsWith(operandPrefix) => name.stripPrefix(operandPrefix).toIntOption
      case _ => None
    }
  }

  /** An option of a Snap block's menu as a call's argument: the text the menu shows. */
  def option(name: String): NeutralExpression = E.Literal(StringLiteral.quote(name))

  extension (form: SourceForm) {
    /** The name the form calls, or the name or field it is: what reading looks a form up by. */
    def path: Option[Seq[String]] = form match {
      case Call(path, _) => Some(path)
      case Field(path) => Some(path)
      case Shape(E.Call(path, _)) => Some(path)
      case _ => None
    }

    /** The operands `expression` has if it is this form with `arity` of them (any number when none). */
    def read(expression: NeutralExpression, arity: Option[Int]): Option[Seq[NeutralExpression]] = (form, expression) match {
      case (Call(path, options), E.Call(called, arguments)) if called == path =>
        val (chosen, operands) = arguments.splitAt(options.size)
        Option.when(chosen == options.map(option) && arity.forall(_ == operands.size))(operands)
      case (Shape(source), _) => matched(source, expression).flatMap(found =>
        Option.when(arity.contains(found.size))((0 until found.size).flatMap(found.get)).filter(_.size == found.size))
      case _ => None
    }
  }

  /** The operands by index where `expression` is `source` with something for each of them. */
  private def matched(source: NeutralExpression, expression: NeutralExpression): Option[Map[Int, NeutralExpression]] = (source, expression) match {
    case (Operand(index), _) => Some(Map(index -> expression))
    case (E.Call(path, sources), E.Call(called, arguments)) if path == called => all(sources, arguments)
    case (E.MethodCall(receiver, name, sources), E.MethodCall(on, called, arguments)) if name == called => all(receiver +: sources, on +: arguments)
    // A method of a variable is read as a call of a qualified name.
    case (_: E.MethodCall, E.Call(path, arguments)) if path.size > 1 => matched(source, E.MethodCall(E.read(path.init), path.last, arguments))
    case (E.Binary(operator, left, right), E.Binary(written, first, second)) if operator == written => all(Seq(left, right), Seq(first, second))
    case _ => Option.when(source == expression)(Map.empty)
  }

  private def all(sources: Seq[NeutralExpression], expressions: Seq[NeutralExpression]): Option[Map[Int, NeutralExpression]] =
    if sources.size != expressions.size then None
    else sources.zip(expressions).foldLeft(Option(Map.empty[Int, NeutralExpression]))((done, pair) =>
      done.flatMap(found => matched(pair._1, pair._2).map(found ++ _)))
}

/** How a language writes an operation and what else it reads as it. Where several operations are `written` alike, reading
  * means the first one in the table ([[SharedOperations]]).
  */
private[vm] final case class Notation(written: SourceForm, alsoRead: Seq[SourceForm] = Nil) {
  def forms: Seq[SourceForm] = written +: alsoRead
}

/** A reading beside an operation's notations: a call of `path` in `language` that means one of `operations` by its
  * arguments ([[read]]; none when they do not fit): `Map.of(k, v)` is a dictionary's construction, `list(d.keys())` its
  * keys.
  */
private[vm] final case class CallPattern(language: ProgrammingLanguage, path: Seq[String], operations: Set[SharedFunction],
    read: Seq[NeutralExpression] => Option[NeutralExpression])
