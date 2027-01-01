package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.{ControlFlow, FlowKind, FlowStatement, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.{Children, ProgramDeclarations}
import it.evadid.vm.conversion.layer.Phase.Parsed
import scala.util.control.NonFatal

/** Java's statements as a flowchart's ([[ControlFlow]]). */
private[conversion] object JavaControlFlow {
  private val wrapperHeader = "class Fragment {\n"

  /** A Java program of classes, one class, or class members on their own (read inside a wrapper class, one line above
    * the text), as written ([[ProgrammingStateConverter.source]], so lines stay where they are typed). Library classes
    * are left out; whether a statement is supported is a matter of its syntax ([[JavaUnsupported]]).
    */
  def apply(source: String): Option[List[FlowStatement]] = try {
    val wrapped = ProgrammingStateConverter.source(source, AppLanguage.Java).declarations.classes.isEmpty
    val text = if wrapped then wrapperHeader + source + "\n}" else source
    val view = ProgrammingStateConverter.source(text, AppLanguage.Java)
    val statements = view.parsed.of(JavaFrontend).fold(throw ControlFlow.Unsupported())(read =>
      javaStatements(text, view.declarations, read.program.classDefinitions.head))
    Some(if wrapped then statements.flatMap(_.body).map(unwrapped) else statements)
  } catch {
    case NonFatal(_) => None
  }

  private def javaStatements(source: String, declarations: ProgramDeclarations, unit: JavaCompilationUnit[Parsed]): List[FlowStatement] = {
    val classes = declarations.classes.map(value => value.span.start -> value).toMap
    val functions = declarations.allFunctions.map(value => value.span.start -> value).toMap
    val children = Children[JavaAstElement[Parsed]]

    def body(node: JavaStatement[Parsed]): Seq[JavaStatement[Parsed]] = children.children(node).collect {
      case block: JavaBlock[Parsed] => block.statements
    }.flatten

    def line(node: JavaAstElement[Parsed]) = node.span.startLine

    def end(node: JavaAstElement[Parsed]) = Some(node.span.endLine)

    def text(node: JavaAstElement[Parsed]) = source.linesIterator.drop(line(node) - 1).nextOption().getOrElse("").trim

    def items(nodes: Seq[JavaStatement[Parsed]], depth: Int): List[FlowStatement] = nodes.toList.flatMap(position(_, depth))

    def position(node: JavaStatement[Parsed], depth: Int): List[FlowStatement] = node match {
      case _: JavaComment[?] | _: JavaEmptyStatement[?] | _: JavaImport[?] | _: JavaPackage[?] => Nil
      case definition if classes.get(definition.span.start).exists(_.library) => Nil
      case unsupported if JavaUnsupported.statement(unsupported).nonEmpty => throw ControlFlow.Unsupported()
      case _: JavaUnparsable[?] | _: JavaBreak[?] | _: JavaContinue[?] | _: JavaTry[?] | _: JavaThrow[?] | _: JavaDoWhile[?] |
           _: JavaForEach[?] | _: JavaSwitch[?] | _: JavaYield[?] => throw ControlFlow.Unsupported()
      case definition if classes.contains(definition.span.start) =>
        List(FlowStatement(line(node), text(node), depth, items(body(definition), depth + 1), kind = FlowKind.Class))
      case method if functions.contains(method.span.start) =>
        List(FlowStatement(line(node), text(node), depth, items(body(method), depth + 1), kind = FlowKind.Function, endLine = end(node)))
      case JavaIf(_, _, thenBlock, elseBlock) =>
        val thenBody = items(thenBlock.statements, depth + 1)
        val (elseLine, otherwise) = elseBlock.fold((Option.empty[Int], List.empty[FlowStatement])) { branch =>
          branch.statements match {
            // `else if` is the nested decision itself, like Python's elif.
            case Vector(nested: JavaIf[?]) if nested.span.start == branch.span.start => (None, position(nested, depth))
            case statements => (Some(line(branch)), items(statements, depth + 1))
          }
        }
        List(FlowStatement(line(node), text(node), depth, thenBody, otherwise, FlowKind.Decision, elseLine, end(node)))
      case loop: JavaWhile[?] =>
        List(FlowStatement(line(node), text(node), depth, items(loop.body.statements, depth + 1), kind = FlowKind.Loop, endLine = end(node)))
      case loop: JavaFor[?] =>
        List(FlowStatement(line(node), text(node), depth, items(loop.body.statements, depth + 1), kind = FlowKind.Loop, endLine = end(node)))
      case _ => List(FlowStatement(line(node), text(node), depth))
    }

    items(unit.statements, 0)
  }

  /** A member of the wrapper class on the line and depth it has in the source without the wrapper. */
  private def unwrapped(item: FlowStatement): FlowStatement =
    item.copy(line = item.line - 1, depth = item.depth - 1, body = item.body.map(unwrapped), otherwise = item.otherwise.map(unwrapped),
      elseLine = item.elseLine.map(_ - 1), endLine = item.endLine.map(_ - 1))
}
