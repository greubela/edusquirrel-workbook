package it.evadid.vm.parsing.source

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.errors.{ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.javaexpression.JavaToExpression
import it.evadid.vm.pipeline.ast.ProgramPart
import it.evadid.vm.pipeline.javacode.{JavaCompilationUnit, JavaMethodDef, JavaProgramParser, JavaToNeutral, JavaUnparsable}
import it.evadid.vm.pipeline.neutral.NeutralProgram

final class JavaSource private[source] (val source: String) extends ParsedSource {
  override def language: ProgrammingLanguage = AppLanguage.Java

  lazy val structured: JavaSourceStructured = JavaStructureStep(source, SourceTokens.lex(source, python = false))

  /** Step 2: the syntax tree ([[JavaProgramParser]]). Every text is read; what the grammar cannot read stays as
    * [[JavaUnparsable]] statements.
    */
  lazy val syntax: JavaCompilationUnit = JavaProgramParser.parseModule(ProgramPart.ClassDefinition, source)

  /** The statements the grammar could not read, in source order. */
  lazy val unreadable: Vector[JavaUnparsable] = syntax.subtree.collect { case node: JavaUnparsable => node }.toVector

  /** The syntax as a conversion reads it: refused at its first unreadable statement. */
  lazy val readable: Either[ProgrammingConversionException, JavaCompilationUnit] = unreadable.headOption.fold(Right(syntax)) { node =>
    val message = if node.reason == JavaProgramParser.unreadableStatement then "This Java source contains unsupported or unfinished syntax."
      else JavaSource.unreadable
    Left(ProgrammingConversionException.at(ProgrammingConversionKind.Unparsable, message, source, Some(node.span.start)))
  }

  /** The language-neutral program; `mainIsModule` reads the class declaring `main` as module code rather than as a
    * class ([[it.evadid.workbook.interactions.programming.state.JavaStateMetaInformation]]).
    */
  def neutral(mainIsModule: Boolean): Either[ProgrammingConversionException, NeutralProgram] = neutralBy(mainIsModule)

  private val neutralBy = PerReading[Boolean, Either[ProgrammingConversionException, NeutralProgram]](mainIsModule =>
    JavaSource.converted(JavaToNeutral(source, syntax, mainIsModule)))

  /** The expression tree in `environment`; see [[neutral]] for `mainIsModule`, whose default is raw Java's. */
  def parsed(environment: ProgrammingEnvironment = ProgrammingEnvironment.all, mainIsModule: Boolean = false)
      : Either[ProgrammingConversionException, JavaProgramParsed] = byReading(environment -> mainIsModule)

  private val byReading = PerReading[(ProgrammingEnvironment, Boolean), Either[ProgrammingConversionException, JavaProgramParsed]]((environment, mainIsModule) =>
    for {
      tree <- readable
      program <- neutral(mainIsModule)
      bound <- JavaSource.converted(JavaToExpression.convert(program, environment))
    } yield {
      val methods = tree.subtree.collect { case method: JavaMethodDef => method }.toVector
      val functions = structured.programClasses.flatMap(_.functions).flatMap(function =>
        methods.find(method => function.span.contains(method.span.start) && method.name == function.name).map { method =>
          JavaFunctionParsed(function, method, bound._2.sourceFunctions.get(SourceLines(source).span(method.span.start, method.span.end)))
        })
      JavaProgramParsed(structured, tree, program, bound._1, functions, bound._2.sourceOrigins)
    })
}

object JavaSource {
  private val unreadable = "This Java source cannot be read as a complete program or fragment."

  private def converted[A](result: => A): Either[ProgrammingConversionException, A] = scala.util.Try(result).toEither.left.map {
    case error: ProgrammingConversionException => error
    case other => ProgrammingConversionException.unparsable(Option(other.getMessage).getOrElse(other.toString))
  }
}
