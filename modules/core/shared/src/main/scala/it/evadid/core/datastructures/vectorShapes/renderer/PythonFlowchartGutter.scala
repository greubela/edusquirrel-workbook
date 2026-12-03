package it.evadid.core.datastructures.vectorShapes.renderer

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.conversion.{ParsedProgram, ProgrammingStateConverter, SourceView}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.pythoncode.*
import it.evadid.vm.conversion.layer.SourceLines

import scala.util.control.NonFatal

/** Places Python statements on source lines for a [[FlowchartGutter]] chart, read through the conversion API: reading
  * to the shared tree decides support, the Parsed tree supplies the statements, their lines and their code as written
  * (comments aside). The chart stays empty unless it describes the source exactly: every statement is supported and no
  * two charted statements share a line. Library definitions are blanked before parsing, so they are not charted.
  */
object PythonFlowchartGutter {
  import FlowchartGutter.{Chart, Positioned, build, empty}

  def fromPython(source: String): Chart = parseChart(source).getOrElse(empty)

  private final class Unsupported extends RuntimeException

  /** Reads exactly `source`. `None` means the program is incomplete or unsupported. */
  private def parseChart(source: String): Option[Chart] = try {
    val raw = ProgrammingStateConverter.readText(source, SourceKind.PythonModule)
    val supported = ProgrammingStateConverter.toBeExpression(raw).toOption.exists(_.expression.subtree.forall {
      case _: BeExpressionUnparsable | _: BeExpressionUnsupported => false
      case _ => true
    })
    ProgrammingStateConverter.parse(raw).toOption.collect {
      case ParsedProgram.Python(read) if supported =>
        val module = read.program.globalCode.head
        val text = read.textOf(module)
        Positions(text, ProgrammingStateConverter.source(text, AppLanguage.Python)).items(module.statements, 0)
    }.flatMap { statements =>
      def lines(items: List[Positioned]): List[Int] = items.flatMap(item => item.line :: lines(item.body) ::: lines(item.otherwise))
      val all = lines(statements)
      Option.when(all.distinct.size == all.size)(build(statements))
    }
  } catch {
    case NonFatal(_) => None
  }

  /** Statements of the Parsed tree read from `text` at their lines, labelled with their code as `view` reads it. */
  private final class Positions(text: String, view: SourceView) {
    private val lineOf = SourceLines(text)

    def items(nodes: Seq[PythonStatement[Parsed]], depth: Int): List[Positioned] = nodes.toList.flatMap(position(_, depth))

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

    private def compound(node: PythonStatement[Parsed], body: PythonBlock[Parsed], depth: Int, kind: String): List[Positioned] = {
      val (line, label) = header(node, body)
      List(Positioned(line, label, depth, items(body.statements, depth + 1), kind = kind))
    }

    private def position(node: PythonStatement[Parsed], depth: Int): List[Positioned] = node match {
      case _: PythonComment[Parsed] => Nil
      case PythonIf(_, _, yes, elseBlock) =>
        val (line, label) = header(node, yes)
        val (elseLine, otherwise) = elseBlock.fold((Option.empty[Int], List.empty[Positioned])) { branch =>
          // An elif is the nested decision itself; only a physical else has a line of its own.
          if text.startsWith("elif", branch.span.start) then (None, items(branch.statements, depth))
          else (firstLine(yes.span.end, branch.span.start)(_.startsWith("else")).map(lineOf.line), items(branch.statements, depth + 1))
        }
        List(Positioned(line, label, depth, items(yes.statements, depth + 1), otherwise, "decision", elseLine))
      case PythonWhile(_, _, body, None) => compound(node, body, depth, "loop")
      case PythonFor(_, _, _, body, None, _) => compound(node, body, depth, "loop")
      case function: PythonFunctionDef[Parsed] => compound(node, function.body, depth, "function")
      case owner: PythonClassDef[Parsed] => compound(node, owner.body, depth, "class")
      case _: PythonBreak[Parsed] | _: PythonContinue[Parsed] => throw Unsupported()
      case other if other.children.exists(_.isInstanceOf[PythonBlock[?]]) => throw Unsupported()
      case _ => List(Positioned(node.span.startLine, code(node.span.start, node.span.end), depth))
    }
  }
}
