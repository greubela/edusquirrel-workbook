package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.conversion.{ControlFlow, FlowKind, FlowStatement, ProgrammingStateConverter, SourceView}
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.conversion.layer.Phase.Parsed
import scala.util.control.NonFatal

/** Python's statements as a flowchart's ([[ControlFlow]]). */
private[conversion] object PythonControlFlow {
  /** A program of one Python module depending on `dependencies`: its state ([[ProgrammingStateConverter.readState]])
    * read to the shared tree decides support; the text as written ([[ProgrammingStateConverter.source]], so lines stay
    * where they are typed, unreadable lines unsupported) supplies the statements, their lines and their code (comments
    * and imports aside, which do no step).
    */
  def apply(source: String, dependencies: Set[BeDependency]): Option[List[FlowStatement]] = try {
    val view = ProgrammingStateConverter.source(source, AppLanguage.Python)
    val supported = view.unreadable.isEmpty && ProgrammingStateConverter.readState(source, AppLanguage.Python, dependencies).toOption
      .flatMap(state => ProgrammingStateConverter.toBeExpression(state).toOption).exists(_.expression.subtree.forall {
        case _: BeExpressionUnparsable | _: BeExpressionUnsupported => false
        case _ => true
      })
    view.parsed.of(PythonFrontend).filter(_ => supported).map { read =>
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
      case _: PythonComment[Parsed] | _: PythonImport[Parsed] | _: PythonImportFrom[Parsed] => Nil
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
      case _: PythonBreak[Parsed] | _: PythonContinue[Parsed] | _: PythonRaise[Parsed] => throw ControlFlow.Unsupported()
      case other if other.children.exists(_.isInstanceOf[PythonBlock[?]]) => throw ControlFlow.Unsupported()
      case _ => List(FlowStatement(node.span.startLine, code(node.span.start, node.span.end), depth))
    }
  }
}
