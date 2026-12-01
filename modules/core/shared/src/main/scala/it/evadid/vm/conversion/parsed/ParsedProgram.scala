package it.evadid.vm.conversion.parsed

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.parsing.source.SourceSpan

/** Language-neutral source structure produced by the fastparse front ends.
  *
  * Python ([[it.evadid.vm.parsing.python.clean.PythonAstParserSimple]]) and Java
  * ([[it.evadid.vm.parsing.java.clean.JavaParser]]) parse into their own syntax trees; their adapters
  * translate those into this model, keeping raw names, raw literals and declared types. A single
  * [[ParsedProgramBuilder]] then declares every class and function before it builds bodies, so calls
  * can be bound to user definitions and to known names such as the turtle library. Both languages
  * therefore share one set of binding rules.
  */
final case class ParsedProgram(statements: Seq[ParsedStatement]) {
  import ParsedStatement as S
  import ParsedExpression as E

  /** This program with the visibility `visibility` gives a class (by its name and no member) or a class's member (by
    * class and member name) where the source cannot show it, such as Python's package-private members and public classes
    * kept in its state's meta information.
    */
  def withVisibility(visibility: PartialFunction[(String, Option[String]), BeVisibility]): ParsedProgram =
    ParsedProgram(statements.map {
      case definition: S.ClassDef => definition.copy(
        fields = definition.fields.map(field => visibility.lift(definition.name -> Some(field.name)).fold(field)(found => field.copy(visibility = found))),
        // A constructor goes by its class's name, as in Java (Python's `__init__`).
        methods = definition.methods.map(method => visibility.lift(definition.name ->
          Some(if method.kind == ParsedFunctionKind.Constructor then definition.name else method.name)).fold(method)(found => method.copy(visibility = found))),
        visibility = visibility.lift(definition.name -> None).getOrElse(definition.visibility))
      case other => other
    })

  /** This program with its class members renamed and given a visibility by `member` (name to new name and visibility,
    * where it applies): their declarations, accesses (`x.name`, `x.name = …`) and calls (`x.name(…)`, `Owner.name(…)`).
    * Python reads a member's visibility from its name this way.
    */
  def withMembers(member: PartialFunction[String, (String, BeVisibility)]): ParsedProgram = {
    def name(value: String): String = member.lift(value).fold(value)(_._1)
    def expression(value: ParsedExpression): ParsedExpression = value match {
      case E.Member(receiver, field) => E.Member(expression(receiver), name(field))
      case E.MethodCall(receiver, method, arguments) => E.MethodCall(expression(receiver), name(method), arguments.map(expression))
      case E.Call(path, arguments) => E.Call(if path.size > 1 then path.init :+ name(path.last) else path, arguments.map(expression))
      case E.Unary(operator, operand) => E.Unary(operator, expression(operand))
      case E.Binary(operator, left, right) => E.Binary(operator, expression(left), expression(right))
      case E.Construct(className, arguments) => E.Construct(className, arguments.map(expression))
      case E.ListOf(items, element) => E.ListOf(items.map(expression), element)
      case E.ListFilled(length, item, element) => E.ListFilled(expression(length), expression(item), element)
      case E.Index(receiver, index, origin) => E.Index(expression(receiver), expression(index), origin)
      case other => other
    }
    def function(definition: S.FunctionDef, isMember: Boolean): S.FunctionDef = {
      val renamed = Option.when(isMember)(member.lift(definition.name)).flatten
      definition.copy(name = renamed.fold(definition.name)(_._1), body = definition.body.map(statement),
        visibility = renamed.fold(definition.visibility)(_._2))
    }
    def statement(value: ParsedStatement): ParsedStatement = value match {
      case definition: S.ClassDef => definition.copy(fields = definition.fields.map { field =>
        val renamed = member.lift(field.name)
        field.copy(name = renamed.fold(field.name)(_._1), initial = field.initial.map(expression),
          assigned = field.assigned.map((value, parameters) => expression(value) -> parameters),
          visibility = renamed.fold(field.visibility)(_._2))
      }, methods = definition.methods.map(function(_, isMember = true)))
      case definition: S.FunctionDef => function(definition, isMember = false)
      case S.Declare(variable, typeHint, initial) => S.Declare(variable, typeHint, initial.map(expression))
      case S.Assign(variable, typeHint, value) => S.Assign(variable, typeHint, expression(value))
      case S.AssignMember(receiver, field, value) => S.AssignMember(expression(receiver), name(field), expression(value))
      case S.AssignIndex(receiver, index, value) => S.AssignIndex(expression(receiver), expression(index), expression(value))
      case S.If(condition, thenBody, elseBody) => S.If(expression(condition), thenBody.map(statement), elseBody.map(statement))
      case S.While(condition, body) => S.While(expression(condition), body.map(statement))
      case S.Repeat(times, body) => S.Repeat(expression(times), body.map(statement))
      case loop: S.For => loop.copy(start = expression(loop.start), endInclusive = expression(loop.endInclusive), body = loop.body.map(statement))
      case loop: S.ForEach => loop.copy(list = expression(loop.list), body = loop.body.map(statement))
      case S.Return(value) => S.Return(value.map(expression))
      case S.Evaluate(value) => S.Evaluate(expression(value))
      case other => other
    }
    ParsedProgram(statements.map(statement))
  }
}

