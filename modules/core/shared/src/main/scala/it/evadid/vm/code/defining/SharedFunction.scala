package it.evadid.vm.code.defining

import upickle.default.ReadWriter
import upickle.implicits.key

/** What a call means, whatever a language calls it: one operation of a library, a built-in, or an operator. Calls of the
  * program's own functions mean none. Everything else about an operation is found by it
  * ([[it.evadid.vm.conversion.intrinsics.SharedOperation]]), and a program's calls are.
  */
enum SharedFunction derives ReadWriter {
  @key("BuiltIn") case BuiltIn(intrinsic: BeIntrinsic)
  /** The operation `name` of a library whose operations share one intrinsic ([[BeIntrinsic.namesOperations]]). */
  @key("Operation") case Operation(library: BeIntrinsic, name: String)
  @key("Operator") case Operator(symbol: String)
}

object SharedFunction {
  /** The function `intrinsic` named `name` is; the name matters only where operations share the intrinsic. */
  def apply(intrinsic: BeIntrinsic, name: String): SharedFunction =
    if intrinsic.namesOperations then Operation(intrinsic, name) else BuiltIn(intrinsic)

  /** What a call of `signature` means. */
  def of(signature: BeFunctionSignature): Option[SharedFunction] = signature.kind match {
    case BeFunctionKind.Operator(_, _) => Some(Operator(signature.universalName))
    case _ => signature.intrinsic.map(apply(_, signature.universalName))
  }
}
