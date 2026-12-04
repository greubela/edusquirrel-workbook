package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.SourceText

/** Verbatim library definitions in a Python text (`import turtle`, the `fetch_text` helper, …): they are their
  * dependencies', not the program's, so reading blanks them ([[masked]]), keeping offsets and lines.
  */
private[conversion] object PythonLibraryCode {
  /** Each library definition's first run of whole lines, ignoring indentation and blank lines. */
  def ranges(source: String): Seq[(Int, Int)] = {
    val lines = (0 +: source.indices.filter(source(_) == '\n').map(_ + 1)).map { start =>
      val end = source.indexOf('\n', start)
      start -> (if end < 0 then source.length else end)
    }
    val code = lines.filter((start, end) => source.substring(start, end).trim.nonEmpty)
    KnownDependencies.pythonLibraryDefinitions.flatMap { definition =>
      val wanted = definition.linesIterator.map(_.trim).filter(_.nonEmpty).toVector
      code.indices.find(first => code.slice(first, first + wanted.size).map((start, end) => source.substring(start, end).trim) == wanted)
        .map(first => code(first)._1 -> math.min(source.length, code(first + wanted.size - 1)._2 + 1))
    }
  }

  /** `source` with its library definitions blanked. */
  def masked(source: String): String = SourceText.blank(source, ranges(source))

}
