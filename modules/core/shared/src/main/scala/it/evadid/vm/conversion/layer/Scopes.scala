package it.evadid.vm.conversion.layer

import it.evadid.vm.conversion.arduinocode.{ArduinoAstElement, ArduinoScopes}
import it.evadid.vm.conversion.javacode.{JavaAstElement, JavaScopes}
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.conversion.pythoncode.{PythonAstElement, PythonScopes}
import it.evadid.vm.conversion.scalacode.{ScalaAstElement, ScalaScopes}
import it.evadid.vm.types.BeDataType

/** What is in scope at a place of a text as written, which editors complete members by
  * ([[it.evadid.vm.conversion.views.MemberCompletion]]). Only the language instances inspect the concrete nodes; types
  * are read as far as the neutral layer has a form for them, as the declarations' types are
  * ([[ParameterDeclaration.declaredType]]).
  */
private[conversion] trait Scopes[-T] {
  /** The locals and parameters in scope at `offset` of `source`, read as `tree`, innermost last, each with its declared
    * type (none where it has none).
    */
  def locals(source: String, tree: T, offset: Int): Vector[(String, Option[NeutralType])]

  /** The name by which `method`, a method of a class, refers to its object: Java's `this`, Python's first parameter;
    * none for a static method.
    */
  def receiver(method: FunctionDeclaration): Option[String]

  /** Whether a class's members are in scope by their names within it (Java), not only through its object (Python). */
  def implicitMembers: Boolean

  /** A type as the language's writer spells it. */
  def typeName(dataType: BeDataType): String

  /** A parameter as the language's writer spells it with its type (`int index`, `index: int`). */
  def parameter(variable: BeDefineVariable): String
}

private[conversion] object Scopes {
  given Scopes[JavaAstElement[Phase.Parsed]] = JavaScopes

  given Scopes[PythonAstElement[Phase.Parsed]] = PythonScopes

  given Scopes[ArduinoAstElement[Phase.Parsed]] = ArduinoScopes

  given Scopes[ScalaAstElement[Phase.Parsed]] = ScalaScopes
}
