package it.evadid.vm.code.errors

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.abstractions.BeExpression

/** Source text is preserved only where its syntax is meaningful. `role` says where it stands, as its reader saw it:
  * printers place kept source by it, never by reading the text.
  */
trait BeSourcePlaceholder extends BeExpression {
  def originalSource: String
  def parsedFromLanguage: Option[ProgrammingLanguage]
  def role: BeSourcePlaceholder.Role
  def sourceFor(language: ProgrammingLanguage): String = {
    require(parsedFromLanguage.forall(_ == language),
      s"Cannot emit preserved ${parsedFromLanguage.map(_.toString).getOrElse("unknown")} source as $language.")
    originalSource
  }
}

object BeSourcePlaceholder {
  /** A value or call (`items.clear()`), a statement with its own ending (`int x = ;`), a class, interface, enum or
    * record, or a member of a class or module (a method or field).
    */
  enum Role derives upickle.default.ReadWriter {
    @upickle.implicits.key("Expression") case Expression
    @upickle.implicits.key("Statement") case Statement
    @upickle.implicits.key("TypeDeclaration") case TypeDeclaration
    @upickle.implicits.key("MemberDeclaration") case MemberDeclaration
  }

  /** Where `node` stands if it is kept source. */
  def keptAs(node: BeExpression): Option[Role] = node match {
    case placeholder: BeSourcePlaceholder => Some(placeholder.role)
    case _ => None
  }
}
