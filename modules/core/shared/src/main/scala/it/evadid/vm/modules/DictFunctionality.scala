package it.evadid.vm.modules

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.vm.types.BeDataType.{DictType, ListType}

/** Dictionaries (maps) as objects of the built-in class `Dict`, like lists ([[ListFunctionality]]): each construction
  * makes a new dictionary, and the instance methods read and change the dictionary their receiver refers to. Entries
  * keep their insertion order; only numbers and text can be keys. Snap has no dictionaries.
  *
  * | Operation | Python | Java |
  * | --- | --- | --- |
  * | [[of]] | `{k: v}`, `{}`, `dict()` | `new LinkedHashMap<>(Map.of(k, v))`, `new LinkedHashMap<>()`, `Map.of(k, v)`, `Map.ofEntries(Map.entry(k, v))` |
  * | `get` (a missing key stops the run) | `d[k]` | `d.get(k)` |
  * | `getOrDefault` | `d.get(k, v)` | `d.getOrDefault(k, v)` |
  * | `put` | `d[k] = v` | `d.put(k, v)` |
  * | `containsKey` | `k in d` | `d.containsKey(k)` |
  * | `remove` (a missing key is ignored) | `d.pop(k, None)`, `d.pop(k)` | `d.remove(k)` |
  * | `size` | `len(d)` | `d.size()` |
  * | `keys`, `values` (new lists) | `list(d.keys())`, `list(d.values())` | `new ArrayList<>(d.keySet())`, `new ArrayList<>(d.values())` |
  * | [[from]] (a copy) | `dict(d)` | `new LinkedHashMap<>(d)` |
  *
  * The first spelling is the one printed; Java prints more than ten entries with `Map.ofEntries`.
  */
object DictFunctionality {
  val className: BeEntityName = BeEntityName.fromLiteral("Dict")
  private val owner = BeDefineClass(className, Nil, Nil)

  private def variable(name: String, dataType: BeDataType) = BeDefineVariable(BeEntityName.fromLiteral(name), dataType)

  /** The methods called on a dictionary, by intrinsic, with their shared names. */
  private val methodNames: Map[BeIntrinsic, String] = Map(
    BeIntrinsic.DictGet -> "get", BeIntrinsic.DictGetOrDefault -> "getOrDefault", BeIntrinsic.DictPut -> "put",
    BeIntrinsic.DictContainsKey -> "containsKey", BeIntrinsic.DictRemove -> "remove", BeIntrinsic.DictSize -> "size",
    BeIntrinsic.DictKeys -> "keys", BeIntrinsic.DictValues -> "values")

  val intrinsics: Set[BeIntrinsic] = methodNames.keySet + BeIntrinsic.DictOf + BeIntrinsic.DictFrom

  def isDictOperation(function: BeDefineFunction): Boolean = function.intrinsic.exists(intrinsics)

  /** The dictionary method of `intrinsic` on dictionaries from `key` to `value` types. */
  def method(intrinsic: BeIntrinsic, key: BeDataType, value: BeDataType): BeDefineFunction = {
    val keyInput = variable("key", key)
    val valueInput = variable("value", value)
    val (inputs, output) = intrinsic match {
      case BeIntrinsic.DictGet => (List(keyInput), Some(value))
      case BeIntrinsic.DictGetOrDefault => (List(keyInput, valueInput), Some(value))
      case BeIntrinsic.DictPut => (List(keyInput, valueInput), None)
      case BeIntrinsic.DictContainsKey => (List(keyInput), Some(BeDataType.Boolean))
      case BeIntrinsic.DictRemove => (List(keyInput), None)
      case BeIntrinsic.DictSize => (Nil, Some(BeDataType.Int))
      case BeIntrinsic.DictKeys => (Nil, Some(ListType(key)))
      case BeIntrinsic.DictValues => (Nil, Some(ListType(value)))
      case other => throw IllegalArgumentException(s"$other is not a dictionary method")
    }
    BeDefineFunction(inputs, output.map(variable("result", _)), BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), Some(BeEntityName.fromLiteral(methodNames(intrinsic))), Method), Some(intrinsic))
  }

  /** The key and value types of a dictionary-typed value; values of unknown type map any keys to any values. */
  def typesOf(dict: BeExpression): (BeDataType, BeDataType) = dict.staticInformationExpression.staticType match {
    case DictType(key, value) => (key, value)
    case _ => (BeDataType.AnyType, BeDataType.AnyType)
  }

  /** A new dictionary of `entries`; its inputs alternate keys and values (`key0`, `value0`, `key1`, …). */
  def of(entries: List[(BeExpression, BeExpression)], key: BeDataType, value: BeDataType): BeFunctionCall = {
    val inputs = entries.indices.toList.flatMap(index => List(variable(s"key$index", key), variable(s"value$index", value)))
    val definition = BeDefineFunction(inputs, Some(variable("result", DictType(key, value))), BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), None, Constructor), Some(BeIntrinsic.DictOf))
    BeFunctionCall(BeCallTarget.Constructor(definition), inputs.zip(entries.flatMap((k, v) => List(k, v))).toMap)
  }

  /** A new dictionary of the entries of `dict`. */
  def from(dict: BeExpression): BeFunctionCall = {
    val (key, value) = typesOf(dict)
    val definition = BeDefineFunction(List(variable("entries", DictType(key, value))), Some(variable("result", DictType(key, value))),
      BeExpression.pass, BeFunctionTypeInfo(Some(owner), None, Constructor), Some(BeIntrinsic.DictFrom))
    BeFunctionCall(BeCallTarget.Constructor(definition), Map(definition.inputs.head -> dict))
  }

  /** The entries of an [[of]] call, in order. */
  def entries(call: BeFunctionCall): List[(BeExpression, BeExpression)] =
    call.arguments.grouped(2).collect { case List(key, value) => (key, value) }.toList

  /** `intrinsic` called on `dict` with `arguments` (the key first). */
  def call(intrinsic: BeIntrinsic, dict: BeExpression, arguments: List[BeExpression]): BeFunctionCall = {
    val (key, value) = typesOf(dict)
    val definition = method(intrinsic, key, value)
    require(arguments.size == definition.inputs.size, s"Dict ${methodNames(intrinsic)} takes ${definition.inputs.size} arguments")
    BeFunctionCall(BeCallTarget.InstanceMethod(dict, definition), definition.inputs.zip(arguments).toMap)
  }
}
