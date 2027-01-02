package it.evadid.vm.conversion.scalacode

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.{DefinitionOrder, FlowStatement}
import it.evadid.vm.conversion.layer.{GenericAstElement, ParsedAstElement, ParsedReading, PipelineResult, Program, SourceLines, SourceProgram, SourceSpan,
  StatementRole, TextStyle}
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.conversion.project.TextBasedProgramModule

/** What Scala answers about its files as written ([[ParsedReading]]). */
private[conversion] object ScalaParsedReading extends ParsedReading[ScalaUnit] {
  override def verbatim(module: TextBasedProgramModule): Option[SourceProgram[ScalaUnit[Parsed]]] =
    ScalaProgramParser.parseModuleStep((module.id, module.text)).toOption.map(tree => SourceProgram(Map(module.id -> module.text), Program(globalCode = Vector(tree))))

  override val textStyle: TextStyle = TextStyle.CFamily

  override def topLevel(root: ScalaUnit[Parsed]): Vector[ParsedAstElement] = root.statements

  override def role(statement: ParsedAstElement): StatementRole = statement match {
    case _: ScalaPackage[?] => StatementRole.Package
    case _: ScalaImport[?] => StatementRole.Import
    case _: ScalaComment[?] => StatementRole.Comment
    case _ => StatementRole.Other
  }

  override def blockStatements(node: ParsedAstElement): Option[Vector[ParsedAstElement]] = node match {
    case block: ScalaBlock[?] => Some(block.statements)
    case _ => None
  }

  override def use(node: GenericAstElement): Option[(Seq[String], SourceSpan, Seq[GenericAstElement])] = node match {
    case ScalaCall(_, receiver, name, _, arguments, callee) => receiver.fold(Option(Vector.empty[String]))(ScalaPaths.of(_)).map(path => (path :+ name, callee, arguments))
    case ScalaAssignment(_, target, value) => ScalaPaths.of(target).map(path => (path, target.span, Seq(value)))
    case member: ScalaMember[?] => ScalaPaths.of(member).map(path => (path, member.span, Nil))
    case _ => None
  }

  /** The classes and objects, a class and the companion object beside it as one. */
  override def classes(read: SourceProgram[ScalaUnit[Parsed]]): Vector[(String, SourceSpan)] = read.program.globalCode.flatMap { unit =>
    val lines = SourceLines(read.textOf(unit))
    unit.statements.filterNot(_.isTrivia).foldLeft(Vector.empty[(String, SourceSpan, Boolean)]) {
      case (done :+ ((name, span, true)), owner: ScalaClassDef[Parsed]) if owner.name == name => done :+ (name, lines.span(span.start, owner.span.end), true)
      case (done, owner: ScalaClassDef[Parsed]) => done :+ (owner.name, owner.span, true)
      // Another statement keeps what stands around it apart.
      case (done :+ ((name, span, _)), _) => done :+ (name, span, false)
      case (done, _) => done
    }.map((name, span, _) => name -> span).distinctBy(_._1)
  }

  /** A file's definitions know each other in any order. */
  override val ordersDefinitions: Boolean = false

  override def definitionStatements(read: SourceProgram[ScalaUnit[Parsed]]): Option[Vector[DefinitionOrder.Statement[SourceSpan]]] = None

  /** The functions marked `@main` and the `main` of the objects that start a program ([[MainObjectToModule]]), in source
    * order. The program calls the first.
    */
  override def starts(read: SourceProgram[ScalaUnit[Parsed]], normalized: => PipelineResult[SourceProgram[ScalaUnit[Normalized]]])
  : PipelineResult[Vector[(ParsedAstElement, Boolean)]] =
    PipelineResult.Succeeded(read.program.globalCode.flatMap(_.statements).flatMap(MainObjectToModule.start(_)).map(_ -> true))

  /** A function starts with its annotations and modifiers, before its signature. */
  override def signatureStart(function: ParsedAstElement, text: String): Option[Int] = function match {
    case definition: ScalaFunctionDef[?] => Some(definition.signature.start)
    case _ => None
  }

  override def prepared(typed: String): String = typed.trim

  /** Scala programs are saved beside the Java classes of their libraries, never with them. */
  override def withoutLibraryClasses(text: String, read: SourceProgram[ScalaUnit[Parsed]]): Option[(String, Set[BeDependency])] = None

  override def redeclaredLocals(read: SourceProgram[ScalaUnit[Parsed]]): Vector[(String, SourceSpan)] = read.program.globalCode.flatMap(ScalaLocals.redeclared)

  override def controlFlow(source: String, dependencies: Set[BeDependency]): Option[List[FlowStatement]] = ScalaControlFlow(source)
}
