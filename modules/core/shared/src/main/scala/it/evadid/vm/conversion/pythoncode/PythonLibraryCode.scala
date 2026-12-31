package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.SourceText

/** Verbatim library definitions in a Python text (`import turtle`, the `fetch_text` helper, …): they are their
  * dependencies', not the program's, so reading blanks them ([[masked]]), keeping offsets and lines.
  */
private[conversion] object PythonLibraryCode {
  /** Each library definition's first run of whole lines, ignoring indentation and blank lines, which ends there: a class
    * or helper with further lines in its block (also after a comment at any indentation) is an edited copy, the program's
    * own.
    */
  def ranges(source: String): Seq[(Int, Int)] = KnownDependencies.pythonLibraryDefinitions.flatMap(range(source, _))

  private def range(source: String, definition: String): Option[(Int, Int)] = {
    val lines = (0 +: source.indices.filter(source(_) == '\n').map(_ + 1)).map { start =>
      val end = source.indexOf('\n', start)
      start -> (if end < 0 then source.length else end)
    }
    val code = lines.filter((start, end) => source.substring(start, end).trim.nonEmpty)
    val wanted = definition.linesIterator.map(_.trim).filter(_.nonEmpty).toVector

    def indentation(line: (Int, Int)) = source.substring(line._1, line._2).takeWhile(_.isWhitespace).length

    code.indices.find(first => code.slice(first, first + wanted.size).map((start, end) => source.substring(start, end).trim) == wanted &&
        code.drop(first + wanted.size).find(line => !source.substring(line._1, line._2).trim.startsWith("#")).forall(next => indentation(next) <= indentation(code(first))))
      .map(first => code(first)._1 -> math.min(source.length, code(first + wanted.size - 1)._2 + 1))
  }

  /** `source` with its library definitions blanked. */
  def masked(source: String): String = SourceText.blank(source, ranges(source))

  /** `source` without the libraries' classes ([[KnownDependencies.pythonClass]]) a downloaded file holds
    * ([[withClasses]]), what stood around each a blank line apart, and those libraries.
    */
  def withoutClasses(source: String): (String, Set[BeDependency]) =
    KnownDependencies.all.foldLeft((source, Set.empty[BeDependency])) { case ((text, libraries), library) =>
      KnownDependencies.pythonClass(library).flatMap(range(text, _)).fold((text, libraries)) { (start, end) =>
        (Seq(text.substring(0, start).stripTrailing, text.substring(end).dropWhile(char => char == '\n' || char == '\r')).filter(_.nonEmpty).mkString("\n\n"),
          libraries + library)
      }
    }

  /** `source` as a file of its own: with those of `classes` ([[KnownDependencies.pythonClass]]) it does not hold yet,
    * after its docstring and leading imports, as `from __future__` comes before other code.
    */
  def withClasses(source: String, classes: Seq[String]): String = classes.filter(range(source, _).isEmpty) match {
    case Seq() => source
    case missing =>
      val (imports, rest) = PythonModuleText.splitImports(source)
      (imports.toSeq ++ missing :+ rest).mkString("", "\n\n\n", if source.endsWith("\n") then "\n" else "")
  }
}
