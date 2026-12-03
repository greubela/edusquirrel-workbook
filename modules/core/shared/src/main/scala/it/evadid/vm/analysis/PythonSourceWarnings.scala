package it.evadid.vm.analysis

import it.evadid.vm.conversion.{ParsedProgram, Pipelines, ProgrammingStateConverter, ReadProgram}
import it.evadid.vm.conversion.layer.SourceProgram
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.pythoncode.{PythonAssignment, PythonAstElement, PythonAttribute, PythonCall, PythonExpression, PythonModule, PythonName}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

object PythonSourceWarnings {
  /** The uses of the dotted `paths` and the unsupported parts of the Python `state`'s text, read from its Parsed tree
    * and the reading route (bound to the state's dependencies).
    */
  def of(state: ProgrammingStateInternalRepresentation, paths: Set[Seq[String]]): Seq[SourceWarning] = state.parsed match {
    case ParsedProgram.Python(read) => of(state.text, read, ProgrammingStateConverter.read(state.raw).toOption, paths)
    case ParsedProgram.Java(_) => Nil
  }

  private def of(text: String, read: SourceProgram[PythonModule[Parsed]], bound: Option[ReadProgram], paths: Set[Seq[String]])
      : Seq[SourceWarning] = {
    def children(node: PythonAstElement[Parsed]) = node.children.collect { case child: PythonAstElement[Parsed] @unchecked => child }
    def path(node: PythonAstElement[Parsed]): Option[Seq[String]] = node match {
      case PythonName(_, name) => Some(Seq(name))
      case PythonAttribute(_, receiver, name) => path(receiver).map(_ :+ name)
      case _ => None
    }
    def visit(node: PythonAstElement[Parsed]): Seq[SourceWarning] = {
      val use: Option[(PythonExpression[Parsed], Seq[PythonAstElement[Parsed]])] = node match {
        case PythonCall(_, callee, arguments) => Some((callee, arguments))
        case PythonAssignment(_, target, _, value) => Some((target, value.toSeq))
        case access: PythonAttribute[Parsed] => Some((access, Seq.empty))
        case _ => None
      }
      val unknown = for {
        (callee, rest) <- use
        names <- path(callee) if paths(names)
      } yield ParsedSourceWarnings.at(text, SourceWarning.Kind.UnknownDependency, names.mkString("."), callee.span) +: rest.flatMap(visit)
      unknown.getOrElse(children(node).flatMap(visit))
    }
    val known = (read.program.globalCode.flatMap(visit) ++ Pipelines.python.fromParsed(read).toOption.toSeq.flatMap(ParsedSourceWarnings.of(text, _))).distinct
    known ++ bound.toSeq.flatMap(parsed => ParsedSourceWarnings.bound(text, parsed.sourceOrigins, known))
  }
}
