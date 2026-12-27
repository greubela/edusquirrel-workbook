package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.conversion.layer.{Children, FunctionDeclaration, Scopes}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.types.BeDataType

/** Arduino C's [[Scopes]]: within a function its parameters and the locals declared before the place in the blocks
  * around it, else the sketch's globals; their types lowered as reading lowers them ([[ArduinoTypeLowering]]).
  */
private[conversion] object ArduinoScopes extends Scopes[ArduinoAstElement[Parsed]] {
  private val children = Children[ArduinoAstElement[Parsed]]

  override def locals(source: String, tree: ArduinoAstElement[Parsed], offset: Int): Vector[(String, Option[NeutralType])] = {
    def holds(node: ArduinoAstElement[Parsed]) = node.span.start < offset && offset <= node.span.end

    def typed(variable: ArduinoVariableDeclaration[Parsed]) = variable.name -> Some(ArduinoTypeLowering.lowered(variable.arduinoType))

    // The declarations before the place in the statements around it, and in the one holding it.
    def declared(nodes: Seq[ArduinoAstElement[Parsed]]): Vector[(String, Option[NeutralType])] = nodes.toVector.flatMap {
      case variable: ArduinoVariableDeclaration[Parsed] if variable.span.end <= offset => Vector(typed(variable))
      case group: ArduinoVariableDeclarations if group.span.end <= offset => group.declarations.map(typed)
      case node if holds(node) => declared(children.children(node))
      case _ => Vector.empty
    }

    val top = children.children(tree)
    top.collectFirst { case function: ArduinoFunctionDef[Parsed] if holds(function) => function } match {
      case Some(function) => function.parameters.map(typed) ++ function.body.toVector.flatMap(body => declared(body.statements))
      case None => top.toVector.flatMap {
        case variable: ArduinoVariableDeclaration[Parsed] => Vector(typed(variable))
        case group: ArduinoVariableDeclarations => group.declarations.map(typed)
        case _ => Vector.empty
      }
    }
  }

  override def receiver(method: FunctionDeclaration): Option[String] = None

  override val implicitMembers: Boolean = false

  override def typeName(dataType: BeDataType): String = dataType.formatTypeForDisplay.getInLanguage(AppLanguage.ArduinoC)

  override def parameter(variable: BeDefineVariable): String = s"${typeName(variable.variableType)} ${variable.name.spelling()}"
}
