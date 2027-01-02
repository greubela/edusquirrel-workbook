package it.evadid.vm.code.defining

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.modules.SystemFunctionality
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import upickle.default.{ReadWriter, macroRW}
import upickle.implicits.key

/** What a function is called by and how it is called: its name and class (`kind`), its parameters and its result. A
  * [[BeNamedFunction]] defines it, with its body, if it has one, which stands once in the tree; calls hold only the
  * signature. The environment provides the bodies of a library's functions (`intrinsic`).
  *
  * @param visibility meaningful for methods and constructors; other functions are public
  */
final case class BeFunctionSignature(
    kind: BeFunctionKind,
    inputs: List[BeDefineVariable],
    output: Option[BeDefineVariable] = None,
    intrinsic: Option[BeIntrinsic] = None,
    visibility: BeVisibility = BeVisibility.Public
) {
  def name: BeEntityName = kind.name

  /** The name as the shared tree spells it, an operator's symbol (`+`, `and`). */
  def universalName: String = name.universalInterpretation()

  /** The class whose method or constructor this is. */
  def owner: Option[BeReference.OfClass] = kind.owner

  def isConstructor: Boolean = kind.isInstanceOf[BeFunctionKind.Constructor]

  /** What calling the function gives; a constructor gives nothing, as it sets up an object that is there. */
  def resultType: BeDataType = output.fold(BeDataType.Unit)(_.variableType)

  /** Which function this is. A console output takes any number of values: they make no different functions. */
  def reference: BeReference.OfFunction = {
    val named = intrinsic.filter(SystemFunctionality.intrinsics).fold(this)(SystemFunctionality.function(_, 1))
    BeReference.OfFunction(named.owner, named.name, named.inputs.size, intrinsic)
  }

  /** The function with `body`. */
  def defined(body: BeSequence = BeExpression.pass): BeFunctionWithBody = BeFunctionWithBody(this, body)

  /** The function without a body of its own: a library's or an abstract method. */
  def withoutBody: BeFunctionWithoutBody = BeFunctionWithoutBody(this)
}

object BeFunctionSignature {

  import BeExpression.given

  given ReadWriter[BeFunctionSignature] = macroRW

  /** A function outside classes. */
  def function(name: BeEntityName, inputs: List[BeDefineVariable], output: Option[BeDefineVariable] = None, intrinsic: Option[BeIntrinsic] = None)
  : BeFunctionSignature = BeFunctionSignature(BeFunctionKind.Function(name), inputs, output, intrinsic)
}

/** What kind of function it is, which decides what names it. */
enum BeFunctionKind derives ReadWriter {
  @key("Function") case Function(functionName: BeEntityName)

  /** An operator, written after its first `position` operands (`a + b`: 1, `not a`: 0). */
  @key("Operator") case Operator(symbol: BeEntityName, position: Int)

  /** An instance method, called on an object. */
  @key("Method") case Method(ownerClass: BeReference.OfClass, methodName: BeEntityName)
  @key("StaticMethod") case StaticMethod(ownerClass: BeReference.OfClass, methodName: BeEntityName)
  @key("Constructor") case Constructor(ownerClass: BeReference.OfClass)

  /** The function's name; a constructor goes by its class's. */
  def name: BeEntityName = this match {
    case Function(name) => name
    case Operator(symbol, _) => symbol
    case Method(_, name) => name
    case StaticMethod(_, name) => name
    case Constructor(owner) => owner.name
  }

  def owner: Option[BeReference.OfClass] = this match {
    case Method(owner, _) => Some(owner)
    case StaticMethod(owner, _) => Some(owner)
    case Constructor(owner) => Some(owner)
    case Function(_) | Operator(_, _) => None
  }

  /** Whether a function of this kind runs on an object, its call's receiver. */
  def runsOnObject: Boolean = this match {
    case Method(_, _) | Constructor(_) => true
    case Function(_) | Operator(_, _) | StaticMethod(_, _) => false
  }

  /** This kind under another name; a constructor's is its class's. */
  def named(name: BeEntityName): BeFunctionKind = this match {
    case Function(_) => Function(name)
    case Operator(_, position) => Operator(name, position)
    case Method(owner, _) => Method(owner, name)
    case StaticMethod(owner, _) => StaticMethod(owner, name)
    case Constructor(_) => this
  }
}

object BeFunctionKind {
  /** What makes a value of the built-in class `owner`, named like it (as Python's `list`): no constructor, as it gives a
    * value and sets up no object.
    */
  def maker(owner: BeReference.OfClass): BeFunctionKind = StaticMethod(owner, owner.name)
}
