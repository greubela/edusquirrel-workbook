package it.evadid.vm.code.defining

import upickle.default.ReadWriter

/** Who may use a class member: every language reads and writes it ([[BeDefineFunction.visibility]],
  * [[BeDefineVariable.visibility]]). Java spells it with modifiers (no modifier is [[Package]]), Python with name
  * prefixes (`__name` private, `_name` protected); Snap keeps them in its project's scene header. Writing a language that
  * cannot show a visibility warns that it is lost ([[it.evadid.vm.conversion.pythoncode.PythonWritingPatterns]]).
  * Visibility is not enforced when a program runs; using a private member outside its class is warned about.
  */
enum BeVisibility derives ReadWriter {
  @upickle.implicits.key("Public")
  case Public
  @upickle.implicits.key("Protected")
  case Protected
  @upickle.implicits.key("Package")
  case Package
  @upickle.implicits.key("Private")
  case Private
}

object BeVisibility {
  /** A class's key in Snap's meta information: its name, independent of a language's spelling. */
  def classKey(owner: it.evadid.vm.naming.BeEntityName): String = owner.universalInterpretation()

  /** A class member's key in Snap's meta information: class and member name; a constructor goes by its class's name. */
  def memberKey(owner: it.evadid.vm.naming.BeEntityName, member: it.evadid.vm.naming.BeEntityName): String =
    s"${owner.universalInterpretation()}.${member.universalInterpretation()}"

  /** Every class's visibility in `expression`, by [[classKey]]. */
  def ofClasses(expression: it.evadid.vm.code.abstractions.BeExpression): Map[String, BeVisibility] =
    expression.subtree.collect { case owner: BeDefineClass => classKey(owner.name) -> owner.visibility }.toMap

  /** Every class member's visibility in `expression`, by [[memberKey]]: attributes, static attributes, methods and
    * constructors.
    */
  def ofMembers(expression: it.evadid.vm.code.abstractions.BeExpression): Map[String, BeVisibility] =
    expression.subtree.collect { case owner: BeDefineClass => owner }.toSeq.flatMap { owner =>
      (owner.attributes ++ owner.staticAttributes).map(attribute => memberKey(owner.name, attribute.name) -> attribute.visibility) ++
        owner.methods.map(method => memberKey(owner.name, method.functionTypeInfo.isNamed.getOrElse(owner.name)) -> method.visibility)
    }.toMap

  /** The visibilities `kept` (by [[classKey]] and [[memberKey]]) for a class (by its name and no member) or a member (by
    * class and member name) as a source spells them, for [[it.evadid.vm.conversion.neutral.NeutralTree.withVisibility]].
    */
  def lookup(kept: Map[String, BeVisibility]): PartialFunction[(String, Option[String]), BeVisibility] =
    Function.unlift { (owner: String, member: Option[String]) =>
      val ownerName = it.evadid.vm.naming.BeEntityName.fromCodeString(owner)
      kept.get(member.fold(classKey(ownerName))(name => memberKey(ownerName, it.evadid.vm.naming.BeEntityName.fromCodeString(name))))
    }
}