/** Declared types; the adapters map language spellings onto these: whole numbers (`int`, `long`, Python `int`) to
  * `Integer`, other numbers (`double`, `float`) to `Numeric`, so a round trip keeps a whole-number type whole.
  */
enum ParsedType {
  case AnyValue, Integer, Numeric, Boolean, Text, Date, Unit
  case Named(name: String)
  case Union(options: Seq[ParsedType])
  /** Python `list[T]`, Java `List<T>`, `ArrayList<T>` and arrays `T[]`. */
  case ListOf(element: ParsedType)
}

enum ParsedFunctionKind {
  case Function, Method, StaticMethod, Constructor
}

final case class ParsedParameter(name: String, typeHint: Option[ParsedType])

sealed trait ParsedStatement

object ParsedStatement {
  /** `source` is retained so that unsupported classes can be reported with their text. */
  final case class ClassDef(name: String, fields: Seq[Field], methods: Seq[FunctionDef], source: String,
      visibility: BeVisibility = BeVisibility.Package) extends ParsedStatement

  /** A class attribute. A class-level default has `initial`; an instance field assigned in a method
    * keeps that `assigned` value with the method's parameters, which only determine the field type.
    */
  final case class Field(name: String, typeHint: Option[ParsedType], initial: Option[ParsedExpression],
      assigned: Option[(ParsedExpression, Seq[ParsedParameter])] = None, isStatic: Boolean = false,
      visibility: BeVisibility = BeVisibility.Public)

  /** `visibility` applies to methods and constructors. */
  final case class FunctionDef(name: String, parameters: Seq[ParsedParameter], returnType: Option[ParsedType],
      body: Seq[ParsedStatement], kind: ParsedFunctionKind, origin: Option[SourceSpan] = None,
      visibility: BeVisibility = BeVisibility.Public) extends ParsedStatement

  /** Python `global a, b`: the enclosing function assigns these module variables. */
  final case class Global(names: Seq[String]) extends ParsedStatement

  final case class Declare(name: String, typeHint: ParsedType, initial: Option[ParsedExpression] = None) extends ParsedStatement

  final case class Assign(name: String, typeHint: Option[ParsedType], value: ParsedExpression) extends ParsedStatement

  final case class AssignMember(receiver: ParsedExpression, member: String, value: ParsedExpression) extends ParsedStatement

  /** Python `xs[i] = v` and Java `xs[i] = v`: replaces an item of a list. */
  final case class AssignIndex(receiver: ParsedExpression, index: ParsedExpression, value: ParsedExpression) extends ParsedStatement

  final case class If(condition: ParsedExpression, thenBody: Seq[ParsedStatement], elseBody: Seq[ParsedStatement]) extends ParsedStatement

  final case class While(condition: ParsedExpression, body: Seq[ParsedStatement]) extends ParsedStatement

  /** A counting loop whose counter is not observable; `times` is any numeric expression. */
  final case class Repeat(times: ParsedExpression, body: Seq[ParsedStatement]) extends ParsedStatement

  /** A counting loop with an inclusive end that counts up (`up`) or down by one and makes no pass when
    * the bounds point the other way, like Python's `range` and Java's counting `for`. A `typeHint` declares a new
    * counter of that type (Java's `for (double d = 0; …)`); without one the loop counts with the visible variable of
    * that name of its own scope (a Python counter is local to its function), or a new `int` one, as Python's `range`
    * counts with whole numbers.
    */
  final case class For(variable: String, start: ParsedExpression, endInclusive: ParsedExpression, body: Seq[ParsedStatement],
      up: Boolean = true, typeHint: Option[ParsedType] = None) extends ParsedStatement

