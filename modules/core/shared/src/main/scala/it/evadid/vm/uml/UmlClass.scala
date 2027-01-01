package it.evadid.vm.uml

import it.evadid.vm.conversion.layer.{GeneratedConstructor, StructurePath}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.naming.BeEntityName

/** A class box. A program class has the path of its definition ([[it.evadid.vm.conversion.layer.StructurePath]]), so
  * what is located by definition (conversion changes) finds its box; in the module its `origin` names it is the owner
  * `sourceKey`. `generated` is its constructor where Python writes it (`@dataclass`).
  */
final case class UmlClass(sourceKey: BeEntityName, name: String, code: String,
    isAbstract: Boolean, attributes: Seq[UmlMember], functions: Seq[UmlMember], origin: UmlClassOrigin,
    isInterface: Boolean = false, path: Option[StructurePath] = None,
    generated: Option[GeneratedConstructor] = None) {
  def key: UmlEntityKey = UmlEntityKey(name, None)

  /** A program class as the module `module` defines it; the box of any other class stays. */
  def definedIn(module: ModuleId): UmlClass = if origin.editable then copy(origin = UmlClassOrigin.Program(Some(module))) else this

  /** This box with its attributes and its functions changed by `change`. */
  def withMembers(change: Seq[UmlMember] => Seq[UmlMember]): UmlClass = copy(attributes = change(attributes), functions = change(functions))

  def members: Seq[UmlMember] = attributes ++ functions

  def entity: UmlSelectedEntity = UmlSelectedEntity(UmlEntityKind.Class, name, code)
}
