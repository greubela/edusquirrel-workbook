package it.evadid.vm.modules

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeUseValueReference}
import it.evadid.vm.types.BeDataType.SetType

/** Sets as objects of the built-in class `Set`, like lists ([[ListFunctionality]]): each construction makes a new set,
  * and the instance methods read and change the set their receiver refers to. Sets keep their items in insertion
  * order; only numbers and text can be items. Snap has no sets.
  *
  * | Operation | Python | Java |
  * | --- | --- | --- |
  * | [[of]] | `{a, b}`, `set()`, `set([a, b])` | `new LinkedHashSet<>(List.of(a, b))`, `new LinkedHashSet<>()`, `Set.of(a, b)` |
  * | `add` | `s.add(x)` | `s.add(x)` |
  * | `remove` (a missing item is ignored) | `s.discard(x)`, `s.remove(x)` | `s.remove(x)` |
  * | `contains` | `x in s` | `s.contains(x)` |
  * | `size` | `len(s)` | `s.size()` |
  * | [[from]] (a list or set's items) | `set(xs)` | `new LinkedHashSet<>(xs)` |
  * | `union`, `intersection`, `difference` (new sets) | `c = a \| b`, `c = a & b`, `c = a - b`, `a.union(b)`, … | `c = new LinkedHashSet<>(a); c.addAll(b);`, … `retainAll`, … `removeAll` |
  * | `addAll`, `retainAll`, `removeAll` (a list's or set's items) | `a.update(b)`, `a.intersection_update(b)`, `a.difference_update(b)`, `a \|= b`, `a &= b`, `a -= b` | `a.addAll(b)`, `a.retainAll(b)`, `a.removeAll(b)` |
  * | `containsAll` | `a >= b`, `a.issuperset(b)`, `b <= a`, `b.issubset(a)` | `a.containsAll(b)` |
  *
  * The first spelling is the one printed. Java has no expression for a new set of two sets' items, so the set algebra
  * is only the whole value of an assignment to a variable ([[placed]]), which Java writes as a copy and the in-place
  * operation on it; the reader joins those two statements again.
  */
object SetFunctionality {
  val className: BeEntityName = BeEntityName.fromLiteral("Set")
  private val owner = BeDefineClass(className, Nil, Nil)

  private def variable(name: String, dataType: BeDataType) = BeDefineVariable(BeEntityName.fromLiteral(name), dataType)

  /** The methods called on a set, by intrinsic, with their shared names. */
  private val methodNames: Map[BeIntrinsic, String] = Map(
    BeIntrinsic.SetAdd -> "add", BeIntrinsic.SetRemove -> "remove", BeIntrinsic.SetContains -> "contains", BeIntrinsic.SetSize -> "size",
    BeIntrinsic.SetUnion -> "union", BeIntrinsic.SetIntersection -> "intersection", BeIntrinsic.SetDifference -> "difference",
    BeIntrinsic.SetAddAll -> "addAll", BeIntrinsic.SetRetainAll -> "retainAll", BeIntrinsic.SetRemoveAll -> "removeAll",
    BeIntrinsic.SetContainsAll -> "containsAll")

  /** The set algebra, each with the operation that changes a copy of the receiver into its result. */
  val algebra: Map[BeIntrinsic, BeIntrinsic] = Map(BeIntrinsic.SetUnion -> BeIntrinsic.SetAddAll,
    BeIntrinsic.SetIntersection -> BeIntrinsic.SetRetainAll, BeIntrinsic.SetDifference -> BeIntrinsic.SetRemoveAll)

  /** Operations whose argument is the items of a list or set. */
  private val withItems: Set[BeIntrinsic] = Set(BeIntrinsic.SetAddAll, BeIntrinsic.SetRetainAll, BeIntrinsic.SetRemoveAll, BeIntrinsic.SetContainsAll)

  val intrinsics: Set[BeIntrinsic] = methodNames.keySet + BeIntrinsic.SetOf + BeIntrinsic.SetFrom

  def isSetOperation(function: BeDefineFunction): Boolean = function.intrinsic.exists(intrinsics)

