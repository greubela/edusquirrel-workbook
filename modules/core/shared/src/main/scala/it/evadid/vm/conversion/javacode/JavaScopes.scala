package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.LanguageSelection
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.conversion.layer.{FunctionDeclaration, Scopes}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.types.BeDataType

/** Java's [[Scopes]]: locals as [[JavaLocals]] finds them, their types lowered as reading lowers them, generic classes as
  * their class ([[JavaTypeLowering.erased]]).
  */
private[conversion] object JavaScopes extends Scopes[JavaAstElement[Parsed]] {
  override def locals(source: String, tree: JavaAstElement[Parsed], offset: Int): Vector[(String, Option[NeutralType])] = tree match {
    case unit: JavaCompilationUnit[Parsed] => JavaLocals.inScope(unit, offset).map(local => local.name -> local.javaType.map(JavaTypeLowering.erased))
    case _ => Vector.empty
  }

  override def receiver(method: FunctionDeclaration): Option[String] = Option.when(!method.modifiers.isStatic)("this")

  override val implicitMembers: Boolean = true

  /** The writer's spellings ([[JavaNames]]); the shared tree's names in the default human language. */
  private val names = JavaNames(LanguageSelection.defaultHuman)

  override def typeName(dataType: BeDataType): String = names.typeName(dataType)

  override def parameter(variable: BeDefineVariable): String = names.typed(variable)
}
