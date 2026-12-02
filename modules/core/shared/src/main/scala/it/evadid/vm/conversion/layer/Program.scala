package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.BeDependency

/** Module 0: a program as syntax trees of one layer, one tree per module of its [[RawProgram]], in the same order. As
  * `T` is covariant, a program of any layer is also a `Program[GenericAstElement]`.
  */
final case class Program[+T <: GenericAstElement](
    associatedLanguage: ProgrammingLanguage,
    classDefinitions: Vector[T] = Vector.empty[T],
    globalCode: Vector[T] = Vector.empty[T],
    unusedCode: Vector[T] = Vector.empty[T],
    containsDependencies: Set[BeDependency] = Set.empty
) extends GenericAstElement {
  override def underlyingLanguage: ProgrammingLanguage = associatedLanguage
  override def children: Seq[T] = classDefinitions ++ globalCode ++ unusedCode

  /** Each tree with its module. */
  def modules: Vector[(RawModuleId, T)] = Vector(ProgramPart.ClassDefinition -> classDefinitions, ProgramPart.GlobalCode -> globalCode,
    ProgramPart.UnusedCode -> unusedCode).flatMap((part, trees) => trees.zipWithIndex.map((tree, index) => RawModuleId(part, index) -> tree))

  def map[U <: GenericAstElement](transform: T => U): Program[U] =
    Program(associatedLanguage, classDefinitions.map(transform), globalCode.map(transform), unusedCode.map(transform), containsDependencies)
}
