package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.neutral.{NeutralProgram, NeutralStatement, NeutralTree}

/** Python spells a class member's visibility in its name: `__name` is private and `_name` protected; dunder names such as
  * `__init__` are names. The neutral program holds the member's name without the prefix and the visibility
  * ([[BeVisibility]]); [[BeToPython]] writes the prefix again. Other names stay as written.
  */
private[conversion] object PythonMemberVisibility {
  def apply(program: NeutralProgram): NeutralProgram = {
    val classes = program.statements.collect { case owner: NeutralStatement.ClassDef => owner }
    val prefixed = classes.flatMap(owner => owner.fields.map(_.name) ++ owner.methods.map(_.name)).filter(of(_).nonEmpty).toSet
    if prefixed.isEmpty then program
    else {
      val visibilities = classes.flatMap(owner => (owner.fields.map(_.name) ++ owner.methods.map(_.name)).flatMap(name =>
        of(name).map((plain, visibility) => (owner.name, plain) -> visibility))).toMap
      val renamed = NeutralTree.renamed(program)(identity, Some(name => if prefixed(name) then of(name).get._1 else name))
      NeutralTree.withVisibility(renamed) { case (owner, Some(member)) if visibilities.contains(owner -> member) => visibilities(owner -> member) }
    }
  }

  /** The name without its prefix and the visibility it spells, for a prefixed name. */
  def of(name: String): Option[(String, BeVisibility)] =
    if name.startsWith("__") && !name.endsWith("__") && name.length > 2 then Some(name.drop(2) -> BeVisibility.Private)
    else if name.startsWith("_") && !name.startsWith("__") && name.length > 1 then Some(name.drop(1) -> BeVisibility.Protected)
    else None

  /** The member's name as Python spells it with `visibility`. */
  def spelled(name: String, visibility: BeVisibility): String = visibility match {
    case BeVisibility.Private => "__" + name
    case BeVisibility.Protected => "_" + name
    case _ => name
  }
}
