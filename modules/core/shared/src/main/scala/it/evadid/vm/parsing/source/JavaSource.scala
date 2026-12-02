package it.evadid.vm.parsing.source

import it.evadid.vm.pipeline.layer.*

import it.evadid.vm.pipeline.layer.Phase.Parsed

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.errors.{ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.pipeline.javacode.{JavaCompilationUnit, JavaMethodDef, JavaProgramParser, JavaUnparsable, MoveMainMethodsToGlobalCode}
import it.evadid.vm.pipeline.neutral.NeutralProgram

final class JavaSource private[source] (val source: String) extends ParsedSource {
  override def language: ProgrammingLanguage = AppLanguage.Java

  lazy val structured: JavaSourceStructured = ControllerPipelines.javaStructure(source).toOption
    .getOrElse(throw IllegalStateException("Reading the Java structure failed."))

  /** Step 2: the syntax tree ([[JavaProgramParser]]). Every text is read; what the grammar cannot read stays as
    * [[JavaUnparsable]] statements.
    */
  lazy val syntax: JavaCompilationUnit[Parsed] = read.program.classDefinitions.head

  private lazy val read: ControllerPipelines.JavaRead[Parsed] = ControllerPipelines.javaSyntax(source).toOption
    .getOrElse(throw IllegalStateException("Reading Java failed."))

  /** The statements the grammar could not read, in source order. */
  lazy val unreadable: Vector[JavaUnparsable[Parsed]] = syntax.subtree.collect { case node: JavaUnparsable[Parsed] @unchecked => node }.toVector

  /** The classes, members and imports the structure editors work with. */
  lazy val declarations: ProgramDeclarations = ControllerPipelines.javaDeclarations(read).toOption.map(_.declarations)
    .getOrElse(throw IllegalStateException("Reading the Java declarations failed."))

  /** Whether every bracket, string and comment is closed. */
  lazy val balanced: Boolean = SyntaxTrivia.balanced(source, unreadable, python = false)

  /** Whether `[start, end)` holds only whitespace and comments besides the disjoint `spans` within it. */
  def onlyTriviaAround(start: Int, end: Int, spans: Seq[SourceSpan]): Boolean = SyntaxTrivia.onlyTriviaAround(syntax, start, end, spans)

  /** The syntax as a conversion reads it: refused at its first unreadable statement. */
  lazy val readable: Either[ProgrammingConversionException, JavaCompilationUnit[Parsed]] = unreadable.headOption.fold(Right(syntax)) { node =>
    val message = if node.reason == JavaProgramParser.unreadableStatement then "This Java source contains unsupported or unfinished syntax."
      else JavaSource.unreadable
    Left(ProgrammingConversionException.at(ProgrammingConversionKind.Unparsable, message, source, Some(node.span.start)))
  }

  /** The classes holding a program start (`static void main(String[] args)`), in source order: running the program
    * runs the first one's `main`.
    */
  lazy val entryClasses: Vector[String] = MoveMainMethodsToGlobalCode(Vector(source)).entryClasses(read.program).map(_.name)

  /** The language-neutral program ([[ControllerPipelines.javaToNeutral]] after reading). */
  lazy val neutral: Either[ProgrammingConversionException, NeutralProgram] = ControllerPipelines.outcome(reading)
  /** Reading up to the neutral layer, with its steps' diagnostics (the Java patterns it applied). */
  private lazy val reading = ControllerPipelines.javaPatterned.andThen(ControllerPipelines.javaAdjust).andThen(ControllerPipelines.javaLowering)(read)

  /** The expression tree in `environment`. */
  def parsed(environment: ProgrammingEnvironment = ProgrammingEnvironment.all): Either[ProgrammingConversionException, JavaProgramParsed] =
    byReading(environment)

  private val byReading = PerReading[ProgrammingEnvironment, Either[ProgrammingConversionException, JavaProgramParsed]](environment =>
    for {
      program <- neutral
      tree = syntax
      binding = ControllerPipelines.javaFromNeutral(environment)(program)
      bound <- ControllerPipelines.outcome(binding)
    } yield {
      val methods = tree.subtree.collect { case method: JavaMethodDef[Parsed] @unchecked => method }.toVector
      val functions = declarations.programClasses.flatMap(_.functions).flatMap(function =>
        methods.find(method => function.span.contains(method.span.start) && method.name == function.name).map { method =>
          JavaFunctionParsed(function, method, bound._2.sourceFunctions.get(SourceLines(source).span(method.span.start, method.span.end)))
        })
      JavaProgramParsed(tree, program, bound._1, functions, bound._2.sourceOrigins,
        it.evadid.vm.pipeline.patterns.AppliedPattern.from(reading.warnings ++ binding.warnings))
    })
}

object JavaSource {
  private val unreadable = "This Java source cannot be read as a complete program or fragment."
}
