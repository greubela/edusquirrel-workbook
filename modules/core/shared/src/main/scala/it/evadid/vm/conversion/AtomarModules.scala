package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.javacode.{JavaComment, JavaImport, JavaPackage, JavaProgramParser}
import it.evadid.vm.conversion.layer.{Program, SourceProgram, SourceSpan, SourceText}
import it.evadid.vm.conversion.project.{ModuleId, ModuleIdPathBased, ModuleIdUuidBased, TextBasedProgramModule}
import it.evadid.vm.conversion.pythoncode.{PythonComment, PythonImport, PythonImportFrom, PythonProgramParser}

/** The one splitter of a Java or Python module's text into its atomic modules, read from its Parsed layer as written
  * (D9): one per top-level class, and one of the module's global code (Python's module code; Java's loose statements)
  * when it holds more than imports and comments.
  *
  *  - Each class module is the class's text as written with the comments directly before it, after the module's
  *    `package` (Java; [[classes]] can leave it out) and all its imports (Java's one class per file: every class gets
  *    them all). Its id is the class's file in the module's directory (`Shapes.java` holding `Circle` gives
  *    `Circle.java`), unique ignoring case ([[ModuleId.unique]]).
  *  - The global code module is the text without the classes (and their comments), keeping its imports where they are
  *    written, under the module's own id. Without one, the comments it would hold go with the first class (those before
  *    it) or the last one (those after it).
  *  - A module of at most one atom (one class and nothing else, only global code, nothing readable) is itself.
  *
  * Other kinds of module are atomic as they are. [[TextBasedProgramModule.atomarModules]] reaches it; the BlueJ layout
  * writes its classes by it.
  */
