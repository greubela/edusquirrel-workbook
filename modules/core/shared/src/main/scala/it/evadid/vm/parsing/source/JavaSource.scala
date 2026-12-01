package it.evadid.vm.parsing.source

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.errors.{ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.javaexpression.JavaToExpression
import it.evadid.vm.pipeline.ast.{Program, ProgramPart}
import it.evadid.vm.pipeline.javacode.{JavaCompilationUnit, JavaMethodDef, JavaProgramParser, JavaToNeutral, JavaUnparsable, MoveMainMethodsToGlobalCode}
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

  private lazy val program: Program[JavaCompilationUnit] = Program(AppLanguage.Java, classDefinitions = Vector(syntax))

  private lazy val moveMain = MoveMainMethodsToGlobalCode(Vector(source))

  /** The classes holding a program start (`static void main(String[] args)`), in source order: running the program
    * runs the first one's `main`.
    */
  lazy val entryClasses: Vector[String] = moveMain.entryClasses(program).map(_.name)

  /** The program with the classes' starts moved to global code ([[MoveMainMethodsToGlobalCode]]). */
  lazy val withGlobalCode: Program[JavaCompilationUnit] = moveMain.applyTo(program)._1

  /** The language-neutral program. */
  lazy val neutral: Either[ProgrammingConversionException, NeutralProgram] = JavaSource.converted(JavaToNeutral(source, withGlobalCode))

  /** The expression tree in `environment`. */
  def parsed(environment: ProgrammingEnvironment = ProgrammingEnvironment.all): Either[ProgrammingConversionException, JavaProgramParsed] =
    byReading(environment)

  private val byReading = PerReading[ProgrammingEnvironment, Either[ProgrammingConversionException, JavaProgramParsed]](environment =>
    for {
      tree <- readable
      program <- neutral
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
