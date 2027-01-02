package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSourcePlaceholder}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceIdentity, SourceSpan}
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** The diagnostics of a Java or Python module's text, as the conversion API reads it: uses of unknown names, unreadable
  * statements, redeclared Java locals, functions defined again, then what reading and binding cannot represent.
  */
object ReadingDiagnostics {
  /** The diagnostics of `module`'s text: the uses of the dotted `paths` (unknown calls and attributes,
    * [[ProgrammingStateConverter.uses]]), for Java also its unreadable statements and redeclared locals
    * ([[ProgrammingStateConverter.redeclaredLocals]]), and functions defined again
    * ([[ProgrammingStateConverter.redefinedFunctions]]), in source order; then the parts reading keeps unsupported or
    * unreadable ([[ProgrammingStateConverter.unsupported]]), each once; then the placeholders binding made where
    * reading had a supported form ([[bound]]). None for other languages.
    */
  def of(module: SingleModule, paths: Set[Seq[String]]): Seq[Diagnostic] = {
    val (state, text) = (module.state, module.text)

    def at(span: SourceSpan) = Some(CodeLocation(module.module.id, span))

    val uses = ProgrammingStateConverter.uses(state, paths).map((path, span) => span -> Diagnostic.unknownName(path.mkString("."), at(span)))
    val redefined = ProgrammingStateConverter.redefinedFunctions(state).map((name, span) => span -> Diagnostic.redefined(name, at(span)))
    val syntax = module.associatedLanguage match {
      case AppLanguage.Java =>
        val unreadable = ProgrammingStateConverter.source(text, AppLanguage.Java).unreadable.map(span =>
          span -> Diagnostic.unreadable(span.text(text).trim.linesIterator.nextOption().getOrElse(""), at(span)))
        val redeclared = ProgrammingStateConverter.redeclaredLocals(state).map((name, span) => span -> Diagnostic.redeclared(name, at(span)))
        Some((unreadable ++ uses ++ redeclared ++ redefined).sortBy(_._1.start).map(_._2))
      case AppLanguage.Python => Some((uses ++ redefined).sortBy(_._1.start).map(_._2))
      case _ => None
    }
    syntax.fold(Nil) { found =>
      val known = (found ++ ProgrammingStateConverter.unsupported(state)).distinct
      known ++ ProgrammingStateConverter.read(state).toOption.toSeq.flatMap(read => bound(read.sourceOrigins, known))
    }
  }

  /** Placeholders that binding made where the neutral model had a supported form, such as indexing a value that is
    * not known to be a list, at the source spans binding recorded for them; places `known` already marks are skipped, and
    * parts it names more closely than at their statement (`x.limit`, whose `x` is an unknown name). One known only to be
    * in a statement, whose place it shares, is at the point where that statement starts: it names a line and no code.
    */
  private def bound(origins: Map[SourceIdentity[BeExpression], CodeLocation], known: Seq[Diagnostic]): Seq[Diagnostic] = {
    val marked = known.flatMap(_.location).toSet

    def within(inner: CodeLocation, outer: CodeLocation) =
      inner.module == outer.module && inner.span.start >= outer.span.start && inner.span.end <= outer.span.end

    /** The dotted path `subject` starts with: `x`, `limit` of `x.limit()`. */
    def path(subject: String): Seq[String] = subject.takeWhile(c => SourceNames.namePart(c) || c == '.').split('.').toSeq

    def namedCloser(found: Diagnostic, location: CodeLocation) = known.exists(other =>
      (other.kind == found.kind || path(found.subject).startsWith(path(other.subject))) && other.location.exists(within(_, location)))

    val statements = origins.toSeq.collect { case (identity, location) if !identity.value.isInstanceOf[BeSourcePlaceholder] => location }.toSet

    def place(location: CodeLocation) = if statements(location) then location.start else location

    origins.toSeq.map((identity, location) => identity.value -> location).collect { case (unsupported: BeExpressionUnsupported, location) if !marked(location) =>
        Diagnostic.unsupported(unsupported.originalSource, Some(location), unsupported.reason)
      }.filterNot(found => found.location.exists(namedCloser(found, _)))
      .map(found => found.copy(location = found.location.map(place))).distinct.sortBy(_.location.map(_.span.start))
  }
}