  /** The set method of `intrinsic` on sets of `element`. */
  def method(intrinsic: BeIntrinsic, element: BeDataType): BeDefineFunction = {
    val item = variable("value", element)
    val (inputs, output) = intrinsic match {
      case BeIntrinsic.SetAdd | BeIntrinsic.SetRemove => (List(item), None)
      case BeIntrinsic.SetContains => (List(item), Some(BeDataType.Boolean))
      case BeIntrinsic.SetSize => (Nil, Some(BeDataType.Int))
      case operation if algebra.contains(operation) => (List(variable("other", SetType(element))), Some(SetType(element)))
      case BeIntrinsic.SetContainsAll => (List(variable("items", BeDataType.AnyType)), Some(BeDataType.Boolean))
      case operation if withItems(operation) => (List(variable("items", BeDataType.AnyType)), None)
      case other => throw IllegalArgumentException(s"$other is not a set method")
    }
    BeDefineFunction(inputs, output.map(variable("result", _)), BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), Some(BeEntityName.fromLiteral(methodNames(intrinsic))), Method), Some(intrinsic))
  }

  /** The item type of a set-typed value; values of unknown type hold any items. */
  def elementOf(set: BeExpression): BeDataType = set.staticInformationExpression.staticType match {
    case SetType(element) => element
    case _ => BeDataType.AnyType
  }

  def of(items: List[BeExpression], element: BeDataType): BeFunctionCall = {
    val definition = BeDefineFunction(items.indices.map(index => variable(s"item$index", element)).toList,
      Some(variable("result", SetType(element))), BeExpression.pass, BeFunctionTypeInfo(Some(owner), None, Constructor), Some(BeIntrinsic.SetOf))
    BeFunctionCall(BeCallTarget.Constructor(definition), definition.inputs.zip(items).toMap)
  }

  /** A new set of the items of `collection`, a list or a set. */
  def from(collection: BeExpression): BeFunctionCall = {
    val source = collection.staticInformationExpression.staticType
    val element = source match {
      case SetType(item) => item
      case BeDataType.ListType(item) => item
      case _ => BeDataType.AnyType
    }
    val definition = BeDefineFunction(List(variable("items", source)), Some(variable("result", SetType(element))), BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), None, Constructor), Some(BeIntrinsic.SetFrom))
    BeFunctionCall(BeCallTarget.Constructor(definition), Map(definition.inputs.head -> collection))
  }

  def isAlgebra(expression: BeExpression): Boolean = expression match {
    case call: BeFunctionCall => call.funcDef.intrinsic.exists(algebra.contains)
    case _ => false
  }

  private def isSet(value: BeExpression) = value.staticInformationExpression.staticType.isInstanceOf[SetType]

  /** `intrinsic` called on `set` with `arguments`, or why their types do not fit: the set algebra takes a set, the
    * operations with items a list or set.
    */
  def bound(intrinsic: BeIntrinsic, set: BeExpression, arguments: List[BeExpression]): Either[String, BeFunctionCall] = arguments match {
    case List(other) if algebra.contains(intrinsic) && !isSet(other) => Left(s"Set ${methodNames(intrinsic)} takes another set.")
    case List(other) if withItems(intrinsic) && !(isSet(other) || other.staticInformationExpression.staticType.isInstanceOf[BeDataType.ListType]) =>
      Left(s"Set ${methodNames(intrinsic)} takes the items of a list or set.")
    case _ => Right(call(intrinsic, set, arguments))
  }

  /** Whether the set `subset` is contained in the set `superset` (Python `subset <= superset`, `subset.issubset(superset)`),
    * as `superset`'s `containsAll`, which evaluates `superset` first: only for values without effects.
    */
  def contained(subset: BeExpression, superset: BeExpression): Either[String, BeFunctionCall] =
    if !isSet(subset) || !isSet(superset) then Left("Only a set can be a subset of a set.")
    else if !effectFree(subset) || !effectFree(superset) then
      Left("A subset test is read as the other set's containsAll, which evaluates the sets in the other order: compare variables or literals, or write superset >= subset.")
    else Right(call(BeIntrinsic.SetContainsAll, superset, List(subset)))

  /** Whether `value` reads values without calling functions other than building lists and sets. */
  def effectFree(value: BeExpression): Boolean = value.subtree.forall {
    case call: BeFunctionCall => call.isOperator || call.funcDef.intrinsic.exists(Set(BeIntrinsic.SetOf, BeIntrinsic.SetFrom, BeIntrinsic.ListOf, BeIntrinsic.ListFrom))
    case _ => true
  }

  /** Whether `value`, assigned to `target`, is set algebra Java can write as a copy of the receiver and the in-place
    * operation on `target`: its operands hold no set algebra, and the other set, read after `target` is assigned,
    * neither reads `target` nor calls functions.
    */
  def placed(target: BeDefineVariable, value: BeExpression): Boolean = value match {
    case call: BeFunctionCall if isAlgebra(call) =>
      val other = call.arguments.head
      !(call.target.receiver.toSeq :+ other).exists(_.subtree.exists(isAlgebra)) && effectFree(other) && !other.subtree.exists {
        case BeUseValue(BeUseValueReference(variable), _) => variable.name == target.name
        case _ => false
      }
    case _ => false
  }

  /** Why set algebra elsewhere has no shared form. */
  val unplacedReason: String = "Java has no expression for a set union, intersection or difference: assign it to a variable of its own " +
    "(c = a | b) that the other set does not read or change."

  val symmetricDifferenceReason: String = "Java's sets have no symmetric difference: compute a - b and b - a into variables and join them with |."

  /** `intrinsic` called on `set` with `arguments`. */
  def call(intrinsic: BeIntrinsic, set: BeExpression, arguments: List[BeExpression]): BeFunctionCall = {
    val definition = method(intrinsic, elementOf(set))
    require(arguments.size == definition.inputs.size, s"Set ${methodNames(intrinsic)} takes ${definition.inputs.size} arguments")
    BeFunctionCall(BeCallTarget.InstanceMethod(set, definition), definition.inputs.zip(arguments).toMap)
  }
}
