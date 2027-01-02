package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeAttributeSignature, BeDefineAttribute, BeDefineClass, BeDefineFunction, BeFunctionSignature, BeReference, BeVisibility}
import it.evadid.vm.code.usage.{BeAssignMember, BeFunctionCall, BeMemberAccess}
import it.evadid.vm.conversion.ClassHierarchy
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.naming.BeEntityName

/** The visibilities a language without packages in its programs (Python, Scala) cannot show as the shared tree has them,
  * changed to what reading the written text gives.
  */
private[conversion] object VisibilityPatterns {
  /** How the language spells a class's and a member's name. */
  final case class Names(className: BeEntityName => String, memberName: BeEntityName => String)

  /** A package-private member is written without a mark, so it becomes public. */
  final class PackageMembersPublic(language: ProgrammingLanguage, prefix: String, names: HumanLanguage => Names) extends WritingRewrite {
    override val id = s"$prefix-package-members-public"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val spelled = names(humanLanguage)
      WritingPattern.Rewritten(withVisibilities(expression)(member = (member, visibility) =>
        if visibility == BeVisibility.Package then BeVisibility.Public else visibility, owner = identity), classes(expression).flatMap { owner =>
        val className = spelled.className(owner.name)
        val members = owner.allAttributes.map(_.signature).filter(_.visibility == BeVisibility.Package)
          .map(attribute => s"$className.${spelled.memberName(attribute.name)}") ++
          owner.functions.map(_.signature).filter(_.visibility == BeVisibility.Package).map(function =>
            if function.isConstructor then s"$className()" else s"$className.${spelled.memberName(function.name)}()")
        members.map(member => Messages("PackageMemberPublic", Messages.code(language.name), Messages.code(member)))
      })
    }
  }

  /** A class other than package-private (Java's `public class`) becomes package-private, as a class without a mark is read. */
  final class ClassVisibilityDropped(language: ProgrammingLanguage, prefix: String, names: HumanLanguage => Names) extends WritingRewrite {
    override val id = s"$prefix-class-visibility-dropped"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten =
      WritingPattern.Rewritten(withVisibilities(expression)(member = (_, visibility) => visibility, owner = _ => BeVisibility.Package),
        classes(expression).filter(_.visibility != BeVisibility.Package).map(owner => Messages("ClassVisibilityDropped", Messages.code(language.name),
          Messages.code(owner.visibility.toString.toLowerCase), Messages.code(names(humanLanguage).className(owner.name)))))
  }

  /** A protected member the program uses outside its class and the classes deriving from it, which Java and Python allow,
    * becomes public.
    */
  final class ProtectedMembersPublic(language: ProgrammingLanguage, prefix: String, names: HumanLanguage => Names) extends WritingRewrite {
    override val id = s"$prefix-protected-members-public"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val hierarchy = ClassHierarchy.of(expression)

      def usedOutside(node: BeExpression, within: Option[BeReference.OfClass]): Vector[Member] = {
        val used = node match {
          case access: BeMemberAccess if access.attribute.visibility == BeVisibility.Protected => Some(Member(access.attribute.owner, access.attribute.name, isAttribute = true))
          case assignment: BeAssignMember if assignment.attribute.visibility == BeVisibility.Protected =>
            Some(Member(assignment.attribute.owner, assignment.attribute.name, isAttribute = true))
          case call: BeFunctionCall if call.signature.visibility == BeVisibility.Protected && !call.callsSuperConstructor =>
            call.signature.owner.map(Member(_, call.signature.name, isAttribute = false))
          case _ => None
        }
        val inside = node match {
          case owner: BeDefineClass => Some(owner.reference)
          case _ => within
        }
        used.filterNot(member => within.exists(hierarchy.isSubclass(_, member.owner))).toVector ++ node.children.flatMap(usedOutside(_, inside))
      }

      val found = usedOutside(expression, None).distinct
      val spelled = names(humanLanguage)
      WritingPattern.Rewritten(if found.isEmpty then expression else withVisibilities(expression)(member = (member, visibility) =>
        if found.exists(used => used.name == member.name && used.isAttribute == member.isAttribute &&
          (hierarchy.isSubclass(member.owner, used.owner) || hierarchy.isSubclass(used.owner, member.owner))) then BeVisibility.Public else visibility, owner = identity), found.map(member =>
        Messages("ProtectedMemberPublic", Messages.code(language.name),
          Messages.code(s"${spelled.className(member.owner.name)}.${spelled.memberName(member.name)}${if member.isAttribute then "" else "()"}"))))
    }
  }

  /** A class's member by its name: an attribute, or its methods of that name. */
  private final case class Member(owner: BeReference.OfClass, name: BeEntityName, isAttribute: Boolean)

  /** `expression` with each member's visibility as `member` gives it and each class's as `owner` gives it, where members
    * and classes are defined, called, read and assigned; `expression` itself when nothing changes.
    */
  private def withVisibilities(expression: BeExpression)(member: (Member, BeVisibility) => BeVisibility, owner: BeVisibility => BeVisibility): BeExpression = {
    def function(signature: BeFunctionSignature) = signature.owner.fold(signature)(owner =>
      signature.copy(visibility = member(Member(owner, signature.name, isAttribute = false), signature.visibility)))

    def attribute(signature: BeAttributeSignature) = signature.copy(visibility = member(Member(signature.owner, signature.name, isAttribute = true), signature.visibility))

    def rewritten(node: BeExpression): BeExpression = BeExpression.withChildren(node)(rewritten) match {
      case definition: BeDefineClass => definition.copy(visibility = owner(definition.visibility))
      case definition: BeDefineFunction => definition.copy(signature = function(definition.signature))
      case definition: BeDefineAttribute => definition.copy(signature = attribute(definition.signature))
      case call: BeFunctionCall => call.copy(signature = function(call.signature))
      case access: BeMemberAccess => access.copy(attribute = attribute(access.attribute))
      case assignment: BeAssignMember => assignment.copy(attribute = attribute(assignment.attribute))
      case other => other
    }

    val changed = rewritten(expression)
    if changed == expression then expression else changed
  }

  private def classes(expression: BeExpression): Vector[BeDefineClass] =
    expression.subtree.collect { case owner: BeDefineClass => owner }.toVector.distinctBy(_.name.universalInterpretation())
}
