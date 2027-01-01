package it.evadid.vm.modules

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}
import it.evadid.vm.types.BeDataType.ListType

/** Lists as objects of the built-in class `List`: each construction makes a new list, and the instance methods read
  * and change the list their receiver refers to. Signatures are made per call from the item type (and, for
  * construction from items, their number), so every call is typed without general generics.
  *
  * | Operation | Python | Java (lists and arrays) | Snap |
  * | --- | --- | --- | --- |
  * | [[of]] | `[a, b]` | `new ArrayList<>(List.of(a, b))`, `{a, b}` | `list a b` |
  * | [[filled]] | `[v] * n` | `new ArrayList<>(Collections.nCopies(n, v))`, `new int[n]` | `reshape v to n` |
  * | `get` | `xs[i]` | `xs.get(i)`, `xs[i]` | `item (i + 1) of xs` |
  * | `set` | `xs[i] = v` | `xs.set(i, v)`, `xs[i] = v` | `replace item (i + 1) of xs with v` |
  * | `append` | `xs.append(v)` | `xs.add(v)` | `add v to xs` |
  * | `length` | `len(xs)` | `xs.size()`, `xs.length` | `length of xs` |
  * | `contains` | `x in xs` | `xs.contains(x)` | — |
  * | [[table]] (rows of their own) | `[[v] * m for _ in range(n)]` | `new int[n][m]`, `WorkbookLists.table(n, m, v)` | `reshape v to n m` |
  * | [[from]] (a list or set's items) | `list(xs)` | `new ArrayList<>(xs)` | — |
  * | `slice` (a new list) | `xs[a:b]` | `new ArrayList<>(xs.subList(a, b))` | `list slice xs a b` (own block) |
  * | `remove_at` | `xs.pop(i)`; [[Removal]]: `xs.remove(v)`, `xs.pop()` | `xs.remove(i)` | `delete (i + 1) of xs` |
  *
  * Indices count from 0; Snap's positions are translated where Snap is read and written.
  */
object ListFunctionality {
  val className: BeEntityName = BeEntityName.fromLiteral("List")
  private val owner = BeDefineClass(className, Nil, Nil)

  private def variable(name: String, dataType: BeDataType) = BeDefineVariable(BeEntityName.fromLiteral(name), dataType)

