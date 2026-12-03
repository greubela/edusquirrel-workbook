package it.evadid.core.datastructures.vectorShapes.renderer

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.{ParsedProgram, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.{Children, ProgramDeclarations}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.javacode.*
import it.evadid.vm.conversion.project.SourceKind

import scala.util.control.NonFatal

/** Places Java statements on source lines for a [[FlowchartGutter]] chart, with the ranges of the located Java
  * parser. Each method is its own graph. The chart stays empty unless it describes the source exactly: the
  * source parses, has no unsupported statements (try, break, continue, unparsable syntax) and no two charted
  * statements share a line. It reads the Parsed tree and the declarations through [[ProgrammingStateConverter]]; library
  * definitions are not charted.
  */
object JavaFlowchartGutter {
  import FlowchartGutter.{Chart, Positioned, build, empty}

  private val wrapperHeader = "class Fragment {\n"

  /** A chart of a program of classes, of one class, or of class members on their own (one method). */
  def fromJava(source: String): Chart = chart(source).getOrElse(empty)

  private final class Unsupported extends RuntimeException

  private def chart(source: String): Option[Chart] = try {
    // Members without their class are charted inside a wrapper class, one line above the source.
    val wrapped = ProgrammingStateConverter.source(source, AppLanguage.Java).declarations.classes.isEmpty
    val text = if wrapped then wrapperHeader + source + "\n}" else source
    val positioned = ProgrammingStateConverter.parse(ProgrammingStateConverter.readText(text, SourceKind.JavaCompilationUnit)).orThrow match {
      case ParsedProgram.Java(read) => positions(text, ProgrammingStateConverter.source(text, AppLanguage.Java).declarations,
        read.program.classDefinitions.head)
      case ParsedProgram.Python(_) => throw Unsupported()
    }
    val statements = if wrapped then positioned.flatMap(_.body).map(unwrapped) else positioned
    def lines(items: List[Positioned]): List[Int] = items.flatMap(item => item.line :: lines(item.body) ::: lines(item.otherwise))
    val all = lines(statements)
    Option.when(all.distinct.size == all.size)(build(statements))
  } catch {
    case NonFatal(_) => None
  }

  private def positions(source: String, declarations: ProgramDeclarations, unit: JavaCompilationUnit[Parsed]): List[Positioned] = {
    val classes = declarations.classes.map(value => value.span.start -> value).toMap
    val functions = declarations.allFunctions.map(value => value.span.start -> value).toMap
    val children = Children[JavaAstElement[Parsed]]
    def body(node: JavaStatement[Parsed]): Seq[JavaStatement[Parsed]] = children.children(node).collect {
      case block: JavaBlock[Parsed] => block.statements
    }.flatten
    def line(node: JavaAstElement[Parsed]) = node.span.startLine
    def text(node: JavaAstElement[Parsed]) = source.linesIterator.drop(line(node) - 1).nextOption().getOrElse("").trim
    def items(nodes: Seq[JavaStatement[Parsed]], depth: Int): List[Positioned] = nodes.toList.flatMap(position(_, depth))
    def position(node: JavaStatement[Parsed], depth: Int): List[Positioned] = node match {
      case _: JavaComment[?] | _: JavaEmptyStatement[?] | _: JavaImport[?] | _: JavaPackage[?] => Nil
      case definition if classes.get(definition.span.start).exists(_.library) => Nil
      case unsupported if JavaUnsupported.statement(unsupported).nonEmpty => throw Unsupported()
      case _: JavaUnparsable[?] | _: JavaBreak[?] | _: JavaContinue[?] | _: JavaTry[?] | _: JavaDoWhile[?] |
           _: JavaForEach[?] | _: JavaSwitch[?] | _: JavaYield[?] => throw Unsupported()
      case definition if classes.contains(definition.span.start) =>
        List(Positioned(line(node), text(node), depth, items(body(definition), depth + 1), kind = "class"))
      case method if functions.contains(method.span.start) =>
        List(Positioned(line(node), text(node), depth, items(body(method), depth + 1), kind = "function"))
      case JavaIf(_, _, thenBlock, elseBlock) =>
        val thenBody = items(thenBlock.statements, depth + 1)
        val (elseLine, otherwise) = elseBlock.fold((Option.empty[Int], List.empty[Positioned])) { branch =>
          branch.statements match {
            // `else if` is the nested decision itself, like Python's elif.
            case Vector(nested: JavaIf[?]) if nested.span.start == branch.span.start => (None, position(nested, depth))
            case statements => (Some(line(branch)), items(statements, depth + 1))
          }
        }
        List(Positioned(line(node), text(node), depth, thenBody, otherwise, "decision", elseLine))
      case loop: JavaWhile[?] => List(Positioned(line(node), text(node), depth, items(loop.body.statements, depth + 1), kind = "loop"))
      case loop: JavaFor[?] => List(Positioned(line(node), text(node), depth, items(loop.body.statements, depth + 1), kind = "loop"))
      case _ => List(Positioned(line(node), text(node), depth))
    }
    items(unit.statements, 0)
  }

  /** A member of the wrapper class on the line and depth it has in the source without the wrapper. */
  private def unwrapped(item: Positioned): Positioned =
    item.copy(line = item.line - 1, depth = item.depth - 1, body = item.body.map(unwrapped), otherwise = item.otherwise.map(unwrapped),
      elseLine = item.elseLine.map(_ - 1))
}
