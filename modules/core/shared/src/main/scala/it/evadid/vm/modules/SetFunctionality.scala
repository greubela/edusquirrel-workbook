package it.evadid.vm.modules

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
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
  *
  * The first spelling is the one printed.
  */
object SetFunctionality {
  val className: BeEntityName = BeEntityName.fromLiteral("Set")
  private val owner = BeDefineClass(className, Nil, Nil)

  private def variable(name: String, dataType: BeDataType) = BeDefineVariable(BeEntityName.fromLiteral(name), dataType)

  /** The methods called on a set, by intrinsic, with their shared names. */
  private val methodNames: Map[BeIntrinsic, String] = Map(
    BeIntrinsic.SetAdd -> "add", BeIntrinsic.SetRemove -> "remove", BeIntrinsic.SetContains -> "contains", BeIntrinsic.SetSize -> "size")

  val intrinsics: Set[BeIntrinsic] = methodNames.keySet + BeIntrinsic.SetOf + BeIntrinsic.SetFrom

  def isSetOperation(function: BeDefineFunction): Boolean = function.intrinsic.exists(intrinsics)

  /** The set method of `intrinsic` on sets of `element`. */
  def method(intrinsic: BeIntrinsic, element: BeDataType): BeDefineFunction = {
    val item = variable("value", element)
    val (inputs, output) = intrinsic match {
      case BeIntrinsic.SetAdd | BeIntrinsic.SetRemove => (List(item), None)
      case BeIntrinsic.SetContains => (List(item), Some(BeDataType.Boolean))
      case BeIntrinsic.SetSize => (Nil, Some(BeDataType.Int))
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

  /** `intrinsic` called on `set` with `arguments`. */
  def call(intrinsic: BeIntrinsic, set: BeExpression, arguments: List[BeExpression]): BeFunctionCall = {
    val definition = method(intrinsic, elementOf(set))
    require(arguments.size == definition.inputs.size, s"Set ${methodNames(intrinsic)} takes ${definition.inputs.size} arguments")
    BeFunctionCall(BeCallTarget.InstanceMethod(set, definition), definition.inputs.zip(arguments).toMap)
  }
}
