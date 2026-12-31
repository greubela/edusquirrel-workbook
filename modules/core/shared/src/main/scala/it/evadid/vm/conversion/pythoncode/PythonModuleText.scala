package it.evadid.vm.conversion.pythoncode

/** A Python module text's leading imports, which a module of classes alone starts with
  * ([[PythonWriter.module]]) and a downloaded file's library classes follow ([[PythonLibraryCode.withClasses]]).
  */
private[conversion] object PythonModuleText {
  /** The leading import lines of `script` (comments and blank lines between them included), and the rest. */
  def splitImports(script: String): (Option[String], String) = importsEnd(script) match {
    case 0 => (None, script)
    case end => (Some(script.substring(0, end).trim), script.substring(end).trim)
  }

  /** Where the leading import lines of `script` end (comments and blank lines between them included): the start of the
    * line after the last import; 0 without one.
    */
  private def importsEnd(script: String): Int = {
    val starts = 0 +: script.indices.filter(script(_) == '\n').map(_ + 1)
    val lines = starts.map(start => script.substring(start, script.indexOf('\n', start) match {
      case -1 => script.length
      case end => end
    }).stripSuffix("\r"))

    def isImport(line: String) = line.startsWith("import ") || line.startsWith("from ")

    val leading = lines.takeWhile(line => line.trim.isEmpty || line.trim.startsWith("#") || isImport(line)).lastIndexWhere(isImport) + 1
    if leading == 0 then 0 else starts.lift(leading).getOrElse(script.length)
  }
}
