import sbt._

/** The files of the programs' libraries (`resources/libraries/<language>`) as text in the code, as the browser has no files
  * to read them from: an object per language with a value per file, by the file's name without its ending.
  */
object LibraryFiles {
  def generate(root: File, managed: File): Seq[File] = {
    val languages = IO.listFiles(root / "resources" / "libraries").filter(_.isDirectory).sortBy(_.getName).map { directory =>
      val files = IO.listFiles(directory).sortBy(_.getName).map(file => s"    val ${file.base}: String = ${literal(IO.read(file))}")
      files.mkString(s"  object ${directory.getName.capitalize} {\n", "\n", "\n  }")
    }
    val source = languages.mkString("package it.evadid.vm.conversion.dependencies\n\nprivate[vm] object LibraryTexts {\n", "\n\n", "\n}\n")
    val output = managed / "it" / "evadid" / "vm" / "conversion" / "dependencies" / "LibraryTexts.scala"
    if (!output.exists || IO.read(output) != source) IO.write(output, source)
    Seq(output)
  }

  private def literal(text: String): String = text.replace("\r\n", "\n").map {
    case '\\' => "\\\\"
    case '"' => "\\\""
    case '\n' => "\\n"
    case char if char < ' ' || char > '~' => f"\\u${char.toInt}%04x"
    case char => char.toString
  }.mkString("\"", "", "\"")
}
