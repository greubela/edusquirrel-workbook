package it.evadid.vm.conversion.neutral

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.{BehaviorDifference, StructureDefinition}
import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.vm.conversion.layer.GenericAstElement

/** The language-neutral layer: each language's lowering (Java's [[it.evadid.vm.conversion.javacode.JavaToNeutral]],
  * Python's adapter, Snap's [[it.evadid.vm.conversion.snapcode.SnapToNeutral]]) translates its syntax tree into this model, keeping raw names, raw literals and declared types.
  * Shared patterns ([[NeutralPatterns]]) rewrite it; a single binder
  * ([[it.evadid.vm.conversion.binding.ParsedProgramBuilder]]) then declares every class and function before it builds
  * bodies, so all languages share one set of binding rules.
  */
private[conversion] final case class NeutralProgram(statements: Seq[NeutralStatement]) extends NeutralElement {
  override def children: Seq[GenericAstElement] = statements
}

/** A node of the neutral layer; its tree view ([[GenericAstElement]]) is [[NeutralTree.children]]. */
private[conversion] sealed trait NeutralElement extends GenericAstElement {
  override def children: Seq[GenericAstElement] = NeutralTree.children(this)
}

/** Declared types; the adapters map language spellings onto these: whole numbers (`int`, `long`, Python `int`) to
  * `Integer`, other numbers (`double`, `float`) to `Numeric`, so a round trip keeps a whole-number type whole.
  */
private[conversion] enum NeutralType {
  case AnyValue, Integer, Numeric, Boolean, Text, Date, Unit
  case Named(name: String)
  case Union(options: Seq[NeutralType])
  /** Python `list[T]`, Java `List<T>`, `ArrayList<T>` and arrays `T[]`. */
  case ListOf(element: NeutralType)
  /** Python `set[T]`, Java `Set<T>`, `HashSet<T>`. */
  case SetOf(element: NeutralType)
  /** Python `dict[K, V]`, Java `Map<K, V>`, `HashMap<K, V>`. */
  case DictOf(key: NeutralType, value: NeutralType)
}

private[conversion] enum NeutralCountDirection {
  case Up, Down, Either
}

/** The operations on a value the source knows to be a list, whatever type is known for it (Snap's list blocks). */
private[conversion] enum NeutralListOperation {
  case Get, Set, Append, Length, IndexOf, RemoveAt, Insert
  /** A new list of the items from a start up to an end position, or that part of a text: Python `xs[a:b]` (bounds counted from the end when
    * negative, as indices), Snap's own `list slice` block.
    */
  case Slice
}

/** Operations on a collection whose kind (list, set or dictionary) only the binder knows from the receiver's type. */
private[conversion] enum NeutralCollectionOperation {
  /** Membership: an item of a list or set, a key of a dictionary (Python `x in c`). */
  case Contains
  /** A new list, set or dictionary of a computed collection's items (a dictionary's keys) or entries: Python `list(c)`,
    * `set(c)`, `dict(d)`; Java `new ArrayList<>(c)`, `new HashSet<>(c)`, `new HashMap<>(d)`.
    */
  case ToList, ToSet, ToDict
  /** Python's augmented `a op= b` (`|`, `&`, `-`, `^`; not `-=` of a number), read as `a = a op b` but in place for a set
    * (the receiver `a`, the argument `b`).
    */
  case Update(operator: NeutralOperator)
}

private[conversion] enum NeutralFunctionKind {
  case Function, Method, StaticMethod, Constructor
}

private[conversion] final case class NeutralParameter(name: String, typeHint: Option[NeutralType])

/** A statement; one read from a text has an `origin`, the location of the source statement it was lowered from (each
  * statement a source statement lowers to has it, a nested statement its own), which the binder records for what it
  * builds ([[it.evadid.vm.conversion.binding.SymbolTable.ParsedSources]]). Origins take part in equality, as spans do
  * elsewhere in the layer.
  */
private[conversion] sealed trait NeutralStatement extends NeutralElement

