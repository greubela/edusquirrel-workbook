package it.evadid.vm.analysis

import upickle.default.ReadWriter
import upickle.implicits.key

/** A located problem in a program's source: `subject` (e.g. the dotted path `System.out2.println`) from line/column
  * `startLine`:`startColumn` to `endLine`:`endColumn` (1-based, end exclusive), as the parser located it; an
  * unsupported part's `reason`, in English as reading states it ([[it.evadid.vm.conversion.UnsupportedReason]]), when it
  * names one.
  */
final case class SourceWarning(kind: SourceWarning.Kind, subject: String, startLine: Int, startColumn: Int, endLine: Int, endColumn: Int,
    reason: Option[String] = None)
  derives ReadWriter

object SourceWarning {
  enum Kind derives ReadWriter {
    /** A call or attribute that neither the program nor a known dependency defines. */
    @key("UnknownDependency")
    case UnknownDependency
    /** A statement the parser keeps as text because it cannot read it; `subject` is its first line. */
    @key("Unreadable")
    case Unreadable
    /** Syntax was understood, but the adapter cannot represent its behavior in the shared model. */
    @key("Unsupported")
    case Unsupported
    /** A Java local declared again while one of its name is in scope, which Java rejects; reading reuses the earlier one. */
    @key("Redeclared")
    case Redeclared
    /** A function or method defined again under its name (with the same parameter types, where those tell overloads
      * apart): the later definition replaces the earlier one.
      */
    @key("Redefined")
    case Redefined
  }
}
