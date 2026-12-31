package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.{DefinitionOrder, FlowStatement}
import it.evadid.vm.conversion.project.TextBasedProgramModule
import it.evadid.vm.conversion.layer.{GenericAstElement, ParsedAstElement, ParsedReading, PipelineResult, Program, SourceLines, SourceProgram, SourceSpan,
  StatementRole, TextStyle}
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}

/** What Java answers about its compilation units as written ([[ParsedReading]]). */
private[conversion] object JavaParsedReading extends ParsedReading[JavaCompilationUnit] {
  override def verbatim(module: TextBasedProgramModule): Option[SourceProgram[JavaCompilationUnit[Parsed]]] =
    JavaProgramParser.parseModuleStep((module.id, module.text)).toOption.map(tree => SourceProgram(Map(module.id -> module.text), Program(classDefinitions = Vector(tree))))

  override val textStyle: TextStyle = TextStyle.CFamily

  override def topLevel(root: JavaCompilationUnit[Parsed]): Vector[ParsedAstElement] = root.statements

  override def role(statement: ParsedAstElement): StatementRole = statement match {
    case _: JavaPackage[?] => StatementRole.Package
    case _: JavaImport[?] => StatementRole.Import
    case _: JavaComment[?] => StatementRole.Comment
    case _ => StatementRole.Other
  }

  override def blockStatements(node: ParsedAstElement): Option[Vector[ParsedAstElement]] = node match {
    case block: JavaBlock[?] => Some(block.statements)
    case _ => None
  }

  override def use(node: GenericAstElement): Option[(Seq[String], SourceSpan, Seq[GenericAstElement])] = node match {
    case JavaMethodCall(_, receiver, name, arguments, callee, _) => receiver.fold(Some(Seq.empty[String]))(path).map(path => (path :+ name, callee, arguments))
    case JavaAssignment(_, target, value) => path(target).map(path => (path, target.span, Seq(value)))
    case access: JavaFieldAccess[?] => path(access).map(path => (path, access.span, Nil))
    case _ => None
  }

  private def path(expression: JavaExpression[?]): Option[Seq[String]] = expression match {
    case JavaName(_, name) => Some(Seq(name))
    case JavaThis(_) => Some(Seq("this"))
    case JavaFieldAccess(_, receiver, name) => path(receiver).map(_ :+ name)
    case _ => None
  }

  /** An unfinished class (not yet closed) is unreadable to the grammar: an unparsable statement whose text since the
    * previous statement starts with a class header names it, and it runs up to the next class.
    */
  override def classes(read: SourceProgram[JavaCompilationUnit[Parsed]]): Vector[(String, SourceSpan)] =
    read.program.classDefinitions.flatMap { unit =>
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

  /** Java's members may use each other in any order. */
  override val ordersDefinitions: Boolean = false

  override def definitionStatements(read: SourceProgram[JavaCompilationUnit[Parsed]]): Option[Vector[DefinitionOrder.Statement[SourceSpan]]] = None

  /** The start method of each class with a program start, as [[MoveMainMethodsToGlobalCode]] moves them to global
    * scripts (`static void main(String[])`, else a static parameterless `main`; an instance `main` never counts), in
    * source order; the program calls each.
    */
  override def starts(read: SourceProgram[JavaCompilationUnit[Parsed]], normalized: => PipelineResult[SourceProgram[JavaCompilationUnit[Normalized]]])
  : PipelineResult[Vector[(ParsedAstElement, Boolean)]] =
    PipelineResult.Succeeded(MoveMainMethodsToGlobalCode[Parsed]().starts(read.program).map(_._2 -> true))

  override def signatureStart(function: ParsedAstElement, text: String): Option[Int] = function match {
    case method: JavaMethodDef[?] => Some(method.signature.start)
    case _ => None
  }

  override def prepared(typed: String): String = typed.trim

  override def withoutLibraryClasses(text: String, read: SourceProgram[JavaCompilationUnit[Parsed]]): Option[(String, Set[BeDependency])] =
    Some(JavaLibraryClasses.removed(text, read))

  override def redeclaredLocals(read: SourceProgram[JavaCompilationUnit[Parsed]]): Vector[(String, SourceSpan)] =
    read.program.classDefinitions.toVector.flatMap(JavaLocals.redeclared)

  override def controlFlow(source: String, dependencies: Set[BeDependency]): Option[List[FlowStatement]] = JavaControlFlow(source)
}