private[conversion] object NeutralStatement {
  /** `statement` located at `location` unless it has an origin already; statements without one (`global`) stay as they are, and so does a while loop, whose origin marks a loop written as such.
    */
  def located(statement: NeutralStatement, location: CodeLocation): NeutralStatement = {
    val at = Some(location)
    statement match {
      case value: Declare if value.origin.isEmpty => value.copy(origin = at)
      case value: Assign if value.origin.isEmpty => value.copy(origin = at)
      case value: AssignMember if value.origin.isEmpty => value.copy(origin = at)
      case value: AssignIndex if value.origin.isEmpty => value.copy(origin = at)
      case value: DeleteIndex if value.origin.isEmpty => value.copy(origin = at)
      case value: If if value.origin.isEmpty => value.copy(origin = at)
      case value: Repeat if value.origin.isEmpty => value.copy(origin = at)
      case value: For if value.origin.isEmpty => value.copy(origin = at)
      case value: ForEach if value.origin.isEmpty => value.copy(origin = at)
      case value: Return if value.origin.isEmpty => value.copy(origin = at)
      case value: Evaluate if value.origin.isEmpty => value.copy(origin = at)
      case value: Throw if value.origin.isEmpty => value.copy(origin = at)
      case value: Try if value.origin.isEmpty => value.copy(origin = at)
      case value: Comment if value.origin.isEmpty => value.copy(origin = at)
      case other => other
    }
  }

  /** Where `statement` was read from, if it was. */
  def originOf(statement: NeutralStatement): Option[CodeLocation] = statement match {
    case value: Declare => value.origin
    case value: Assign => value.origin
    case value: AssignMember => value.origin
    case value: AssignIndex => value.origin
    case value: DeleteIndex => value.origin
    case value: If => value.origin
    case value: While => value.origin
    case value: Repeat => value.origin
    case value: For => value.origin
    case value: ForEach => value.origin
    case value: Return => value.origin
    case value: Evaluate => value.origin
    case value: Throw => value.origin
    case value: Try => value.origin
    case value: FunctionDef => value.origin
    case value: Unsupported => value.origin
    case value: ClassDef => value.origin
    case value: Comment => value.origin
    case _: Global | Pass => None
  }

  /** What the source of a class says about its objects. */
  enum Abstraction {
    /** None can be made: Java's `abstract`, Python's `ABC` among the class's own bases. */
    case Declared
    /** They can be made, so every method has code. */
    case Concrete
    /** Nothing: a Python class deriving from an abstract one is abstract as long as a method has no code. */
    case Unsaid
  }

  /** A class, deriving from the class `superclass` if it has one. `source` is retained so that unsupported classes can be
    * reported with their text; `origin` is the definition's span
    * in a text, where reading knows one (Snap's classes have none).
    */
  final case class ClassDef(name: String, fields: Seq[Field], methods: Seq[FunctionDef], source: String,
      visibility: BeVisibility = BeVisibility.Package, origin: Option[CodeLocation] = None, superclass: Option[String] = None,
      abstraction: Abstraction = Abstraction.Concrete) extends NeutralStatement

  /** A class attribute. A class-level default has `initial`; an instance field assigned in a method
    * keeps that `assigned` value with the method's parameters, which only determine the field type.
    */
  final case class Field(name: String, typeHint: Option[NeutralType], initial: Option[NeutralExpression],
      assigned: Option[(NeutralExpression, Seq[NeutralParameter])] = None, isStatic: Boolean = false,
      visibility: BeVisibility = BeVisibility.Public, origin: Option[CodeLocation] = None)

  /** `visibility` applies to methods and constructors; `marksOverriding` tells that the source says the method overrides one
    * (Java's `@Override`); an `isAbstract` one has no code, and so an empty `body`.
    */
  final case class FunctionDef(name: String, parameters: Seq[NeutralParameter], returnType: Option[NeutralType],
      body: Seq[NeutralStatement], kind: NeutralFunctionKind, origin: Option[CodeLocation] = None,
      visibility: BeVisibility = BeVisibility.Public, marksOverriding: Boolean = false, isAbstract: Boolean = false) extends NeutralStatement

  /** Python `global a, b`: the enclosing function assigns these module variables. */
  final case class Global(names: Seq[String]) extends NeutralStatement

  /** A variable declared in this scope, with its value if it has one; without a type where the source gives none (Snap's
    * untyped variables), which [[it.evadid.vm.conversion.binding.ParsedTypeInference]] then gives it.
    */
  final case class Declare(name: String, typeHint: Option[NeutralType], initial: Option[NeutralExpression] = None, origin: Option[CodeLocation] = None)
    extends NeutralStatement

  final case class Assign(name: String, typeHint: Option[NeutralType], value: NeutralExpression, origin: Option[CodeLocation] = None)
    extends NeutralStatement

  final case class AssignMember(receiver: NeutralExpression, member: String, value: NeutralExpression, origin: Option[CodeLocation] = None)
    extends NeutralStatement

  /** Python `xs[i] = v` and Java `xs[i] = v`: replaces an item of a list (or puts a dictionary's entry); `fromEnd` as for
    * [[NeutralExpression.Index]].
    */
  final case class AssignIndex(receiver: NeutralExpression, index: NeutralExpression, value: NeutralExpression, fromEnd: Boolean = false,
      origin: Option[CodeLocation] = None) extends NeutralStatement

  /** Python `del d[k]`: removes a dictionary's entry; `origin` is where it stands in its source. */
  final case class DeleteIndex(receiver: NeutralExpression, index: NeutralExpression, origin: Option[CodeLocation] = None) extends NeutralStatement

  final case class If(condition: NeutralExpression, thenBody: Seq[NeutralStatement], elseBody: Seq[NeutralStatement],
      origin: Option[CodeLocation] = None) extends NeutralStatement

  /** A while loop; `origin` is where a loop written as `while` stands in its source (a lowered `for` loop has none). */
  final case class While(condition: NeutralExpression, body: Seq[NeutralStatement], origin: Option[CodeLocation] = None) extends NeutralStatement

  /** A counting loop whose counter is not observable; `times` is any numeric expression. `head` is how the source's
    * counting loop was written, where it had one ([[countingLoop]]).
    */
  final case class Repeat(times: NeutralExpression, body: Seq[NeutralStatement], origin: Option[CodeLocation] = None,
      head: Option[NeutralCountingHead] = None) extends NeutralStatement

  /** A counting loop with an inclusive end that counts by one in its `direction`: `Up` and `Down` make no pass when
    * the bounds point the other way, like Python's `range` and Java's counting `for`; `Either` counts towards the end,
    * like Snap's `for`. The loop counts with the variable of that name of its own scope (a Python counter is local to
    * its function unless the function declares it `global`), else with a new one of the `typeHint` (Java's
    * `for (double d = 0; …)`), else with a new `int` one, as Python's `range` counts with whole numbers.
    */
  final case class For(variable: String, start: NeutralExpression, endInclusive: NeutralExpression, body: Seq[NeutralStatement],
      direction: NeutralCountDirection = NeutralCountDirection.Up, typeHint: Option[NeutralType] = None, origin: Option[CodeLocation] = None,
      head: Option[NeutralCountingHead] = None) extends NeutralStatement

  /** A loop that runs `update` after each pass, as Java's general `for` and Python's stepped `range`:
    * the initialisation, then a while loop whose body ends with the update. The shared tree has no
    * `continue`, so the update always runs at the end of the body.
    */
  def loopWithUpdate(init: Seq[NeutralStatement], condition: NeutralExpression, body: Seq[NeutralStatement],
      update: Seq[NeutralStatement]): Seq[NeutralStatement] = init :+ While(condition, body ++ update)

  /** A loop over `start, start + step, …` that stops before `stop`, like Python's `range(start, stop, step)`
    * and Java's counting `for`. It becomes the most specific shared loop:
    *
    *  - a [[Repeat]] when `counterObserved` is false and both bounds are whole-number literals, or the
    *    loop counts from 0 by 1 to a computed bound (`range(n)`);
    *  - a [[For]] counting up or down for steps of ±1 (literal bounds that describe no pass are an empty repeat);
    *  - otherwise the counter's initialisation and a while loop that ends with the step.
    *
    * The caller decides whether the counter is observed: Java counters live only in the loop, while
    * a Python counter remains visible after it. A language whose writer writes a loop's head in one of several forms
    * (Java) gives the `head` as written, which the loop keeps.
    */
  def countingLoop(variable: String, start: NeutralExpression, stop: NeutralExpression, step: Int,
      body: Seq[NeutralStatement], counterObserved: Boolean, typeHint: Option[NeutralType] = None,
      head: Option[NeutralCountingHead] = None): Seq[NeutralStatement] = {
    require(step != 0, "A counting loop needs a nonzero step.")
    val passes = (NeutralExpression.wholeNumber(start), NeutralExpression.wholeNumber(stop)) match {
      case (Some(first), Some(last)) => Some(math.max(0, if step > 0 then (last - first + step - 1) / step else (first - last - step - 1) / -step))
      case _ => None
    }
    passes match {
      case Some(times) if !counterObserved || times == 0 => Seq(Repeat(NeutralExpression.Literal(times.toString), body, head = head))
      // `range(n)` with an unobserved counter repeats n times, also when n is computed.
      case None if !counterObserved && step == 1 && NeutralExpression.wholeNumber(start).contains(0) => Seq(Repeat(stop, body, head = head))
      case _ if step.abs == 1 => Seq(For(variable, start, NeutralExpression.offset(stop, -step), body,
        if step > 0 then NeutralCountDirection.Up else NeutralCountDirection.Down, typeHint, head = head))
      case _ =>
        val (comparison, change) = if step > 0 then (NeutralOperator.Less, NeutralOperator.Plus) else (NeutralOperator.Greater, NeutralOperator.Minus)
        loopWithUpdate(Seq(Assign(variable, typeHint, start)), NeutralExpression.Binary(comparison, NeutralExpression.Name(variable), stop), body,
          Seq(Assign(variable, None, NeutralExpression.Binary(change, NeutralExpression.Name(variable), NeutralExpression.Literal(step.abs.toString)))))
    }
  }

  /** A loop over the items of `collection` (a list or set, or a dictionary's keys, as the binder finds from its type):
    * Python `for x in xs:`, Java `for (T x : xs)`, Snap `for each item in list`. The variable is the one of that name of
    * the loop's scope, else a new one of the items' type. `origin` is where the loop stands in its source.
    */
  final case class ForEach(variable: String, collection: NeutralExpression, body: Seq[NeutralStatement], origin: Option[CodeLocation] = None)
    extends NeutralStatement

  final case class Return(value: Option[NeutralExpression], origin: Option[CodeLocation] = None) extends NeutralStatement

  final case class Evaluate(expression: NeutralExpression, origin: Option[CodeLocation] = None) extends NeutralStatement

  /** Java `throw e;`, Python `raise e`. */
  final case class Throw(error: NeutralExpression, origin: Option[CodeLocation] = None) extends NeutralStatement

  /** Java `try { … } catch (X e) { … }`, Python `try: … except X as e: …`, with its handlers in order. */
  final case class Try(body: Seq[NeutralStatement], handlers: Seq[Handler], origin: Option[CodeLocation] = None) extends NeutralStatement

  /** What runs when an error of the class `caught` is thrown, which `variable` names there. */
  final case class Handler(caught: String, variable: Option[String], body: Seq[NeutralStatement])

  final case class Comment(text: String, origin: Option[CodeLocation] = None) extends NeutralStatement

  case object Pass extends NeutralStatement

  /** Recognised syntax the shared tree cannot represent (`unparsable = false`) or broken syntax. */
  final case class Unsupported(source: String, reason: UnsupportedReason, unparsable: Boolean, origin: Option[CodeLocation] = None,
      definition: Option[StructureDefinition] = None) extends NeutralStatement
}

