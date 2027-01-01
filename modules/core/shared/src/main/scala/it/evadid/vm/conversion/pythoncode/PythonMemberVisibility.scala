package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.{Lineage, StructureDefinition, StructureType}
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.neutral.{NeutralProgram, NeutralStatement, NeutralTree}
import it.evadid.vm.diagnostics.UnsupportedReason

/** Python spells a class member's visibility in its name: `__name` is private and `_name` protected; dunder names such as
  * `__init__` are names. The neutral program holds the member's name without the prefix and the visibility
  * ([[BeVisibility]]); [[BeToPython]] writes the prefix again. Other names stay as written. A class with two attributes or
  * two methods, its own or inherited, that differ in the prefix alone is unsupported.
  */
private[conversion] object PythonMemberVisibility {
  def apply(program: NeutralProgram): NeutralProgram = {
    val classes = program.statements.collect { case owner: S.ClassDef => owner.name -> withVisibility(owner) }.toMap
    val statements = program.statements.map {
      case owner: S.ClassDef => spelledAlike(Lineage.of(classes(owner.name), _.name, _.superclass.flatMap(classes.get).toSeq)).getOrElse(classes(owner.name))
      case other => other
    }
    val prefixed = classes.values.flatMap(owner => owner.fields.map(_.name) ++ owner.methods.map(_.name)).filter(of(_).nonEmpty).toSet
    if prefixed.isEmpty then program
    else NeutralTree.renamed(NeutralProgram(statements))(identity, Some(name => if prefixed(name) then plain(name) else name))
  }

  private def withVisibility(owner: S.ClassDef): S.ClassDef = owner.copy(
    fields = owner.fields.map(field => of(field.name).fold(field)((_, visibility) => field.copy(visibility = visibility))),
    methods = owner.methods.map(method => of(method.name).fold(method)((_, visibility) => method.copy(visibility = visibility))))

  /** The first class of `lineage` as unsupported source where one of its attributes or methods differs from another one it
    * has, its own or an inherited one, in the prefix alone.
    */
  private def spelledAlike(lineage: Vector[S.ClassDef]): Option[NeutralStatement] = {
    def alike[M](own: S.ClassDef => Seq[M], name: M => String, visibility: M => BeVisibility): Option[(String, String)] = {
      val members = Lineage.members(lineage, own, visibility).map(name)
      lineage.headOption.toSeq.flatMap(own).map(name).flatMap(added =>
        members.find(other => other != added && plain(other) == plain(added)).map(other =>
          if other.length < added.length then other -> added else added -> other)).headOption
    }

    for {
      owner <- lineage.headOption
      (first, second) <- alike(_.fields, _.name, _.visibility).orElse(alike(_.methods, _.name, _.visibility))
    } yield S.Unsupported(owner.source, UnsupportedReason.MembersSpelledAlike(owner.name, first, second), unparsable = false, owner.origin,
      Some(StructureDefinition(StructureType.Class, owner.name)))
  }

  private def plain(name: String): String = of(name).fold(name)(_._1)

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
