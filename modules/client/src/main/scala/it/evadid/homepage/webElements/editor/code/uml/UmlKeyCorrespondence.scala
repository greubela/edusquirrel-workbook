package it.evadid.homepage.webElements.editor.code.uml

import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.vm.structure.BeUmlDiagram

/** Matches entries of a program's expression-based class diagram ([[BeUmlDiagram]]), which editors show, with those of a
  * language's own diagram, by which its class and function editors navigate. Classes and members match by name, kind
  * and occurrence; the expression's program box (module code and `main`) is the language's `programClass`, such as
  * Python's module or Java's class declaring `main`. An entry whose member has no match maps to its class.
  */
final case class UmlKeyCorrespondence(programClass: Option[String]) {
  /** The entry of `key`'s member in the first of `classNames` that has it (same kind and name, the same occurrence
    * where there is one), else the first of those classes.
    */
  private def matching(key: UmlEntityKey, target: UmlClassDiagram, classNames: Seq[String]): Option[UmlEntityKey] = {
    val owners = classNames.flatMap(name => target.classes.find(_.name == name))
    val member = key.member.flatMap { wanted =>
      val candidates = owners.flatMap(_.members).filter(_.key.member.exists(found => found.kind == wanted.kind && found.name == wanted.name))
      candidates.find(_.key.member.exists(_.occurrence == wanted.occurrence)).orElse(candidates.headOption).map(_.key)
    }
    member.orElse(owners.headOption.map(_.key))
  }

  private def renamed(member: UmlEntityKey, className: String): UmlEntityKey = member.copy(className = className)

  /** The language's entry for an entry of the shown diagram. */
  def toLanguage(key: UmlEntityKey, language: UmlClassDiagram): Option[UmlEntityKey] = {
    val className = if key.className == BeUmlDiagram.programBox then programClass.getOrElse(key.className) else key.className
    matching(renamed(key, className), language, Seq(className))
  }

  /** The shown diagram's entry for a language's entry: the class of the same name, else the program box. */
  def toDiagram(key: UmlEntityKey, diagram: UmlClassDiagram): Option[UmlEntityKey] = {
    val candidates = key.className +: (if programClass.contains(key.className) then Seq(BeUmlDiagram.programBox) else Nil)
    candidates.iterator.flatMap(name => matching(renamed(key, name), diagram, Seq(name))
      .filter(found => key.member.isEmpty || found.member.nonEmpty)).nextOption()
      .orElse(matching(key, diagram, candidates))
  }
}
