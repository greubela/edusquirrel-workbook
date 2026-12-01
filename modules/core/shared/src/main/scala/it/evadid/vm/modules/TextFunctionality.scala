package it.evadid.vm.modules

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Method}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** Texts as objects of the built-in class `String`, whose methods each language spells its own way. The `Text`
  * dependency ([[it.evadid.vm.conversion.dependencies.KnownDependencies.text]]) provides them.
  *
  * | Operation | Python | Java | Snap |
  * | --- | --- | --- | --- |
  * | `length` | `len(t)` | `t.length()` | `length of text t` |
  * | `letter` | `t[i]` | `String.valueOf(t.charAt(i))` | `letter (i + 1) of t` |
  * | `upperCase` | `t.upper()` | `t.toUpperCase()` | `upper case of text t` |
  * | `lowerCase` | `t.lower()` | `t.toLowerCase()` | `lower case of text t` |
  * | `trim` | `t.strip()` | `t.trim()` | `trim t` (a block the project defines) |
  * | `contains` | `part in t` | `t.contains(part)` | `t contains part` (a block the project defines) |
  * | `split` | `t.split(sep)` | `WorkbookText.split(t, sep)` (a class the program defines) | `split t by sep` |
  *
  * Indices count from 0; Snap's positions are translated where Snap is read and written.
  */
object TextFunctionality {
  val className: BeEntityName = BeEntityName.fromLiteral("String")
  private val owner = BeDefineClass(className, Nil, Nil)

  private def variable(name: String, dataType: BeDataType) = BeDefineVariable(BeEntityName.fromLiteral(name), dataType)

  /** The methods, by intrinsic: their shared names, inputs and result. */
  private val signatures: Map[BeIntrinsic, (String, List[BeDefineVariable], BeDataType)] = Map(
    BeIntrinsic.TextLength -> ("length", Nil, BeDataType.Int),
    BeIntrinsic.TextLetter -> ("letter", List(variable("index", BeDataType.Int)), BeDataType.String),
    BeIntrinsic.TextUpperCase -> ("upperCase", Nil, BeDataType.String),
    BeIntrinsic.TextLowerCase -> ("lowerCase", Nil, BeDataType.String),
    BeIntrinsic.TextTrim -> ("trim", Nil, BeDataType.String),
    BeIntrinsic.TextContains -> ("contains", List(variable("part", BeDataType.String)), BeDataType.Boolean),
    BeIntrinsic.TextSplit -> ("split", List(variable("separator", BeDataType.String)), BeDataType.ListType(BeDataType.String)))

  val intrinsics: Set[BeIntrinsic] = signatures.keySet

  def isTextOperation(function: BeDefineFunction): Boolean = function.intrinsic.exists(intrinsics)

  def method(intrinsic: BeIntrinsic): BeDefineFunction = {
    val (name, inputs, result) = signatures(intrinsic)
    BeDefineFunction(inputs, Some(variable("result", result)), BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), Some(BeEntityName.fromLiteral(name)), Method), Some(intrinsic))
  }

  /** The class the `Text` dependency provides, with every method. */
  val library: BeDefineClass = owner.copy(methods = signatures.keys.toList.sortBy(signatures(_)._1).map(method))

  /** `intrinsic` called on `text` with `arguments`. */
  def call(intrinsic: BeIntrinsic, text: BeExpression, arguments: List[BeExpression]): BeFunctionCall = {
    val definition = method(intrinsic)
    require(arguments.size == definition.inputs.size, s"Text ${signatures(intrinsic)._1} takes ${definition.inputs.size} arguments")
    BeFunctionCall(BeCallTarget.InstanceMethod(text, definition), definition.inputs.zip(arguments).toMap)
  }

  /** The text method a language calls `name` with `arity` arguments, if it has one. */
  def ofMethod(language: String, name: String, arity: Int): Option[BeIntrinsic] = (language, name, arity) match {
    case ("Java", "length", 0) => Some(BeIntrinsic.TextLength)
    case ("Java", "charAt", 1) => Some(BeIntrinsic.TextLetter)
    case ("Java", "toUpperCase", 0) | ("Python", "upper", 0) => Some(BeIntrinsic.TextUpperCase)
    case ("Java", "toLowerCase", 0) | ("Python", "lower", 0) => Some(BeIntrinsic.TextLowerCase)
    case ("Java", "trim" | "strip", 0) | ("Python", "strip", 0) => Some(BeIntrinsic.TextTrim)
    case ("Java", "contains", 1) => Some(BeIntrinsic.TextContains)
    // Java's own `split` takes a pattern and drops trailing empty pieces; the shared split is `WorkbookText.split`.
    case ("Java", "splitText", 1) | ("Python", "split", 1) => Some(BeIntrinsic.TextSplit)
    case _ => None
  }

  def isText(value: BeExpression): Boolean = value.staticInformationExpression.staticType == BeDataType.String
}