private[conversion] sealed trait NeutralExpression extends NeutralElement

private[conversion] object NeutralExpression {
  /** Numbers, quoted strings and `True`/`False`, spelled as the shared tree stores them. */
  final case class Literal(raw: String) extends NeutralExpression

  case object NoneValue extends NeutralExpression

  final case class Name(name: String) extends NeutralExpression

  /** Python `self`, Java `this`. */
  case object Self extends NeutralExpression

  /** The current object seen as one of its superclass, as the receiver of a method: Python `super()`, Java `super`. */
  case object Super extends NeutralExpression

  final case class Unary(operator: NeutralOperator, operand: NeutralExpression) extends NeutralExpression

  final case class Binary(operator: NeutralOperator, left: NeutralExpression, right: NeutralExpression) extends NeutralExpression

  /** A call by (possibly qualified) name: `forward(…)`, `turtle.forward(…)`, `Walker.make()`, `w.walk(…)`. */
  final case class Call(path: Seq[String], arguments: Seq[NeutralExpression]) extends NeutralExpression

  /** A call on a computed receiver, e.g. `self.pen.down()`. */
  final case class MethodCall(receiver: NeutralExpression, name: String, arguments: Seq[NeutralExpression]) extends NeutralExpression

  final case class Member(receiver: NeutralExpression, name: String) extends NeutralExpression

  /** The superclass's constructor setting up its part of the current object: Python `super().__init__(…)`, Java `super(…)`. */
  final case class ConstructSuper(arguments: Seq[NeutralExpression]) extends NeutralExpression

  /** Explicit construction, Java `new Walker(…)`; Python constructs by calling the class. */
  final case class Construct(className: String, arguments: Seq[NeutralExpression]) extends NeutralExpression

  /** `value`, which computes otherwise than the source as written, as `difference` says (e.g. Java's whole division by
    * Python's number model, [[it.evadid.vm.conversion.javacode.JavaNumberModel]]); the binder reports it at its statement.
    */
  final case class Differing(value: NeutralExpression, difference: BehaviorDifference) extends NeutralExpression

  /** Recognised syntax the shared tree cannot represent, for `reason`. */
  final case class Unsupported(source: String, origin: Option[CodeLocation] = None,
      reason: UnsupportedReason = UnsupportedReason.NoSharedExpression) extends NeutralExpression

  /** The default value of the type of the variable it starts (`0`, `""`, `False`; [[it.evadid.vm.conversion.binding.TypeEvidence.defaultLiteral]]),
    * resolved by binding once the variable's type is inferred: Snap's starting value of a variable read before it is set.
    */
  case object TypeDefault extends NeutralExpression

  /** A new list of `items`: Python `[a, b]`, Java `List.of(a, b)`, array initializers `{a, b}`. */
  final case class ListOf(items: Seq[NeutralExpression], element: Option[NeutralType] = None) extends NeutralExpression

  /** A new list of `length` copies of `value`: Python `[v] * n`; Java `new int[n]` (with the type's default) or
    * `Collections.nCopies(n, v)`.
    */
  final case class ListFilled(length: NeutralExpression, value: NeutralExpression, element: Option[NeutralType] = None) extends NeutralExpression

  /** A new list of `rows` new lists, each of `columns` copies of `value`: Java `new int[n][m]` (with the type's default),
    * Python `[[v] * m for _ in range(n)]`.
    */
  final case class ListTable(rows: NeutralExpression, columns: NeutralExpression, value: NeutralExpression, element: Option[NeutralType] = None)
    extends NeutralExpression

  /** An item of a list, Python and Java arrays `xs[i]`, or a dictionary's value (Python `d[k]`). With `fromEnd` (Python),
    * a negative whole-number index of a list counts from its end: the binder, which knows the receiver's type, makes
    * `xs[-1]` the item at `len(xs) - 1`, while a dictionary's key stays the key.
    */
  final case class Index(receiver: NeutralExpression, index: NeutralExpression, origin: Option[CodeLocation] = None, fromEnd: Boolean = false)
    extends NeutralExpression

  /** `operation` on `list`, which the source's construct makes a list (Snap's `item … of`); `Get` and `Set` take an
    * index (counted from 0) first. `written` is the operation as written and where, kept where the binder finds that
    * `list` is no list. With `fromEnd` (Python's slices), a negative whole-number bound counts from the end, as for
    * [[Index]].
    */
  final case class ListOperation(operation: NeutralListOperation, list: NeutralExpression, arguments: Seq[NeutralExpression],
      written: Option[(String, CodeLocation)] = None, fromEnd: Boolean = false) extends NeutralExpression

  /** A new set of `items`: Python `{a, b}` and `set()`, Java `new HashSet<>(List.of(a, b))` and `Set.of(a, b)`. */
  final case class SetOf(items: Seq[NeutralExpression], element: Option[NeutralType] = None) extends NeutralExpression

  /** A new dictionary of `entries`: Python `{k: v}` and `dict()`, Java `new HashMap<>(Map.of(k, v))` and `Map.of(k, v)`;
    * `types` are the declared key and value types.
    */
  final case class DictOf(entries: Seq[(NeutralExpression, NeutralExpression)], types: Option[(NeutralType, NeutralType)] = None)
    extends NeutralExpression

  /** `operation` on `collection`, a list, set or dictionary as the binder finds from its type. */
  final case class CollectionOperation(operation: NeutralCollectionOperation, collection: NeutralExpression,
      arguments: Seq[NeutralExpression]) extends NeutralExpression

  /** `expression` with each name `rename` maps replaced by that expression, in every nested expression. */
  def renamed(expression: NeutralExpression)(rename: PartialFunction[String, NeutralExpression]): NeutralExpression = {
    def go(value: NeutralExpression): NeutralExpression = value match {
      case Name(name) if rename.isDefinedAt(name) => rename(name)
      case Unary(operator, operand) => Unary(operator, go(operand))
      case Binary(operator, left, right) => Binary(operator, go(left), go(right))
      case Call(path, arguments) => Call(path, arguments.map(go))
      case MethodCall(receiver, name, arguments) => MethodCall(go(receiver), name, arguments.map(go))
      case Member(receiver, name) => Member(go(receiver), name)
      case Construct(className, arguments) => Construct(className, arguments.map(go))
      case ConstructSuper(arguments) => ConstructSuper(arguments.map(go))
      case ListOf(items, element) => ListOf(items.map(go), element)
      case ListFilled(length, item, element) => ListFilled(go(length), go(item), element)
      case ListTable(rows, columns, item, element) => ListTable(go(rows), go(columns), go(item), element)
      case value: Index => value.copy(receiver = go(value.receiver), index = go(value.index))
      case value: ListOperation => value.copy(list = go(value.list), arguments = value.arguments.map(go))
      case SetOf(items, element) => SetOf(items.map(go), element)
      case DictOf(entries, types) => DictOf(entries.map((key, value) => (go(key), go(value))), types)
      case CollectionOperation(operation, collection, arguments) => CollectionOperation(operation, go(collection), arguments.map(go))
      case other => other
    }

    go(expression)
  }

  /** The names of the current object in a call's path: Python's `self`, Java's `this`. */
  val selfNames: Set[String] = Set("self", "this")

  /** What the names of `path` read, each but the first a member of the one before; `self` names the current object. */
  def read(path: Seq[String], self: Set[String] = selfNames): NeutralExpression =
    path.tail.foldLeft[NeutralExpression](if self(path.head) then Self else Name(path.head))(Member(_, _))

  /** The value of a whole-number literal, possibly negated. */
  def wholeNumber(expression: NeutralExpression): Option[Int] = expression match {
    case Literal(raw) => raw.toIntOption
    case Unary(NeutralOperator.Minus, operand) => wholeNumber(operand).map(-_)
    case Unary(NeutralOperator.Plus, operand) => wholeNumber(operand)
    case _ => None
  }

  /** A whole-number literal, negated as the front ends spell negative numbers. */
  def wholeNumberLiteral(value: Int): NeutralExpression =
    if value < 0 then Unary(NeutralOperator.Minus, Literal((-value).toString)) else Literal(value.toString)

  /** `expression + amount`, folding literals and cancelling a trailing `± n` (`n + 1` - 1 is `n`). */
  def offset(expression: NeutralExpression, amount: Int): NeutralExpression = {
    def plus(base: NeutralExpression, value: Int): NeutralExpression =
      if value == 0 then base else if value > 0 then Binary(NeutralOperator.Plus, base, Literal(value.toString)) else Binary(NeutralOperator.Minus, base, Literal((-value).toString))

    (expression, wholeNumber(expression)) match {
      case (_, Some(value)) => wholeNumberLiteral(value + amount)
      case (Binary(NeutralOperator.Plus, base, Literal(raw)), _) if raw.toIntOption.nonEmpty => plus(base, raw.toInt + amount)
      case (Binary(NeutralOperator.Minus, base, Literal(raw)), _) if raw.toIntOption.nonEmpty => plus(base, amount - raw.toInt)
      case _ => plus(expression, amount)
    }
  }
}

