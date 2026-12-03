package it.evadid.vm.analysis

import it.evadid.vm.conversion.{ParsedProgram, Pipelines, ProgrammingStateConverter, ReadProgram}
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.layer.{GenericAstElement, SourceProgram}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import it.evadid.vm.conversion.javacode.*

/** Locates uses of unknown dependencies and unreadable statements with the spans of the syntax tree and the lowering. */
object JavaSourceWarnings {
  /** The uses of the dotted `paths` (unknown calls and attributes) and the unreadable statements of the Java `state`'s
    * text, read from its Parsed tree and the reading route (bound to the state's dependencies).
    */
  def of(state: ProgrammingStateInternalRepresentation, paths: Set[Seq[String]]): Seq[SourceWarning] = state.parsed match {
    case ParsedProgram.Java(read) => of(state.text, read, ProgrammingStateConverter.read(state.raw).toOption, paths)
    case ParsedProgram.Python(_) => Nil
  }

  private def of(text: String, read: SourceProgram[JavaCompilationUnit[Parsed]], bound: Option[ReadProgram],
      paths: Set[Seq[String]]): Seq[SourceWarning] = {
    def warning(kind: SourceWarning.Kind, subject: String, span: SourceSpan) = ParsedSourceWarnings.at(text, kind, subject, span)
    // A use is marked as a whole: its receivers (`System.out2` in `System.out2.println`) are not visited.
    def visit(node: GenericAstElement): Seq[SourceWarning] = (node, useOf(node)) match {
      case (unreadable: JavaUnparsable[?], _) =>
        Seq(warning(SourceWarning.Kind.Unreadable, unreadable.span.text(text).trim.linesIterator.nextOption().getOrElse(""), unreadable.span))
      case (_, Some((path, span, rest))) if paths(path) =>
        warning(SourceWarning.Kind.UnknownDependency, path.mkString("."), span) +: rest.flatMap(visit)
      case _ => node.children.flatMap(visit)
    }
    val syntaxWarnings = read.program.classDefinitions.flatMap(visit)
    val adapterWarnings = Pipelines.java.fromParsed(read).toEither.fold(error => error.error.span.toSeq.map(span =>
      ParsedSourceWarnings.at(text, SourceWarning.Kind.Unsupported,
        span.text(text).trim.linesIterator.nextOption().getOrElse(""), span)), ParsedSourceWarnings.of(text, _))
    val known = (syntaxWarnings ++ adapterWarnings).distinct
    known ++ bound.toSeq.flatMap(parsed => ParsedSourceWarnings.bound(text, parsed.sourceOrigins, known))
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
