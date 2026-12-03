package it.evadid.vm.analysis

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.parsing.source.PythonSource
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.pythoncode.{PythonAssignment, PythonAstElement, PythonAttribute, PythonCall, PythonExpression, PythonName}

object PythonSourceWarnings {
  /** The uses of the dotted `paths` and the unsupported parts of `source`, read as a program depending on `dependencies`. */
  def of(source: PythonSource, paths: Set[Seq[String]], dependencies: Set[BeDependency]): Seq[SourceWarning] = {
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
      } yield ParsedSourceWarnings.at(source.source, SourceWarning.Kind.UnknownDependency, names.mkString("."), callee.span) +: rest.flatMap(visit)
      unknown.getOrElse(children(node).flatMap(visit))
    }
    val known = (visit(source.syntax) ++ ParsedSourceWarnings.of(source.source, source.neutral)).distinct
    known ++ ParsedSourceWarnings.bound(source.source, source.parsed(dependencies).sourceOrigins, known)
  }
}
