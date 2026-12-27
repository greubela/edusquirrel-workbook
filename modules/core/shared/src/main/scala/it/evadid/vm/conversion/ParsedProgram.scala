package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.javacode.{JavaClassDef, JavaCompilationUnit, JavaProgramParser, JavaUnparsable}
import it.evadid.vm.conversion.layer.{ParsedAstElement, Phase, SourceProgram}
import it.evadid.vm.conversion.pythoncode.{PythonClassDef, PythonModule}
import it.evadid.vm.conversion.arduinocode.ArduinoSketch
import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}

/** A Java, Python or Arduino C program at the Parsed layer: the trees of its frontend's parse step together with the module texts
  * they were read from (nodes keep only spans). Each case keeps its language's node family, so no reader downcasts; the
  * trees stay inside `conversion`, whose members read them ([[SourceView]], [[ProgrammingStateConverter]]).
  */
enum ParsedProgram {
  case Java(private[conversion] val read: SourceProgram[JavaCompilationUnit[Phase.Parsed]])
  case Python(private[conversion] val read: SourceProgram[PythonModule[Phase.Parsed]])
  case Arduino(private[conversion] val read: SourceProgram[ArduinoSketch[Phase.Parsed]])

  def language: ProgrammingLanguage = this match {
    case Java(_) => AppLanguage.Java
    case Python(_) => AppLanguage.Python
    case Arduino(_) => AppLanguage.ArduinoC
  }

  /** The trees in the view every language shares. */
  private[conversion] def source: SourceProgram[ParsedAstElement] = this match {
    case Java(read) => read
    case Python(read) => read
    case Arduino(read) => read
  }

  /** The top-level classes as written, by name and span in their module's text, in source order: what the structure
    * editors split a text into ([[it.evadid.vm.editing.text.ProgramOwners]]). An unfinished Java class (not yet closed)
    * is unreadable to the grammar: an unparsable statement whose text since the previous statement starts with a class
    * header names it, and it runs up to the next class.
    */
  def classes: Vector[(String, SourceSpan)] = this match {
    case Java(read) => read.program.classDefinitions.flatMap { unit =>
      val text = read.textOf(unit)
      val lines = SourceLines(text)
      val found = unit.statements.zipWithIndex.flatMap {
        case (owner: JavaClassDef[?], _) => Some((owner.name, owner.span, true))
        case (unreadable: JavaUnparsable[?], index) =>
          // An unclosed string or comment marks only where reading stops, so the header is looked for from the previous statement.
          val after = unit.statements.lift(index - 1).fold(0)(_.span.end)
          val start = after + text.substring(after, unreadable.span.end).indexWhere(!_.isWhitespace).max(0)
          JavaProgramParser.declaredType(text.substring(start, unreadable.span.end)).map((_, lines.span(start, unreadable.span.end), false))
        case _ => None
      }
      found.zipWithIndex.map { case ((name, span, closed), index) =>
        name -> (if closed then span else lines.span(span.start, found.lift(index + 1).fold(text.length)(_._2.start)))
      }
    }
    case Python(read) => read.program.globalCode.flatMap(_.statements).collect { case owner: PythonClassDef[?] => owner.name -> owner.span }
    // A sketch's structs stay in its module code: C declares a struct before its use, so it is not an owner of its own.
    case Arduino(_) => Vector.empty
  }

  /** Python's top-level statements in [[DefinitionOrder]]'s order, each by its span with the comments before it;
    * `None` for Java and for a module with a line the grammar cannot read.
    */
  private[vm] def definitionOrder: Option[DefinitionOrder.Ordered[SourceSpan]] = definitionStatements.map(DefinitionOrder.of)

  /** Python's top-level statements as [[DefinitionOrder]] reads them, in source order; `None` as for [[definitionOrder]]. */
  private[vm] def definitionStatements: Option[Vector[DefinitionOrder.Statement[SourceSpan]]] = this match {
    case Java(_) | Arduino(_) => None
    case Python(read) => read.program.globalCode.headOption.flatMap(pythoncode.PythonDefinitionOrder.statements)
  }
}
