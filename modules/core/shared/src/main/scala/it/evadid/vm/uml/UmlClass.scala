package it.evadid.vm.uml

import it.evadid.vm.conversion.layer.{GeneratedConstructor, StructurePath}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.naming.BeEntityName

/** A class box. A program class has the path of its definition ([[it.evadid.vm.conversion.layer.StructurePath]]), so
  * what is located by definition (conversion changes) finds its box, and the module defining it (`module`), in which
  * it is the owner `sourceKey`. `generated` is its constructor where Python writes it (`@dataclass`).
  */
final case class UmlClass(sourceKey: BeEntityName, name: String, code: String,
    isAbstract: Boolean, attributes: Seq[UmlMember], functions: Seq[UmlMember], origin: UmlClassOrigin,
    isInterface: Boolean = false, path: Option[StructurePath] = None,
    module: Option[ModuleId] = None, generated: Option[GeneratedConstructor] = None) {
  def key: UmlEntityKey = UmlEntityKey(name, None)

  def members: Seq[UmlMember] = attributes ++ functions

  def entity: UmlSelectedEntity = UmlSelectedEntity(UmlEntityKind.Class, name, code)
}
