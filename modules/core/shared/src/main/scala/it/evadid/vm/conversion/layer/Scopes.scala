package it.evadid.vm.conversion.layer

import it.evadid.vm.conversion.javacode.{JavaAstElement, JavaScopes}
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.conversion.pythoncode.{PythonAstElement, PythonScopes}

/** What is in scope at a place of a text as written and how its declarations' types read, which editors complete
  * members by ([[it.evadid.vm.conversion.views.MemberCompletion]]). Only the language instances inspect the concrete
  * nodes and type spellings; types are read as far as the neutral layer has a form for them, the same way reading
  * lowers them.
  */
private[conversion] trait Scopes[-T] {
  /** The locals and parameters in scope at `offset` of `source`, read as `tree`, innermost last, each with its declared
    * type (none where it has none).
    */
  def locals(source: String, tree: T, offset: Int): Vector[(String, Option[NeutralType])]

  /** A type as the declarations spell it ([[ParameterDeclaration.typeText]], [[AttributeDeclaration.typeText]],
    * [[FunctionDeclaration.returnType]]); none where it does not read.
    */
  def typeOf(written: String): Option[NeutralType]

  /** The name by which `method`, a method of a class, refers to its object: Java's `this`, Python's first parameter;
    * none for a static method.
    */
  def receiver(method: FunctionDeclaration): Option[String]

  /** Whether a class's members are in scope by their names within it (Java), not only through its object (Python). */
  def implicitMembers: Boolean

  /** A parameter as the language writes it with its type (`int index`, `index: int`). */
  def parameter(name: String, typeName: String): String
}

private[conversion] object Scopes {
  given Scopes[JavaAstElement[Phase.Parsed]] = JavaScopes
  given Scopes[PythonAstElement[Phase.Parsed]] = PythonScopes
}
