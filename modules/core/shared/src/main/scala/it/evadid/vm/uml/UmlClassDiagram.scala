package it.evadid.vm.uml

import it.evadid.vm.code.defining.{BeDependency, SharedFunction}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.naming.BeEntityName

/** Language-independent class diagram. Source fragments keep selections useful even when a language's
  * executable VM subset cannot represent a member yet; parsing belongs to language-specific builders.
  */
final case class UmlClassDiagram(classes: Seq[UmlClass], relations: Seq[UmlRelation] = Nil) {
  def entity(key: UmlEntityKey): Option[UmlSelectedEntity] =
    classOf(key).flatMap(umlClass =>
      key.member.fold(Some(umlClass.entity))(member => umlClass.members.find(_.key.member.contains(member)).map(_.entity)))

  private def classOf(key: UmlEntityKey): Option[UmlClass] = classes.find(_.name == key.className)

  /** The program's own classes, which the editors can open. */
  def editable: UmlClassDiagram = copy(classes = classes.filter(_.origin.editable))

  /** The boxes of this diagram of libraries that a program shows: those of the libraries it is given (`available`), used
    * or not, and those with a member it uses, such as the built-ins' helper classes.
    */
  def ofProgram(available: Set[BeDependency], used: Set[SharedFunction]): UmlClassDiagram =
    copy(classes = classes.filter(box => box.origin.ofLibraries.exists(available) || box.members.exists(_.isUsed(used))))

  /** This diagram followed by the classes of `other` whose names it does not define. */
  def including(other: UmlClassDiagram): UmlClassDiagram =
    UmlClassDiagram(classes ++ other.classes.filterNot(external => classes.exists(_.name == external.name)),
      (relations ++ other.relations).distinct)

  /** The innermost program class or member whose definition holds the definition at `path`: the entry a change located
    * there belongs to.
    */
  def entityOf(path: StructurePath): Option[UmlEntityKey] =
    editable.classes.flatMap(umlClass => umlClass.path.map(_ -> umlClass.key) ++
        umlClass.members.filterNot(_.implied).flatMap(member => member.path.map(_ -> member.key)))
      .filter((at, _) => path.startsWith(at)).maxByOption(_._1.definitions.size).map(_._2)

  /** The definition path of the entry `key`: its class's, or its member's. */
  def pathOf(key: UmlEntityKey): Option[StructurePath] = classOf(key).flatMap(umlClass =>
    key.member.fold(umlClass.path)(member => umlClass.members.find(_.key.member.contains(member)).flatMap(_.path)))

  /** The structured-state entry of the class of `key`. */
  def sourceKey(key: UmlEntityKey): Option[BeEntityName] = classOf(key).map(_.sourceKey)

  /** The module defining the program class of `key`. */
  def moduleOf(key: UmlEntityKey): Option[ModuleId] = classOf(key).flatMap(_.origin.definingModule)

  /** The entry of the class stored under `sourceKey`, or of its function declared by `functionCode`. */
  def key(sourceKey: BeEntityName, functionCode: Option[String] = None): Option[UmlEntityKey] =
    classes.find(_.sourceKey == sourceKey).flatMap(umlClass => functionCode.fold(Some(umlClass.key))(code =>
      umlClass.functions.find(_.code.trim == code.trim).map(_.key)))
}
