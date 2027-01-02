package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.GenericAstElement

/** The parts of a Python tree the grammar keeps as text: decorators, type hints, the fields of f-strings with a format
  * and unreadable lines. They name things as the tree's name nodes do.
  */
private[conversion] object PythonKeptText {
  /** The names `node` itself mentions in such parts; `text` is its module's source. */
  def names(text: String, node: GenericAstElement): Seq[String] = parts(text, node).flatMap(PythonTokens.words).map(_.name)

  /** A type hint in quotes names its class too. */
  private def hint(value: PythonTypeHint): String = value.spelling.filterNot(Set('"', '\''))

  private def parts(text: String, node: GenericAstElement): Seq[String] = node match {
    case function: PythonFunctionDef[?] => function.decorators ++ function.returnType.map(hint)
    case owner: PythonClassDef[?] => owner.decorators
    case parameter: PythonParameter[?] => parameter.typeHint.map(hint).toSeq
    case assignment: PythonAssignment[?] => assignment.typeHint.map(hint).toSeq
    case PythonLiteral(_, PythonLiteralKind.PrefixedText, raw) => PythonTokens.fields(raw)
    case PythonAdjacentStrings(_, pieces) => pieces.flatMap(PythonTokens.fields)
    case unreadable: PythonUnparsable[?] => Seq(unreadable.span.text(text))
    case _ => Nil
  }
}
