package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.{FunctionDeclaration, Scopes}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.neutral.NeutralType

/** Java's [[Scopes]]: locals as [[JavaLocals]] finds them, types read by the grammar's type rule and lowered as reading
  * lowers them, generic classes as their class ([[JavaTypeLowering.erased]]).
  */
private[conversion] object JavaScopes extends Scopes[JavaAstElement[Parsed]] {
  override def locals(source: String, tree: JavaAstElement[Parsed], offset: Int): Vector[(String, Option[NeutralType])] = tree match {
    case unit: JavaCompilationUnit[Parsed] => JavaLocals.inScope(unit, offset).map(local => local.name -> local.javaType.map(JavaTypeLowering.erased))
    case _ => Vector.empty
  }

  override def typeOf(written: String): Option[NeutralType] = JavaProgramParser.typeOf(written).map(JavaTypeLowering.erased)

  override def receiver(method: FunctionDeclaration): Option[String] = Option.when(!method.modifiers.isStatic)("this")

  override val implicitMembers: Boolean = true

  override def parameter(name: String, typeName: String): String = s"$typeName $name"
}