private[vm] object AtomarModules {
  /** One class of a module as written: its name and its text with the comments directly before it, and the module's
    * header (package, imports).
    */
  final case class ClassText(name: String, text: String)

  /** A module split as written: its classes and its global code, if it holds any. */
  final case class Split(classes: Vector[ClassText], globalCode: Option[String])

  /** A top-level statement of a module, as the splitter tells them apart. */
  private enum Statement {
    case Header(span: SourceSpan, isPackage: Boolean)
    case Comment(span: SourceSpan)
    case Other(span: SourceSpan)

    def span: SourceSpan
  }

  def of(module: TextBasedProgramModule): Vector[TextBasedProgramModule] = split(module, keepPackage = true) match {
    case Some(Split(classes, globalCode)) if classes.size + globalCode.size > 1 =>
      val directory = module.id match {
        case path: ModuleIdPathBased => path.directory
        case _: ModuleIdUuidBased => ""
      }
      val extension = module.format.kind.extension
      val own = globalCode.map(_ => module.id.fileName(module.format.kind)).toVector
      val paths = ModuleId.unique(own ++ classes.map(found => s"$directory${found.name}.$extension")).drop(own.size)
      globalCode.map(text => module.copy(text = text)).toVector ++
        classes.zip(paths).map((found, path) => TextBasedProgramModule(ModuleIdPathBased(path), module.format, found.text))
    case _ => Vector(module)
  }

  /** `module`'s classes as written, each with the module's package (when `keepPackage`) and imports, and its global
    * code; `None` for a module of another kind, or one without classes.
    */
  def split(module: TextBasedProgramModule, keepPackage: Boolean): Option[Split] = read(module).flatMap { (parsed, statements) =>
    val text = module.text
    val classes = parsed.classes
    Option.when(classes.nonEmpty) {
      val headers = statements.collect { case Statement.Header(span, isPackage) if keepPackage || !isPackage => span.text(text).trim.replaceAll("\\s+", " ") }.distinct
      val header = headers.mkString("\n")
      val outside = statements.filterNot(statement => classes.exists((_, span) => span.start <= statement.span.start && statement.span.end <= span.end))
      // The comments directly before each class (comment statements, or comments the grammar keeps as trivia, such as
      // Javadoc): the text between it and the statement or class before it.
      val attached = classes.indices.map { index =>
        val span = classes(index)._2
        val previous = (outside.filter(statement => !statement.isInstanceOf[Statement.Comment] && statement.span.end <= span.start).map(_.span.end) ++
          classes.take(index).map(_._2.end)).maxOption.getOrElse(0)
        previous + text.substring(previous, span.start).indexWhere(!_.isWhitespace).max(0).min(span.start - previous)
      }
      val hasGlobalCode = outside.exists(statement => statement.isInstanceOf[Statement.Other])
      val ranges = classes.indices.map(index => (attached(index), classes(index)._2.end)).toVector
      val texts = ranges.indices.map { index =>
        val (start, end) = ranges(index)
        // Without global code, what is before the first class (besides the headers) and after the last one stays with them.
        val from = if !hasGlobalCode && index == 0 then 0 else start
        val to = if !hasGlobalCode && index == ranges.size - 1 then text.length else end
        val body = withoutHeaders(text.substring(from, to), statements, from)
        ClassText(classes(index)._1, (if header.isEmpty then body.trim else s"$header\n\n${body.trim}") + "\n")
      }.toVector
      val global = Option.when(hasGlobalCode) {
        val removed = SourceText.remove(text, ranges.map((start, end) => (start, end)))
        collapsed(removed).trim + "\n"
      }
      Split(texts, global)
    }
  }

  /** `part` (at `from` in its module's text) without the module's headers, which a class's text has before it already, and
    * without the blank lines they leave.
    */
  private def withoutHeaders(part: String, statements: Vector[Statement], from: Int): String =
    collapsed(SourceText.remove(part, statements.collect {
      case Statement.Header(span, _) if span.start >= from && span.end <= from + part.length => (span.start - from, span.end - from)
    }))

  /** `text` with runs of blank lines as one blank line. */
  private def collapsed(text: String): String = text.replaceAll("\n[ \t]*\n(?:[ \t]*\n)+", "\n\n")

  /** A Java, Python or Arduino C module's Parsed layer alone and its top-level statements. */
  private def read(module: TextBasedProgramModule): Option[(ParsedProgram, Vector[Statement])] = module.format.kind.language match {
    case AppLanguage.Java =>
      JavaProgramParser.parseModuleStep((module.id, module.text)).toOption.map { unit =>
        ParsedProgram.Java(SourceProgram(Map(module.id -> module.text), Program(classDefinitions = Vector(unit)))) -> unit.statements.map {
          case value: JavaPackage[?] => Statement.Header(value.span, isPackage = true)
          case value: JavaImport[?] => Statement.Header(value.span, isPackage = false)
          case value: JavaComment[?] => Statement.Comment(value.span)
          case other => Statement.Other(other.span)
        }
      }
    case AppLanguage.Python =>
      PythonProgramParser.parseModuleStep((module.id, module.text)).toOption.map { parsed =>
        ParsedProgram.Python(SourceProgram(Map(module.id -> module.text), Program(globalCode = Vector(parsed)))) -> parsed.statements.map {
          case value: (PythonImport[?] | PythonImportFrom[?]) => Statement.Header(value.span, isPackage = false)
          case value: PythonComment[?] => Statement.Comment(value.span)
          case other => Statement.Other(other.span)
        }
      }
    case AppLanguage.ArduinoC =>
      arduinocode.ArduinoProgramParser.parseModuleStep((module.id, module.text)).toOption.map { parsed =>
        ParsedProgram.Arduino(SourceProgram(Map(module.id -> module.text), Program(globalCode = Vector(parsed)))) -> parsed.statements.map {
          case value: (arduinocode.ArduinoInclude[?] | arduinocode.ArduinoDirective[?]) => Statement.Header(value.span, isPackage = false)
          case value: arduinocode.ArduinoComment[?] => Statement.Comment(value.span)
          case other => Statement.Other(other.span)
        }
      }
    case _ => None
  }
}
