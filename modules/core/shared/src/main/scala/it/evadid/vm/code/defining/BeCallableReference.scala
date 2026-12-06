package it.evadid.vm.code.defining

import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.vm.modules.SystemFunctionality
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import upickle.default.ReadWriter

/** A resolved callable, independent of source spelling, argument values and function bodies. */
final case class BeCallableReference(
    owner: Option[BeEntityName],
    name: BeEntityName,
    parameterTypes: Seq[BeDataType],
    intrinsic: Option[BeIntrinsic]
) derives ReadWriter

object BeCallableReference {
  def of(definition: BeDefineFunction): BeCallableReference = {
    // Print is variadic: argument count and values do not create different library commands.
    val canonical = definition.intrinsic match {
      case Some(intrinsic @ (BeIntrinsic.Print | BeIntrinsic.PrintErr | BeIntrinsic.PrintInline | BeIntrinsic.PrintInlineErr)) => SystemFunctionality.function(intrinsic, 1)
      case _ => definition
    }
    BeCallableReference(canonical.functionTypeInfo.isMethodInClass.map(_.name), canonical.functionTypeInfo.displayName,
      canonical.inputs.map(_.variableType), canonical.intrinsic)
  }

  def turtle(name: String): BeCallableReference = of(TurtleIntrinsics.named(name).flatMap(_.definition)
    .getOrElse(throw IllegalArgumentException(s"Unknown turtle command: $name")))
}
