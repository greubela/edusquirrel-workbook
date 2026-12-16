package it.evadid.core.datastructures.uml

import it.evadid.vm.conversion.layer.StructurePath

/** One attribute or function of a class box. An `implied` member is used by the program but defined nowhere; a program
  * member has the path of its definition.
  */
final case class UmlMember(key: UmlEntityKey, label: String, visibility: UmlVisibility, isStatic: Boolean, isAbstract: Boolean, code: String,
    implied: Boolean = false, path: Option[StructurePath] = None) {
  def kind: UmlEntityKind = key.member.fold(UmlEntityKind.Attribute)(_.kind)

  def name: String = key.member.fold("")(_.name)

  def entity: UmlSelectedEntity = UmlSelectedEntity(kind, name, code)
}
