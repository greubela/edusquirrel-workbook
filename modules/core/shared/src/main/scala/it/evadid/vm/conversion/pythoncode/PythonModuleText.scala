package it.evadid.vm.conversion.pythoncode

/** How Python module texts are joined: a module's leading imports, then its classes, then the rest of its code, as class
  * bodies may use what is imported (`ClassVar` annotations are evaluated when the class is created).
  */
private[vm] object PythonModuleText {
  /** The leading import lines of `script` (comments and blank lines between them included), and the rest. */
  def splitImports(script: String): (Option[String], String) = {
    val lines = script.linesIterator.toVector
    def isImport(line: String) = line.startsWith("import ") || line.startsWith("from ")
    val leading = lines.takeWhile(line => line.trim.isEmpty || line.trim.startsWith("#") || isImport(line)).lastIndexWhere(isImport) + 1
    if leading == 0 then (None, script)
    else {
      val (imports, rest) = lines.splitAt(leading)
      (Some(imports.mkString("\n").trim), rest.mkString("\n").trim)
    }
  }

  /** One module of `classes` and `script`: the script's leading imports, the classes, the rest of the script. */
  def join(classes: Seq[String], script: String): String = splitImports(script) match {
    case (Some(imports), rest) if classes.nonEmpty => (Seq(imports) ++ classes :+ rest).filter(_.nonEmpty).mkString("\n\n")
    case _ => (classes :+ script).filter(_.nonEmpty).mkString("\n\n")
  }
}
