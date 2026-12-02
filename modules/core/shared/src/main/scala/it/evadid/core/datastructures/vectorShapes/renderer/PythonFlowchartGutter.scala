package it.evadid.core.datastructures.vectorShapes.renderer

import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.parsing.source.{PythonLineStructured, SourceParsing}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.pythoncode.*
import it.evadid.vm.conversion.layer.Children

import scala.util.control.NonFatal

/** Places Python statements on source lines for a [[FlowchartGutter]] chart, from one [[SourceParsing]] result: the
  * conversion (step 3) decides support, the syntax tree (step 2) supplies statements and the logical lines (step 1)
  * their physical rows.
  */
object PythonFlowchartGutter {
  import FlowchartGutter.{Chart, Positioned, build, empty}

  def fromPython(source: String): Chart = parseChart(source).getOrElse(empty)

  /** Parses exactly `source`. `None` means the program is incomplete or unsupported. */
  private def parseChart(source: String): Option[Chart] = try {
    val parsed = SourceParsing.parse(source, SourceLanguage.Python)
    val expressions = parsed.parsed().program.fullProgram.subtree
    if (expressions.exists {
      case _: BeExpressionUnparsable | _: BeExpressionUnsupported => true
      case _ => false
    }) None
    else {
      // Statements consume code rows in order; comment-only and blank rows stay without nodes. Rows come from the
      // same masked text the syntax tree was read from, so library definitions have neither.
      val rows = SourceParsing.parse(normalized(parsed.structured.masked), SourceLanguage.Python).structured.codeLines
      val classes = parsed.declarations.classes.map(value => value.span.startLine -> value).toMap
      val functions = parsed.declarations.allFunctions.map(value => value.span.startLine -> value).toMap
      val children = Children[PythonAstElement[Parsed]]
      def statements(node: PythonStatement[Parsed]): Seq[PythonStatement[Parsed]] = children.children(node).collect {
        case block: PythonBlock[Parsed] => block.statements
      }.flatten
      def row(cursor: Int): PythonLineStructured = rows.lift(cursor).getOrElse(throw IllegalArgumentException("Cannot align statement to source"))
      def startsWith(cursor: Int, keyword: String): Boolean = rows.lift(cursor).exists(next => keywordOf(next.code) == keyword)
      def body(statements: Seq[PythonStatement[Parsed]], depth: Int, cursor: Int): (List[Positioned], Int) =
        statements.foldLeft((List.empty[Positioned], cursor)) { case ((done, current), statement) =>
          val (items, next) = position(statement, depth, current)
          (done ++ items, next)
        }
      def position(statement: PythonStatement[Parsed], depth: Int, cursor: Int): (List[Positioned], Int) = statement match {
        case _: PythonComment[Parsed] => (Nil, cursor)
        case _: PythonBreak[Parsed] | _: PythonContinue[Parsed] | _: PythonTry[Parsed] =>
          throw IllegalArgumentException("Unsupported control-flow statement")
        case PythonIf(_, _, yes, elseBlock) =>
          val no = elseBlock.fold(Vector.empty[PythonStatement[Parsed]])(_.statements)
          val (thenBody, afterThen) = body(yes.statements, depth + 1, cursor + 1)
          // An elif is the nested decision itself; only a physical else consumes a row.
          val (elseLine, otherwise, next) =
            if startsWith(afterThen, "elif") then {
              val (nested, after) = body(no, depth, afterThen)
              (None, nested, after)
            } else if startsWith(afterThen, "else") then {
              val (elseBody, after) = body(no, depth + 1, afterThen + 1)
              (Some(row(afterThen).row), elseBody, after)
            } else (None, Nil, afterThen)
          (List(Positioned(row(cursor).row, row(cursor).code, depth, thenBody, otherwise, "decision", elseLine)), next)
        case loop @ (_: PythonWhile[Parsed] | _: PythonFor[Parsed]) =>
          val statements = loop match {
            case value: PythonWhile[Parsed] => value.body.statements
            case value: PythonFor[Parsed] => value.body.statements
          }
          val (items, next) = body(statements, depth + 1, cursor + 1)
          (List(Positioned(row(cursor).row, row(cursor).code, depth, items, kind = "loop")), next)
        case definition if functions.contains(definition.span.startLine) =>
          val header = cursor + functions(definition.span.startLine).decorators.size
          val (items, next) = body(statements(definition), depth + 1, header + 1)
          (List(Positioned(row(header).row, row(header).code, depth, items, kind = "function")), next)
        case definition if classes.contains(definition.span.startLine) =>
          val (items, next) = body(statements(definition), depth + 1, cursor + 1)
          (List(Positioned(row(cursor).row, row(cursor).code, depth, items, kind = "class")), next)
        case _ => (List(Positioned(row(cursor).row, row(cursor).code, depth)), cursor + 1)
      }
      val (positioned, consumed) = body(parsed.syntax.statements, 0, 0)
      require(consumed == rows.size, "Cannot align all source statements")
      Some(build(positioned))
    }
  } catch {
    case NonFatal(_) => None
  }

  private def normalized(source: String): String = PythonSourceText.withNormalizedLineEndingsAndTabs(source)

  private def keywordOf(code: String): String = code.trim.takeWhile(ch => ch.isLetterOrDigit || ch == '_')
}
