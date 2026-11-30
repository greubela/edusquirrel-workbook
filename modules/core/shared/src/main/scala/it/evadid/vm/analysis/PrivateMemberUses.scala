package it.evadid.vm.analysis

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeVisibility}
import it.evadid.vm.code.usage.{BeAssignMember, BeCallTarget, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess}
import it.evadid.vm.editing.BeProgramEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** Uses of private class members outside their class: attribute reads and writes, method and constructor calls. Programs
  * run without checking visibility ([[BeVisibility]]); these uses are warned about, alike in every language.
  */
object PrivateMemberUses {
  /** The private members used outside their class, by owner and member ([[BeProgramStructure.memberKey]] parts, each
    * in its language-independent interpretation). Each language's syntax tree places their uses.
    */
  def of(expression: BeExpression): Set[(String, String)] = {
    def ownerOf(receiver: BeExpression): Option[BeEntityName] = receiver match {
      case BeCurrentInstance(owner) => Some(owner)
      case BeClassReference(owner) => Some(owner)
      case other => scala.util.Try(other.staticInformationExpression.staticType).toOption.collect { case BeDataType.ClassType(owner) => owner }
    }
    def outside(owner: BeEntityName, inside: Option[BeEntityName]) = !inside.exists(_.universalInterpretation() == owner.universalInterpretation())
    def visit(node: BeExpression, inside: Option[BeEntityName]): Seq[(String, String)] = {
      val context = node match {
        case owner: BeDefineClass => Some(owner.name)
        case _ => inside
      }
      val use = node match {
        case BeMemberAccess(receiver, member) if member.visibility == BeVisibility.Private =>
          ownerOf(receiver).filter(outside(_, context)).map(_ -> member.name)
        case BeAssignMember(receiver, member, _) if member.visibility == BeVisibility.Private =>
          ownerOf(receiver).filter(outside(_, context)).map(_ -> member.name)
        case call: BeFunctionCall if call.funcDef.visibility == BeVisibility.Private && !call.target.isInstanceOf[BeCallTarget.Function] =>
          call.funcDef.functionTypeInfo.isMethodInClass.map(_.name).filter(outside(_, context))
            .map(owner => owner -> call.funcDef.functionTypeInfo.isNamed.getOrElse(owner))
        case _ => None
      }
      use.map((owner, member) => owner.universalInterpretation() -> member.universalInterpretation()).toSeq ++
        BeProgramEditing.children(node).flatMap((_, child) => visit(child, context))
    }
    visit(expression, None).toSet
  }
}
