package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage

/** Module 0: the read-only view every syntax tree of the pipeline offers, whatever its layer or language: its children
  * and whether it defines a class, function or variable. Tools such as outlines, UML diagrams or search read it;
  * transformations match on their own sealed node types instead, so the compiler checks that they are exhaustive.
  */
trait GenericAstElement {
  def underlyingLanguage: ProgrammingLanguage
  def children: Seq[GenericAstElement]
  def asDefinition: Option[StructureDefinition] = None

  /** This element and all elements below it, parents before children. */
  def subtree: Iterator[GenericAstElement] = Iterator.single(this) ++ children.iterator.flatMap(_.subtree)

  /** The definitions directly below this element: below nested elements that define nothing, but not inside other
    * definitions.
    */
  def definitions: Seq[GenericAstElement] = children.flatMap(child => if child.asDefinition.nonEmpty then Seq(child) else child.definitions)
}

/** An element that stands for nothing, e.g. a removed statement. */
final case class NoOpElement(underlyingLanguage: ProgrammingLanguage) extends GenericAstElement {
  override val children: Seq[GenericAstElement] = Nil
}

enum StructureType {
  case Class, Function, Variable
}

/** What an element defines: the kind and the identifier as written in the source. */
final case class StructureDefinition(typeToDefine: StructureType, identifierGiven: String)
