package it.evadid.vm.diagnostics

import it.evadid.vm.conversion.layer.SourceLines

/** Where a [[Diagnostic]] stands, in lines and columns as an editor shows them: derived from the text the analysis read,
  * as views derive them. For specs that check places.
  */
object DiagnosticPlaces {
  extension (diagnostic: Diagnostic) {
    /** The 1-based line its location starts on; 0 for a diagnostic of no place. */
    def startLine: Int = diagnostic.location.fold(0)(_.span.startLine)

    /** Its location in `text`: start line, start column, end line and end column (exclusive), all 1-based. */
    def range(text: String): (Int, Int, Int, Int) = diagnostic.location.fold((0, 0, 0, 0)) { found =>
      val lines = SourceLines(text)
      (lines.line(found.span.start), lines.column(found.span.start), lines.line(found.span.end), lines.column(found.span.end))
    }
  }
}
