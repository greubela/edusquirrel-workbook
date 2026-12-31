package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.project.{ModuleId, SourceKind}

/** A Python module text's leading imports, which a module of classes alone starts with
  * ([[PythonWriter.module]]) and a downloaded file's library classes follow ([[PythonLibraryCode.withClasses]]).
  */
private[conversion] object PythonModuleText {
  /** The leading imports of `script` (a docstring before them, comments and blank lines between them included), and the
    * rest.
    */
  def splitImports(script: String): (Option[String], String) = importsEnd(script) match {
    case 0 => (None, script)
    case end => (Some(script.substring(0, end).trim), script.substring(end).trim)
  }

  /** The start of the line after the last leading import statement of `script`, as the parser reads it (an import may
    * take several lines); 0 without one.
    */
  private def importsEnd(script: String): Int = {
    def isImport(statement: PythonStatement[?]) = statement match {
      case _: PythonImport[?] | _: PythonImportFrom[?] => true
      case _ => false
    }

    val statements = PythonProgramParser.parseModule(ModuleId.forKind(SourceKind.PythonModule), script).statements
      .filter { case _: PythonComment[?] => false; case _ => true }
    val afterDocstring = statements match {
      case PythonExpressionStatement(_, PythonLiteral(_, PythonLiteralKind.Text, _)) +: rest => rest
      case all => all
    }
    afterDocstring.takeWhile(isImport).lastOption.fold(0)(last => script.indexOf('\n', last.span.end - 1) match {
      case -1 => script.length
      case end => end + 1
    })
  }
}
