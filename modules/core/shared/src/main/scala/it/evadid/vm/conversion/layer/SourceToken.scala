package it.evadid.vm.conversion.layer

/** What a [[SourceToken]] is. */
private[conversion] enum TokenKind {
  /** A name or keyword. */
  case Word
  case Number
  /** A string, character or text-block literal, a Python string's prefix included. */
  case Literal
  /** A comment, without the whitespace that ends its line. */
  case Comment
  /** `(`, `[` or `{`. */
  case Open
  /** `)`, `]` or `}`. */
  case Close
  /** An operator or punctuation mark: `+`, `<<=`, `,`, `.`, `@`. */
  case Symbol
  /** Python's `\` that continues a line. */
  case Continuation
}

/** A token of a module's text, from one language's scan (`CFamilyTokens`, `PythonTokens`): the text between tokens is
  * whitespace only, which formatting lays out ([[SourceLayout]]).
  */
private[conversion] final case class SourceToken(kind: TokenKind, start: Int, end: Int) {
  def text(source: String): String = source.substring(start, end)
}
