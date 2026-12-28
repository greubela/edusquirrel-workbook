package it.evadid.vm.conversion.layer

import it.evadid.vm.naming.SourceNames

/** The character rules every language's token scan shares (`CFamilyTokens`, `PythonTokens`). */
private[conversion] object TokenScan {
  /** A character of a word or number: a part of a name ([[SourceNames.namePart]]) or `$`. A Java name with `$`, which
    * readers reject, so stays one word when its text is laid out, instead of gaining spaces around the `$`.
    */
  def isWordPart(char: Char): Boolean = SourceNames.namePart(char) || char == '$'

  /** `end` moved back over the spaces and tabs before it, not past `start`. */
  def trimmedEnd(source: String, start: Int, end: Int): Int =
    Iterator.iterate(end)(_ - 1).find(index => index <= start || (source.charAt(index - 1) != ' ' && source.charAt(index - 1) != '\t')).get

  /** Where a number ends: digits, letters, underscores and points, and the sign of an exponent (`1.5e-3`, `0x1p+2`). */
  def numberEnd(source: String, start: Int): Int = {
    val hex = source.startsWith("0x", start) || source.startsWith("0X", start)
    Iterator.from(start + 1).find { index =>
      index >= source.length || {
        val char = source.charAt(index)
        val exponent = "eE".contains(source.charAt(index - 1)) && !hex || "pP".contains(source.charAt(index - 1)) && hex
        !(isWordPart(char) || char == '.' || ((char == '+' || char == '-') && exponent))
      }
    }.get
  }
}