  private def constructor(intrinsic: BeIntrinsic, inputs: List[BeDefineVariable], element: BeDataType) =
    BeDefineFunction(inputs, Some(variable("result", ListType(element))), BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), None, Constructor), Some(intrinsic))

  /** The methods called on a list, by intrinsic, with their shared names. */
  private val methodNames: Map[BeIntrinsic, String] = Map(
    BeIntrinsic.ListGet -> "get", BeIntrinsic.ListSet -> "set", BeIntrinsic.ListAppend -> "append", BeIntrinsic.ListLength -> "length",
    BeIntrinsic.ListContains -> "contains", BeIntrinsic.ListIndexOf -> "index_of",
    BeIntrinsic.ListRemoveAt -> "remove_at", BeIntrinsic.ListInsert -> "insert", BeIntrinsic.ListSlice -> "slice")

  val intrinsics: Set[BeIntrinsic] = methodNames.keySet + BeIntrinsic.ListOf + BeIntrinsic.ListFilled + BeIntrinsic.ListTable + BeIntrinsic.ListFrom

  def isListOperation(function: BeDefineFunction): Boolean = function.intrinsic.exists(intrinsics)

  /** The list method of `intrinsic` on lists of `element`. */
  def method(intrinsic: BeIntrinsic, element: BeDataType): BeDefineFunction = {
    val index = variable("index", BeDataType.Int)
    val (inputs, output) = intrinsic match {
      case BeIntrinsic.ListGet => (List(index), Some(element))
      case BeIntrinsic.ListSet => (List(index, variable("value", element)), None)
      case BeIntrinsic.ListAppend => (List(variable("value", element)), None)
      case BeIntrinsic.ListLength => (Nil, Some(BeDataType.Int))
      case BeIntrinsic.ListContains => (List(variable("value", element)), Some(BeDataType.Boolean))
      case BeIntrinsic.ListIndexOf => (List(variable("value", element)), Some(BeDataType.Int))
      case BeIntrinsic.ListRemoveAt => (List(index), Some(element))
      case BeIntrinsic.ListInsert => (List(index, variable("value", element)), None)
      case BeIntrinsic.ListSlice => (List(variable("start", BeDataType.Int), variable("end", BeDataType.Int)), Some(ListType(element)))
      case other => throw IllegalArgumentException(s"$other is not a list method")
    }
    BeDefineFunction(inputs, output.map(variable("result", _)), BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), Some(BeEntityName.fromLiteral(methodNames(intrinsic))), Method), Some(intrinsic))
  }

  /** The item type of a list-typed value; values of unknown type hold any items. */
  def elementOf(list: BeExpression): BeDataType = list.staticInformationExpression.staticType match {
    case ListType(element) => element
    case _ => BeDataType.AnyType
  }

  /** The common type of `items`, or any type when they differ or there are none. Whole-number literals are `int`s, as
    * in Python and Java, so `[1, 2]` is a list of `int`s; with other numbers they make a list of numbers.
    */
  def commonType(items: Seq[BeExpression]): BeDataType = {
    def typeOf(item: BeExpression): BeDataType = item match {
      case _ if BeUseValue.wholeNumber(item).nonEmpty => BeDataType.Int
      case _ => item.staticInformationExpression.staticType
    }

    items.map(typeOf).distinct match {
      case Seq(single) if single != BeDataType.Error => single
      case types if types.nonEmpty && types.forall(Set(BeDataType.Int, BeDataType.Numeric)) => BeDataType.Numeric
      case _ => BeDataType.AnyType
    }
  }

  def of(items: List[BeExpression], element: BeDataType): BeFunctionCall = {
    val definition = constructor(BeIntrinsic.ListOf, items.indices.map(index => variable(s"item$index", element)).toList, element)
    BeFunctionCall(BeCallTarget.Constructor(definition), definition.inputs.zip(items).toMap)
  }

  def filled(length: BeExpression, value: BeExpression, element: BeDataType): BeFunctionCall = {
    val definition = constructor(BeIntrinsic.ListFilled, List(variable("length", BeDataType.Int), variable("value", element)), element)
    BeFunctionCall(BeCallTarget.Constructor(definition), definition.inputs.zip(List(length, value)).toMap)
  }

  /** A new list of `rows` new lists, each with `columns` copies of `value`. Unlike [[filled]] with a list, which holds
    * one list `rows` times, its rows are changed on their own.
    */
  def table(rows: BeExpression, columns: BeExpression, value: BeExpression, element: BeDataType): BeFunctionCall = {
    val definition = constructor(BeIntrinsic.ListTable, List(variable("rows", BeDataType.Int), variable("columns", BeDataType.Int),
      variable("value", element)), ListType(element))
    BeFunctionCall(BeCallTarget.Constructor(definition), definition.inputs.zip(List(rows, columns, value)).toMap)
  }

  /** What may stand in a [[table]]: its text may be computed for every row (Python's comprehension), so only values,
    * variables, calculations and the sizes and items of lists and texts.
    */
  def recomputable(value: BeExpression): Boolean = value.subtree.forall {
    case call: BeFunctionCall => call.isOperator || call.funcDef.intrinsic.exists(Set(BeIntrinsic.ListLength, BeIntrinsic.ListGet, BeIntrinsic.TextLength,
      BeIntrinsic.ToInteger, BeIntrinsic.ToNumber))
    case _ => true
  }

  /** A new list of the items of `collection`, a list or a set; a slice already is a new list (Java's
    * `new ArrayList<>(xs.subList(a, b))`).
    */
  def from(collection: BeExpression): BeFunctionCall = collection match {
    case slice: BeFunctionCall if slice.funcDef.intrinsic.contains(BeIntrinsic.ListSlice) => slice
    case _ => copy(collection)
  }

  private def copy(collection: BeExpression): BeFunctionCall = {
    val source = collection.staticInformationExpression.staticType
    val element = source match {
      case ListType(item) => item
      case BeDataType.SetType(item) => item
      case _ => BeDataType.AnyType
    }
    val definition = constructor(BeIntrinsic.ListFrom, List(variable("items", source)), element)
    BeFunctionCall(BeCallTarget.Constructor(definition), Map(definition.inputs.head -> collection))
  }

  /** `intrinsic` called on `list` with `arguments` (an index first for `get` and `set`). */
  def call(intrinsic: BeIntrinsic, list: BeExpression, arguments: List[BeExpression]): BeFunctionCall = {
    val definition = method(intrinsic, elementOf(list))
    require(arguments.size == definition.inputs.size, s"List ${methodNames(intrinsic)} takes ${definition.inputs.size} arguments")
    BeFunctionCall(BeCallTarget.InstanceMethod(list, definition), definition.inputs.zip(arguments).toMap)
  }

  /** Python's removals without a position, which are the removal at a computed one ([[BeIntrinsic.ListRemoveAt]]):
    * `xs.remove(v)` removes at `index_of(xs, v)` (no item there when `v` is missing, which fails as Python does),
    * `xs.pop()` at `len(xs) - 1`. Unlike Python's `remove`, both yield the removed item. Which method a language writes
    * each with is `ListIntrinsics.removalMethod`, which reading and Python's writer ([[removal]]) share; the other
    * languages write the computed position.
    */
  enum Removal {
    case First(value: BeExpression)
    case Last
  }

  /** Whether `value` is statically a list. */
  def isList(value: BeExpression): Boolean = isListType(value.staticInformationExpression.staticType)

  /** Whether `dataType` is a list type. */
  def isListType(dataType: BeDataType): Boolean = dataType.isInstanceOf[BeDataType.ListType]

  /** The [[Removal.First]] of `value` from `list`: the removal at `index_of(list, value)`, which [[removal]] reads back. */
  def removingFirst(list: BeExpression, value: BeExpression): BeFunctionCall =
    call(BeIntrinsic.ListRemoveAt, list, List(call(BeIntrinsic.ListIndexOf, list, List(value))))

  /** Which [[Removal]] `call` is, when the position it removes at is computed from the same list. */
  def removal(call: BeFunctionCall): Option[Removal] = Option.when(call.funcDef.intrinsic.contains(BeIntrinsic.ListRemoveAt))(
    call.arguments.head).collect {
    case index: BeFunctionCall if index.funcDef.intrinsic.contains(BeIntrinsic.ListIndexOf) && index.target.receiver == call.target.receiver =>
      Removal.First(index.arguments.head)
    case last: BeFunctionCall if last.operatorSymbol.contains("-") &&
      (last.arguments match {
        case Seq(length, BeUseValue(BeDataValueLiteral("1"), _)) => isLengthOfReceiver(length, call)
        case _ => false
      }) => Removal.Last
  }

  /** Whether `expression` is the length of the list `call` is on: what Python leaves out (the end of `xs[a:]`, the
    * position of `xs.pop()`).
    */
  def isLengthOfReceiver(expression: BeExpression, call: BeFunctionCall): Boolean = expression match {
    case length: BeFunctionCall => length.funcDef.intrinsic.contains(BeIntrinsic.ListLength) && length.target.receiver == call.target.receiver
    case _ => false
  }

  /** The value a new item of `element` type starts with, as Java initializes array items; `None` when the type has
    * no shared default.
    */
  def defaultItem(element: BeDataType): Option[String] = element match {
    case BeDataType.Numeric | BeDataType.Int => Some("0")
    case BeDataType.Boolean => Some("False")
    case BeDataType.String => Some("\"\"")
    case _ => None
  }
}
