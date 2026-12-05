package it.evadid.core.datastructures.uml

/** A class box. A program class has the path of its definition ([[it.evadid.vm.conversion.layer.StructurePath]]), so
  * what is located by definition (conversion changes) finds its box, and the module defining it (`module`), in which
  * it is the owner `sourceKey`.
  */
final case class UmlClass(sourceKey: it.evadid.vm.naming.BeEntityName, name: String, code: String,
    isAbstract: Boolean, attributes: Seq[UmlMember], functions: Seq[UmlMember], origin: UmlClassOrigin,
    isInterface: Boolean = false, path: Option[it.evadid.vm.conversion.layer.StructurePath] = None,
    module: Option[it.evadid.vm.conversion.project.ModuleId] = None) {
  def key: UmlEntityKey = UmlEntityKey(name, None)
  def members: Seq[UmlMember] = attributes ++ functions
  def entity: UmlSelectedEntity = UmlSelectedEntity(UmlEntityKind.Class, name, code)
}
