package it.evadid.vm.analysis

import it.evadid.vm.parsing.source.PythonSource
import it.evadid.vm.pipeline.pythoncode.{PythonAssignment, PythonAstElement, PythonAttribute, PythonCall, PythonExpression, PythonName}

object PythonSourceWarnings {
  def of(source: PythonSource, paths: Set[Seq[String]]): Seq[SourceWarning] = {
    def children(node: PythonAstElement) = node.children.collect { case child: PythonAstElement => child }
    def path(node: PythonAstElement): Option[Seq[String]] = node match {
      case PythonName(_, name) => Some(Seq(name))
      case PythonAttribute(_, receiver, name) => path(receiver).map(_ :+ name)
      case _ => None
    }
    def visit(node: PythonAstElement): Seq[SourceWarning] = {
      val use: Option[(PythonExpression, Seq[PythonAstElement])] = node match {
        case PythonCall(_, callee, arguments) => Some((callee, arguments))
        case PythonAssignment(_, target, _, value) => Some((target, value.toSeq))
        case access: PythonAttribute => Some((access, Seq.empty))
        case _ => None
      }
      val unknown = for {
        (callee, rest) <- use
        names <- path(callee) if paths(names)
      } yield ParsedSourceWarnings.at(source.source, SourceWarning.Kind.UnknownDependency, names.mkString("."), callee.span) +: rest.flatMap(visit)
      unknown.getOrElse(children(node).flatMap(visit))
    }
    val known = (visit(source.syntax) ++ ParsedSourceWarnings.of(source.source, source.neutral)).distinct
    known ++ ParsedSourceWarnings.bound(source.source, source.parsed().details.sourceOrigins, known)
  }
}