  /** A loop over the items of `list` (Java's `for (T item : list)`, Python's `for item in list`); a `typeHint`
    * declares the item variable's type, otherwise it takes the list's item type.
    */
  final case class ForEach(variable: String, list: ParsedExpression, body: Seq[ParsedStatement], typeHint: Option[ParsedType] = None)
      extends ParsedStatement

  /** A loop that runs `update` after each pass, as Java's general `for` and Python's stepped `range`:
    * the initialisation, then a while loop whose body ends with the update. The shared tree has no
    * `continue`, so the update always runs at the end of the body.
    */
  def loopWithUpdate(init: Seq[ParsedStatement], condition: ParsedExpression, body: Seq[ParsedStatement],
      update: Seq[ParsedStatement]): Seq[ParsedStatement] = init :+ While(condition, body ++ update)

  /** A loop over `start, start + step, …` that stops before `stop`, like Python's `range(start, stop, step)`
    * and Java's counting `for`. It becomes the most specific shared loop:
    *
    *  - a [[Repeat]] when `counterObserved` is false and both bounds are whole-number literals, or the
    *    loop counts from 0 by 1 to a computed bound (`range(n)`);
    *  - a [[For]] counting up or down for steps of ±1 (literal bounds that describe no pass are an empty repeat);
    *  - otherwise the counter's initialisation and a while loop that ends with the step.
    *
    * The caller decides whether the counter is observed: Java counters live only in the loop, while
    * a Python counter remains visible after it.
    */
  def countingLoop(variable: String, start: ParsedExpression, stop: ParsedExpression, step: Int,
      body: Seq[ParsedStatement], counterObserved: Boolean, typeHint: Option[ParsedType] = None): Seq[ParsedStatement] = {
    require(step != 0, "A counting loop needs a nonzero step.")
    val passes = (ParsedExpression.wholeNumber(start), ParsedExpression.wholeNumber(stop)) match {
      case (Some(first), Some(last)) => Some(math.max(0, if step > 0 then (last - first + step - 1) / step else (first - last - step - 1) / -step))
      case _ => None
    }
    passes match {
      case Some(times) if !counterObserved || times == 0 => Seq(Repeat(ParsedExpression.Literal(times.toString), body))
      // `range(n)` with an unobserved counter repeats n times, also when n is computed.
      case None if !counterObserved && step == 1 && ParsedExpression.wholeNumber(start).contains(0) => Seq(Repeat(stop, body))
      case _ if step.abs == 1 => Seq(For(variable, start, ParsedExpression.offset(stop, -step), body, up = step > 0, typeHint))
      case _ =>
        val (comparison, change) = if step > 0 then ("<", "+") else (">", "-")
        loopWithUpdate(Seq(Assign(variable, typeHint, start)), ParsedExpression.Binary(comparison, ParsedExpression.Name(variable), stop), body,
          Seq(Assign(variable, None, ParsedExpression.Binary(change, ParsedExpression.Name(variable), ParsedExpression.Literal(step.abs.toString)))))
    }
  }

  final case class Return(value: Option[ParsedExpression]) extends ParsedStatement

  final case class Evaluate(expression: ParsedExpression) extends ParsedStatement

  final case class Comment(text: String) extends ParsedStatement

  case object Pass extends ParsedStatement

  /** Recognised syntax the shared tree cannot represent (`unparsable = false`) or broken syntax. */
  final case class Unsupported(source: String, reason: String, unparsable: Boolean, origin: Option[SourceSpan] = None,
      role: it.evadid.vm.code.errors.BeSourcePlaceholder.Role = it.evadid.vm.code.errors.BeSourcePlaceholder.Role.Statement) extends ParsedStatement
}

sealed trait ParsedExpression

object ParsedExpression {
  /** Numbers, quoted strings and `True`/`False`, spelled as the shared tree stores them. */
  final case class Literal(raw: String) extends ParsedExpression

  case object NoneValue extends ParsedExpression

  final case class Name(name: String) extends ParsedExpression

  /** Python `self`, Java `this`. */
  case object Self extends ParsedExpression

