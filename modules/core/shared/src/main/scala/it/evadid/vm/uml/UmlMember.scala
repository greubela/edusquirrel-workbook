package it.evadid.vm.uml

import it.evadid.vm.code.defining.SharedFunction
import it.evadid.vm.conversion.layer.{ParameterDeclaration, StructurePath}

/** One attribute or function of a class box. An `implied` member is used by the program but defined nowhere; a program
  * member has the path of its definition; a program function has the `parameters` a call of it passes (without Python's
  * `self` and `cls`) and `returnsValue`; `isProperty` marks one that is read like an attribute, not called. A library's member has the shared `functions` that calls of it mean.
  */
final case class UmlMember(key: UmlEntityKey, label: String, visibility: UmlVisibility, isStatic: Boolean, isAbstract: Boolean, code: String,
    implied: Boolean = false, path: Option[StructurePath] = None, parameters: Vector[ParameterDeclaration] = Vector.empty,
    returnsValue: Boolean = false, isProperty: Boolean = false, functions: Set[SharedFunction] = Set.empty) {
  def kind: UmlEntityKind = key.member.fold(UmlEntityKind.Attribute)(_.kind)

  def name: String = key.member.fold("")(_.name)

  /** Whether a program calling `used` uses this library member. */
  def isUsed(used: Set[SharedFunction]): Boolean = functions.exists(used)

  def entity: UmlSelectedEntity = UmlSelectedEntity(kind, name, code)
}
