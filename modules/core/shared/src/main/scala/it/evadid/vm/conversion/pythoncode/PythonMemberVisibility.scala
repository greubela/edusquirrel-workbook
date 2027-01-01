package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.{Lineage, StructureDefinition, StructureType}
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.neutral.{NeutralProgram, NeutralStatement}
import it.evadid.vm.diagnostics.UnsupportedReason

/** Python spells a class member's visibility in its name: `__name` is private and `_name` protected; dunder names such as
  * `__init__` are names. The neutral program holds the member's visibility ([[BeVisibility]]) beside its name as written, as
  * uses name it with the prefix too; binding drops the prefix ([[plain]]) and [[BeToPython]] writes it again. A class with two attributes or
  * two methods, its own or inherited, that differ in the prefix alone is unsupported.
  */
private[conversion] object PythonMemberVisibility {
  def apply(program: NeutralProgram): NeutralProgram = {
    val statements = program.statements.map {
      case owner: S.ClassDef => withVisibility(owner)
      case other => other
    }
    val classes = statements.collect { case owner: S.ClassDef => owner.name -> owner }.toMap
    NeutralProgram(statements.map {
      case owner: S.ClassDef => spelledAlike(Lineage.of(owner, _.name, _.superclass.flatMap(classes.get).toSeq)).getOrElse(owner)
      case other => other
    })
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

  /** The member's name without the prefix that spells its visibility. */
  def plain(name: String): String = of(name).fold(name)(_._1)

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
