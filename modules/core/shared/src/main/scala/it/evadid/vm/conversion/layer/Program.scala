package it.evadid.vm.conversion.layer

/** A program as syntax trees of one layer, split into class definitions, global code and unused code; each tree is one
  * module's (its nodes' origins name the module). It has no language: its node family has. As `T` is covariant, a
  * program of any layer is also a `Program[GenericAstElement]`.
  */
private[conversion] final case class Program[+T <: GenericAstElement](
    classDefinitions: Vector[T] = Vector.empty[T],
    globalCode: Vector[T] = Vector.empty[T],
    unusedCode: Vector[T] = Vector.empty[T]
) extends GenericAstElement {
  override def children: Seq[T] = classDefinitions ++ globalCode ++ unusedCode

  def map[U <: GenericAstElement](transform: T => U): Program[U] =
    Program(classDefinitions.map(transform), globalCode.map(transform), unusedCode.map(transform))
}
