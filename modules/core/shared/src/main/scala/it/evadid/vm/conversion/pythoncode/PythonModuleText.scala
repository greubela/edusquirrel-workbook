package it.evadid.vm.conversion.pythoncode

/** How Python module texts are joined: a module's leading imports, then its classes, then the rest of its code, as class
  * bodies may use what is imported (`ClassVar` annotations are evaluated when the class is created).
  */
private[vm] object PythonModuleText {
  /** The leading import lines of `script` (comments and blank lines between them included), and the rest. */
  def splitImports(script: String): (Option[String], String) = importsEnd(script) match {
    case 0 => (None, script)
    case end => (Some(script.substring(0, end).trim), script.substring(end).trim)
  }

  /** One module of `classes` and `script`: the script's leading imports, the classes, the rest of the script. */
  def join(classes: Seq[String], script: String): String = parts(classes, script).map(_._2).mkString("\n\n")

  /** The parts [[join]] joins, in order, each a class (`Left`, its index) or a part of `script` (`Right`, its offset
    * there): with classes, the script's leading imports, the classes and the rest of the script, trimmed; otherwise the
    * classes and the script. Empty parts are left out.
    */
  def parts(classes: Seq[String], script: String): Vector[(Either[Int, Int], String)] = {
    val written = classes.indices.map(index => Left(index) -> classes(index)).toVector
    def trimmed(start: Int, end: Int) = {
      val part = script.substring(start, end)
      Right(start + part.indexWhere(_ > ' ').max(0)) -> part.trim
    }
    (importsEnd(script) match {
      case end if end > 0 && classes.nonEmpty => (trimmed(0, end) +: written) :+ trimmed(end, script.length)
      case _ => written :+ (Right(0) -> script)
    }).filter(_._2.nonEmpty)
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