  /** Operators use the shared symbols: `and`, `or`, `not`, `==`, `//`, `**`, … */
  final case class Unary(operator: String, operand: ParsedExpression) extends ParsedExpression

  final case class Binary(operator: String, left: ParsedExpression, right: ParsedExpression) extends ParsedExpression

  /** A call by (possibly qualified) name: `forward(…)`, `turtle.forward(…)`, `Walker.make()`, `w.walk(…)`. */
  final case class Call(path: Seq[String], arguments: Seq[ParsedExpression]) extends ParsedExpression

  /** A call on a computed receiver, e.g. `self.pen.down()`. */
  final case class MethodCall(receiver: ParsedExpression, name: String, arguments: Seq[ParsedExpression]) extends ParsedExpression

  final case class Member(receiver: ParsedExpression, name: String) extends ParsedExpression

  /** Explicit construction, Java `new Walker(…)`; Python constructs by calling the class. */
  final case class Construct(className: String, arguments: Seq[ParsedExpression]) extends ParsedExpression

  /** Recognised syntax the shared tree cannot represent; `reason` says why, when the front end knows. */
  final case class Unsupported(source: String, origin: Option[SourceSpan] = None, reason: String = "") extends ParsedExpression

  /** A new list of `items`: Python `[a, b]`, Java `List.of(a, b)`, array initializers `{a, b}`. */
  final case class ListOf(items: Seq[ParsedExpression], element: Option[ParsedType] = None) extends ParsedExpression

  /** A new list of `length` copies of `value`: Python `[v] * n`; Java `new int[n]` (with the type's default) or
    * `Collections.nCopies(n, v)`.
    */
  final case class ListFilled(length: ParsedExpression, value: ParsedExpression, element: Option[ParsedType] = None) extends ParsedExpression

  /** An item of a list, Python and Java arrays `xs[i]`. */
  final case class Index(receiver: ParsedExpression, index: ParsedExpression, origin: Option[SourceSpan] = None) extends ParsedExpression

  /** The value of a whole-number literal, possibly negated. */
  /** `expression` with each name `rename` maps replaced by that expression, in every nested expression. */
  def renamed(expression: ParsedExpression)(rename: PartialFunction[String, ParsedExpression]): ParsedExpression = {
    def go(value: ParsedExpression): ParsedExpression = value match {
      case Name(name) if rename.isDefinedAt(name) => rename(name)
      case Unary(operator, operand) => Unary(operator, go(operand))
      case Binary(operator, left, right) => Binary(operator, go(left), go(right))
      case Call(path, arguments) => Call(path, arguments.map(go))
      case MethodCall(receiver, name, arguments) => MethodCall(go(receiver), name, arguments.map(go))
      case Member(receiver, name) => Member(go(receiver), name)
      case Construct(className, arguments) => Construct(className, arguments.map(go))
      case ListOf(items, element) => ListOf(items.map(go), element)
      case ListFilled(length, item, element) => ListFilled(go(length), go(item), element)
      case Index(receiver, index, origin) => Index(go(receiver), go(index), origin)
      case other => other
    }
    go(expression)
  }

  def wholeNumber(expression: ParsedExpression): Option[Int] = expression match {
    case Literal(raw) => raw.toIntOption
    case Unary("-", operand) => wholeNumber(operand).map(-_)
    case Unary("+", operand) => wholeNumber(operand)
    case _ => None
  }

  /** A whole-number literal, negated as the front ends spell negative numbers. */
  def wholeNumberLiteral(value: Int): ParsedExpression =
    if value < 0 then Unary("-", Literal((-value).toString)) else Literal(value.toString)

  /** `expression + amount`, folding literals and cancelling a trailing `± n` (`n + 1` - 1 is `n`). */
  def offset(expression: ParsedExpression, amount: Int): ParsedExpression = {
    def plus(base: ParsedExpression, value: Int): ParsedExpression =
      if value == 0 then base else if value > 0 then Binary("+", base, Literal(value.toString)) else Binary("-", base, Literal((-value).toString))
    (expression, wholeNumber(expression)) match {
      case (_, Some(value)) => wholeNumberLiteral(value + amount)
      case (Binary("+", base, Literal(raw)), _) if raw.toIntOption.nonEmpty => plus(base, raw.toInt + amount)
      case (Binary("-", base, Literal(raw)), _) if raw.toIntOption.nonEmpty => plus(base, amount - raw.toInt)
      case _ => plus(expression, amount)
    }
  }
}
