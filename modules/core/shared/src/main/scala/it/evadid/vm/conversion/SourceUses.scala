package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.{GenericAstElement, SourceSpan}

/** Where a text uses dotted paths ([[ProgrammingStateConverter.uses]]), read from its Parsed tree: a call's callee, an
  * assignment's target or an attribute read, as its language tells them ([[it.evadid.vm.conversion.layer.ParsedReading.use]]).
  * A use is found as a whole: its receivers (`System.out2` in `System.out2.println`) are not searched, its arguments and
  * value are.
  */
private[conversion] object SourceUses {
  /** Every dotted path `parsed` uses, each once. */
  def paths(parsed: ParsedProgram): Set[Seq[String]] = {
    val trees = parsed.frontend.trees

    def used(node: GenericAstElement): Vector[Seq[String]] = trees.use(node) match {
      case Some((path, _, rest)) => path +: rest.toVector.flatMap(used)
      case None => node.children.toVector.flatMap(used)
    }

    parsed.read.program.children.toVector.flatMap(used).toSet
  }

  /** The uses of `paths` in `parsed`, parents before children, each with its path and span. */
  def of(parsed: ParsedProgram, paths: Set[Seq[String]]): Vector[(Seq[String], SourceSpan)] = {
    val trees = parsed.frontend.trees

    def uses(node: GenericAstElement): Vector[(Seq[String], SourceSpan)] = trees.use(node) match {
      case Some((path, span, rest)) if paths(path) => (path -> span) +: rest.toVector.flatMap(uses)
      case _ => node.children.toVector.flatMap(uses)
    }

    parsed.read.program.children.toVector.flatMap(uses)
  }
}
