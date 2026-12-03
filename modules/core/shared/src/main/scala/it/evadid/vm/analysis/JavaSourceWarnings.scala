package it.evadid.vm.analysis

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.parsing.source.{JavaSource, SourceLines, SourceSpan}
import it.evadid.vm.conversion.layer.GenericAstElement
import it.evadid.vm.conversion.javacode.*

/** Locates uses of unknown dependencies and unreadable statements with the spans of the syntax tree and the lowering. */
object JavaSourceWarnings {
  /** The uses of the dotted `paths` (unknown calls and attributes) and the unreadable statements of `source`, read as a
    * program depending on `dependencies`.
    */
  def of(source: JavaSource, paths: Set[Seq[String]], dependencies: Set[BeDependency]): Seq[SourceWarning] = {
    def warning(kind: SourceWarning.Kind, subject: String, span: SourceSpan) = ParsedSourceWarnings.at(source.source, kind, subject, span)
    // A use is marked as a whole: its receivers (`System.out2` in `System.out2.println`) are not visited.
    def visit(node: GenericAstElement): Seq[SourceWarning] = (node, useOf(node)) match {
      case (unreadable: JavaUnparsable[?], _) =>
        Seq(warning(SourceWarning.Kind.Unreadable, unreadable.span.text(source.source).trim.linesIterator.nextOption().getOrElse(""), unreadable.span))
      case (_, Some((path, span, rest))) if paths(path) =>
        warning(SourceWarning.Kind.UnknownDependency, path.mkString("."), span) +: rest.flatMap(visit)
      case _ => node.children.flatMap(visit)
    }
    val syntaxWarnings = visit(source.syntax)
    val adapterWarnings = source.neutral.fold(error => error.error.span.toSeq.map(span =>
      ParsedSourceWarnings.at(source.source, SourceWarning.Kind.Unsupported,
        span.text(source.source).trim.linesIterator.nextOption().getOrElse(""), span)), ParsedSourceWarnings.of(source.source, _))
    val known = (syntaxWarnings ++ adapterWarnings).distinct
    known ++ source.parsed(dependencies).toOption.toSeq.flatMap(parsed => ParsedSourceWarnings.bound(source.source, parsed.sourceOrigins, known))
  }

  /** The used path of a call (its callee), an assignment (its target) or an attribute read, with the rest to visit. */
  private def useOf(node: GenericAstElement): Option[(Seq[String], SourceSpan, Seq[GenericAstElement])] = node match {
    case JavaMethodCall(_, receiver, name, arguments, callee, _) => receiver.fold(Some(Seq.empty[String]))(pathOf).map(path => (path :+ name, callee, arguments))
    case JavaAssignment(_, target, value) => pathOf(target).map(path => (path, target.span, Seq(value)))
    case access: JavaFieldAccess[?] => pathOf(access).map(path => (path, access.span, Nil))
    case _ => None
  }

  private def pathOf(expression: JavaExpression[?]): Option[Seq[String]] = expression match {
    case JavaName(_, name) => Some(Seq(name))
    case JavaThis(_) => Some(Seq("this"))
    case JavaFieldAccess(_, receiver, name) => pathOf(receiver).map(_ :+ name)
    case _ => None
  }
}
