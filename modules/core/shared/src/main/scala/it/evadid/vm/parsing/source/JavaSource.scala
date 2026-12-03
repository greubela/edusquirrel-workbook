package it.evadid.vm.parsing.source

import it.evadid.vm.conversion.{Pipelines, SourceSteps}

import it.evadid.vm.conversion.layer.*

import it.evadid.vm.conversion.layer.Phase.Parsed

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.errors.{ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.core.datastructures.storage.{AsyncDataCache, SyncCacheFunction}
import it.evadid.util.logging.derived.ConsoleLogger
import it.evadid.vm.code.defining.BeDependency
import scala.concurrent.ExecutionContext
import it.evadid.vm.conversion.{Pipelines, ProgrammingStateConverter}
import it.evadid.vm.conversion.project.RawProgram
import it.evadid.vm.conversion.javacode.{JavaCompilationUnit, JavaFrontend, JavaMethodDef, JavaProgramParser, JavaUnparsable, MoveMainMethodsToGlobalCode}
import it.evadid.vm.conversion.neutral.NeutralProgram

final class JavaSource private[source] (val source: String) extends ParsedSource {
  override def language: ProgrammingLanguage = AppLanguage.Java

  lazy val structured: JavaSourceStructured = SourceSteps.javaStructure(source).toOption
    .getOrElse(throw IllegalStateException("Reading the Java structure failed."))

  /** Step 2: the syntax tree ([[JavaProgramParser]]). Every text is read; what the grammar cannot read stays as
    * [[JavaUnparsable]] statements.
    */
  lazy val syntax: JavaCompilationUnit[Parsed] = read.program.classDefinitions.head

  private lazy val read: SourceProgram[JavaCompilationUnit[Parsed]] = JavaFrontend.parse(JavaFrontend.single(source)).toOption
    .getOrElse(throw IllegalStateException("Reading Java failed."))

  /** The statements the grammar could not read, in source order. */
  lazy val unreadable: Vector[JavaUnparsable[Parsed]] = syntax.subtree.collect { case node: JavaUnparsable[Parsed] @unchecked => node }.toVector

  /** The classes, members and imports the structure editors work with. */
  lazy val declarations: ProgramDeclarations = SourceSteps.javaDeclarations(read).toOption.map(_.declarations)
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
  lazy val entryClasses: Vector[String] = MoveMainMethodsToGlobalCode(read.texts).entryClasses(read.program).map(_.name)

  /** The language-neutral program ([[Pipelines.java]] after reading). */
  lazy val neutral: Either[ProgrammingConversionException, NeutralProgram] = reading.toEither
  /** Reading up to the neutral layer, with its steps' diagnostics (the Java patterns it applied). */
  private lazy val reading = Pipelines.java.fromParsed(read)

  /** The expression tree of the text as the one module of a program depending on `dependencies` (none: library calls
    * are unknown), read through the conversion API ([[ProgrammingStateConverter.read]], kept per text and dependencies),
    * each method with the function it became.
    */
  def parsed(dependencies: Set[BeDependency] = Set.empty): Either[ProgrammingConversionException, JavaProgramParsed] =
    byDependencies.tryLoadingSync(dependencies)(using ExecutionContext.global).get

  private val byDependencies = AsyncDataCache[Set[BeDependency], Either[ProgrammingConversionException, JavaProgramParsed]](
    ConsoleLogger("JavaSource"), SyncCacheFunction(dependencies =>
    ProgrammingStateConverter.read(RawProgram(JavaFrontend.single(source), dependencies)).toEither.map { read =>
      val methods = syntax.subtree.collect { case method: JavaMethodDef[Parsed] @unchecked => method }.toVector
      val functions = declarations.programClasses.flatMap(_.functions).flatMap(function =>
        methods.find(method => function.span.contains(method.span.start) && method.name == function.name).map { method =>
          JavaFunctionParsed(function, method, read.sourceFunctions.get(SourceLines(source).span(method.span.start, method.span.end)))
        })
      JavaProgramParsed(syntax, read.program, functions, read.sourceOrigins, read.appliedPatterns)
    }))
}

object JavaSource {
  private val unreadable = "This Java source cannot be read as a complete program or fragment."
}
