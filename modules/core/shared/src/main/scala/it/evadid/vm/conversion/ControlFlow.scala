package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.conversion.javacode.*
import it.evadid.vm.conversion.layer.{Children, ProgramDeclarations, SourceLines}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.pythoncode.*

import scala.util.control.NonFatal

/** What a statement is in a flowchart. Reading a text yields processes, decisions, loops, functions and classes; the
  * gutter's chart ([[it.evadid.vm.analysis.FlowchartGutter]]) tells returns and console output apart from processes.
  */
enum FlowKind derives upickle.default.ReadWriter {
  case Process, Output, Return, Decision, Loop, Function, Class
}

/** A statement of a Java or Python text as written, placed on its source line `line` (its first row) with its code
  * `text`, at nesting `depth` ([[ProgrammingStateConverter.controlFlow]]): decisions keep both branches (`body`,
  * `otherwise`) and the row of a physical `else`; loops, functions and classes their `body`. A statement with blocks
  * knows its `endLine`, its last line: in Java its closing brace, in Python the last line of its last statement.
  */
final case class FlowStatement(line: Int, text: String, depth: Int, body: List[FlowStatement] = Nil, otherwise: List[FlowStatement] = Nil,
    kind: FlowKind = FlowKind.Process, elseLine: Option[Int] = None, endLine: Option[Int] = None)

/** Reads the statements of a text from its Parsed tree as [[FlowStatement]]s: sequences, decisions, loops and
  * definitions only. Other control flow (`break`, `try`, `switch`, …), unreadable code and, for Python, parts reading
  * leaves unsupported make the text unreadable as such.
  */
private[conversion] object ControlFlow {
  private final class Unsupported extends RuntimeException

  private val wrapperHeader = "class Fragment {\n"

  /** A Java program of classes, one class, or class members on their own (read inside a wrapper class, one line above
    * the text), as written ([[ProgrammingStateConverter.source]], so lines stay where they are typed). Library classes
    * are left out; whether a statement is supported is a matter of its syntax ([[JavaUnsupported]]).
    */
  def java(source: String): Option[List[FlowStatement]] = try {
    val wrapped = ProgrammingStateConverter.source(source, AppLanguage.Java).declarations.classes.isEmpty
    val text = if wrapped then wrapperHeader + source + "\n}" else source
    val view = ProgrammingStateConverter.source(text, AppLanguage.Java)
    val statements = view.parsed match {
      case ParsedProgram.Java(read) => javaStatements(text, view.declarations, read.program.classDefinitions.head)
      case ParsedProgram.Python(_) | ParsedProgram.Arduino(_) => throw Unsupported()
    }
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
      case unsupported if JavaUnsupported.statement(unsupported).nonEmpty => throw Unsupported()
      case _: JavaUnparsable[?] | _: JavaBreak[?] | _: JavaContinue[?] | _: JavaTry[?] | _: JavaDoWhile[?] |
           _: JavaForEach[?] | _: JavaSwitch[?] | _: JavaYield[?] => throw Unsupported()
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

  /** A program of one Python module depending on `dependencies`: its state ([[ProgrammingStateConverter.readState]])
    * read to the shared tree decides support; the text as written ([[ProgrammingStateConverter.source]], so lines stay
    * where they are typed, unreadable lines unsupported) supplies the statements, their lines and their code (comments
    * aside). Library definitions are blanked before parsing, so they are left out.
    */
  def python(source: String, dependencies: Set[BeDependency]): Option[List[FlowStatement]] = try {
    val view = ProgrammingStateConverter.source(source, AppLanguage.Python)
    val supported = view.unreadable.isEmpty && ProgrammingStateConverter.readState(source, AppLanguage.Python, dependencies).toOption
      .flatMap(state => ProgrammingStateConverter.toBeExpression(state).toOption).exists(_.expression.subtree.forall {
        case _: BeExpressionUnparsable | _: BeExpressionUnsupported => false
        case _ => true
      })
    Option(view.parsed).collect {
      case ParsedProgram.Python(read) if supported =>
        val module = read.program.globalCode.head
        PythonStatements(read.textOf(module), view).items(module.statements, 0)
    }
  } catch {
    case NonFatal(_) => None
  }

  /** Statements of the Parsed tree read from `text` at their lines, labelled with their code as `view` reads it. */
  private final class PythonStatements(text: String, view: SourceView) {
    private val lineOf = SourceLines(text)

    def items(nodes: Seq[PythonStatement[Parsed]], depth: Int): List[FlowStatement] = nodes.toList.flatMap(position(_, depth))

    private def code(start: Int, end: Int): String =
      PythonSourceText.withNormalizedLineEndingsAndTabs(view.code(start, end)).trim

    /** The first line within `[start, end)` whose code satisfies `test`: the offset of its first non-blank character. */
    private def firstLine(start: Int, end: Int)(test: String => Boolean): Option[Int] = {
      val part = text.substring(start, end)
      part.linesWithSeparators.scanLeft(start)(_ + _.length).zip(part.linesIterator).collectFirst {
        case (offset, line) if test(view.code(offset, offset + line.length).trim) => offset + line.indexWhere(!_.isWhitespace).max(0)
      }
    }

    /** A compound statement's header line (decorators aside) and its code up to its block. */
    private def header(node: PythonStatement[Parsed], body: PythonBlock[Parsed]): (Int, String) = {
      val start = firstLine(node.span.start, body.span.start)(!_.startsWith("@")).getOrElse(node.span.start)
      (lineOf.line(start), code(start, body.span.start))
    }

    private def compound(node: PythonStatement[Parsed], body: PythonBlock[Parsed], depth: Int, kind: FlowKind): List[FlowStatement] = {
      val (line, label) = header(node, body)
      List(FlowStatement(line, label, depth, items(body.statements, depth + 1), kind = kind, endLine = end(body)))
    }

    /** The last line of a block's last statement, comments aside. */
    private def end(block: PythonBlock[Parsed]): Option[Int] =
      block.statements.filterNot(_.isInstanceOf[PythonComment[?]]).lastOption.map(_.span.endLine)

    private def position(node: PythonStatement[Parsed], depth: Int): List[FlowStatement] = node match {
      case _: PythonComment[Parsed] => Nil
      case PythonIf(_, _, yes, elseBlock) =>
        val (line, label) = header(node, yes)
        val (elseLine, otherwise) = elseBlock.fold((Option.empty[Int], List.empty[FlowStatement])) { branch =>
          // An elif is the nested decision itself; only a physical else has a line of its own.
          if text.startsWith("elif", branch.span.start) then (None, items(branch.statements, depth))
          else (firstLine(yes.span.end, branch.span.start)(_.startsWith("else")).map(lineOf.line), items(branch.statements, depth + 1))
        }
        List(FlowStatement(line, label, depth, items(yes.statements, depth + 1), otherwise, FlowKind.Decision, elseLine,
          elseBlock.fold(end(yes))(end)))
      case PythonWhile(_, _, body, None) => compound(node, body, depth, FlowKind.Loop)
      case PythonFor(_, _, _, body, None, _) => compound(node, body, depth, FlowKind.Loop)
      case function: PythonFunctionDef[Parsed] => compound(node, function.body, depth, FlowKind.Function)
      case owner: PythonClassDef[Parsed] => compound(node, owner.body, depth, FlowKind.Class)
      case _: PythonBreak[Parsed] | _: PythonContinue[Parsed] => throw Unsupported()
      case other if other.children.exists(_.isInstanceOf[PythonBlock[?]]) => throw Unsupported()
      case _ => List(FlowStatement(node.span.startLine, code(node.span.start, node.span.end), depth))
    }
  }
}
