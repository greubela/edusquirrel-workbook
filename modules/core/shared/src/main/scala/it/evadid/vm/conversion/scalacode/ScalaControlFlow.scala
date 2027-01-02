package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.{ControlFlow, FlowKind, FlowStatement, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.{ParsedAstElement, UnparsableAstElement}
import it.evadid.vm.conversion.layer.Phase.Parsed
import scala.util.control.NonFatal

/** Scala's statements as a flowchart's ([[ControlFlow]]). */
private[conversion] object ScalaControlFlow {
  /** A Scala file, or class members on their own, as written ([[ProgrammingStateConverter.source]], so lines stay where they
    * are typed).
    */
  def apply(source: String): Option[List[FlowStatement]] = try {
    ProgrammingStateConverter.source(source, AppLanguage.Scala).parsed.of(ScalaFrontend).flatMap(_.program.globalCode.headOption)
      .map(unit => items(source, unit.statements, 0))
  } catch {
    case NonFatal(_) => None
  }

  private def items(source: String, nodes: Seq[ScalaStatement[Parsed]], depth: Int): List[FlowStatement] = {
    def line(node: ParsedAstElement) = node.span.startLine

    def text(node: ParsedAstElement) = source.linesIterator.drop(line(node) - 1).nextOption().getOrElse("").trim

    def nested(nodes: Seq[ScalaStatement[Parsed]]) = items(source, nodes, depth + 1)

    def holding(node: ScalaStatement[Parsed], body: Seq[ScalaStatement[Parsed]], kind: FlowKind) =
      FlowStatement(line(node), text(node), depth, nested(body), kind = kind, endLine = Option.when(kind != FlowKind.Class)(node.span.endLine))

    nodes.toList.flatMap {
      case _: ScalaComment[?] | _: ScalaImport[?] | _: ScalaPackage[?] => Nil
      case _: UnparsableAstElement | _: ScalaOtherStatement[?] | _: ScalaTry[?] | _: ScalaThrow[?] | _: ScalaBlockStatement[?] => throw ControlFlow.Unsupported()
      case owner: ScalaClassDef[Parsed] => List(holding(owner, owner.members, FlowKind.Class))
      case function: ScalaFunctionDef[Parsed] => List(holding(function, function.statements, FlowKind.Function))
      case ScalaIf(origin, condition, thenBlock, elseBlock) =>
        val (elseLine, otherwise) = elseBlock.fold((Option.empty[Int], List.empty[FlowStatement])) { branch =>
          branch.statements match {
            // `else if` is the nested decision itself, like Python's elif.
            case Vector(nested: ScalaIf[Parsed]) if nested.span.start == branch.span.start => (None, items(source, Vector(nested), depth))
            case statements => (Some(line(branch)), nested(statements))
          }
        }
        List(FlowStatement(origin.location.span.startLine, source.linesIterator.drop(origin.location.span.startLine - 1).nextOption().getOrElse("").trim, depth,
          nested(thenBlock.statements), otherwise, FlowKind.Decision, elseLine, Some(origin.location.span.endLine)))
      case loop: ScalaWhile[Parsed] => List(holding(loop, loop.body.statements, FlowKind.Loop))
      // A for over several collections or with conditions holds more decisions than its one line shows.
      case loop: ScalaFor[Parsed] if loop.generators.size == 1 && loop.generators.forall(_.guards.isEmpty) => List(holding(loop, loop.body.statements, FlowKind.Loop))
      case _: ScalaFor[Parsed] => throw ControlFlow.Unsupported()
      case other => List(FlowStatement(line(other), text(other), depth))
    }
  }
}
