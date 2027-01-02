package it.evadid.vm.code.defining

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.naming.BeEntityName
import upickle.default.ReadWriter
import upickle.implicits.key

/** Who may use a class member: every language reads and writes it ([[BeFunctionSignature.visibility]],
  * [[BeAttributeSignature.visibility]]). Java spells it with modifiers (no modifier is [[Package]]), Python with name
  * prefixes (`__name` private, `_name` protected); Snap keeps them in its project's scene header. Writing a language that
  * cannot show a visibility warns that it is lost ([[it.evadid.vm.conversion.pythoncode.PythonWritingPatterns]]).
  * Visibility is not enforced when a program runs; using a private member outside its class is an error of the program as read
  * ([[it.evadid.vm.conversion.layer.Lineage.mayUse]]).
  */
enum BeVisibility derives ReadWriter {
  @key("Public")
  case Public
  @key("Protected")
  case Protected
  @key("Package")
  case Package
  @key("Private")
  case Private
}

object BeVisibility {
  /** A class's key in Snap's meta information: its name, independent of a language's spelling. */
  def classKey(owner: BeEntityName): String = owner.universalInterpretation()

  /** A class member's key in Snap's meta information: class and member name; a constructor goes by its class's name. */
  def memberKey(owner: BeEntityName, member: BeEntityName): String =
    s"${owner.universalInterpretation()}.${member.universalInterpretation()}"

  /** Every class's visibility in `expression`, by [[classKey]]. */
  def ofClasses(expression: BeExpression): Map[String, BeVisibility] =
    expression.subtree.collect { case owner: BeDefineClass => classKey(owner.name) -> owner.visibility }.toMap

  /** Every class member's visibility in `expression`, by [[memberKey]]: attributes, static attributes, methods and
    * constructors.
    */
  def ofMembers(expression: BeExpression): Map[String, BeVisibility] =
    expression.subtree.collect { case owner: BeDefineClass => owner }.toSeq.flatMap { owner =>
      owner.allAttributes.map(attribute => memberKey(owner.name, attribute.signature.name) -> attribute.signature.visibility) ++
        owner.functions.map(function => memberKey(owner.name, function.signature.name) -> function.signature.visibility)
    }.toMap

  /** The visibilities `kept` (by [[classKey]] and [[memberKey]]) for a class (by its name and no member) or a member (by
    * class and member name) as a source spells them, for [[it.evadid.vm.conversion.neutral.NeutralTree.withVisibility]].
    */
  def lookup(kept: Map[String, BeVisibility]): PartialFunction[(String, Option[String]), BeVisibility] =
    Function.unlift { (owner: String, member: Option[String]) =>
      val ownerName = BeEntityName.fromCodeString(owner)
      kept.get(member.fold(classKey(ownerName))(name => memberKey(ownerName, BeEntityName.fromCodeString(name))))
    }
}