/** How a counting loop's head is written in its source: whether its bound is one step past the last value (`i < n`)
  * rather than the last value (`i <= n - 1`), its step and whether it counts from 0. The shared tree keeps only the
  * values counted; a language whose writer writes a head in one of several forms reports a head it writes otherwise
  * (Java and Arduino C: [[it.evadid.vm.conversion.cfamily.CountingLoops.writtenOtherwise]]).
  */
private[conversion] final case class NeutralCountingHead(exclusive: Boolean, step: Int, fromZero: Boolean)

/** The operators with a shared meaning, by the symbols the shared tree's operator definitions use. Source operators
  * outside this set (Python's `@`, Java's `>>>`, …) have no shared form: their front ends read them as
  * unsupported.
  */
private[conversion] enum NeutralOperator(val symbol: String) {
  case And extends NeutralOperator("and")
  case Or extends NeutralOperator("or")
  case Not extends NeutralOperator("not")
  case Equal extends NeutralOperator("==")
  case NotEqual extends NeutralOperator("!=")
  case Is extends NeutralOperator("is")
  case IsNot extends NeutralOperator("is not")
  case Less extends NeutralOperator("<")
  case LessEqual extends NeutralOperator("<=")
  case Greater extends NeutralOperator(">")
  case GreaterEqual extends NeutralOperator(">=")
  /** Addition, and the unary plus. */
  case Plus extends NeutralOperator("+")
  /** Subtraction, and the unary minus. */
  case Minus extends NeutralOperator("-")
  case Times extends NeutralOperator("*")
  case Divide extends NeutralOperator("/")
  case FloorDivide extends NeutralOperator("//")
  /** Python's remainder, whose sign follows the divisor. */
  case Remainder extends NeutralOperator("%")
  /** The remainder whose sign follows the dividend (Java's `%`, Python's `math.fmod`). */
  case Fmod extends NeutralOperator("fmod")
  case Power extends NeutralOperator("**")
  case BitAnd extends NeutralOperator("&")
  case BitOr extends NeutralOperator("|")
  case BitXor extends NeutralOperator("^")
  case ShiftLeft extends NeutralOperator("<<")
  case ShiftRight extends NeutralOperator(">>")
  case Complement extends NeutralOperator("~")
}

private[conversion] object NeutralOperator {
  def bySymbol(symbol: String): Option[NeutralOperator] = values.find(_.symbol == symbol)
}
