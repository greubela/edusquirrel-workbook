package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.LanguageSelection
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.conversion.layer.{FunctionDeclaration, Scopes}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.types.BeDataType

/** Scala's [[Scopes]]: locals as [[ScalaLocals]] finds them, their types lowered as reading lowers them. */
private[conversion] object ScalaScopes extends Scopes[ScalaAstElement[Parsed]] {
  override def locals(source: String, tree: ScalaAstElement[Parsed], offset: Int): Vector[(String, Option[NeutralType])] = tree match {
    case unit: ScalaUnit[Parsed] => ScalaLocals.inScope(unit, offset).map(local => local.name -> local.scalaType.map(ScalaTypeLowering.erased))
    case _ => Vector.empty
  }

  override def receiver(method: FunctionDeclaration): Option[String] = Option.when(!method.modifiers.isStatic)("this")

  override val implicitMembers: Boolean = true

  /** The writer's spellings ([[ScalaNames]]); the shared tree's names in the default human language. */
  private val names = ScalaNames(LanguageSelection.defaultHuman)

  override def typeName(dataType: BeDataType): String = names.typeName(dataType)

  override def parameter(variable: BeDefineVariable): String = names.typed(variable)
}
