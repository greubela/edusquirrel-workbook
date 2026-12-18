package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceIdentity, SourceSpan}
import it.evadid.vm.diagnostics.{Diagnostic, TextRange}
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

    def at(span: SourceSpan) = TextRange.of(text, span)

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
      known ++ ProgrammingStateConverter.read(state).toOption.toSeq.flatMap(read => bound(text, read.sourceOrigins, known))
    }
  }

  /** Placeholders that binding made where the neutral model had a supported form, such as indexing a value that is
    * not known to be a list, at the source spans binding recorded for them; places `known` already marks are skipped.
    */
  private def bound(source: String, origins: Map[SourceIdentity[BeExpression], SourceSpan], known: Seq[Diagnostic]): Seq[Diagnostic] = {
    val marked = known.map(_.location).toSet
    origins.toSeq.collect { case (identity, span) if identity.value.isInstanceOf[BeExpressionUnsupported] =>
      val unsupported = identity.value.asInstanceOf[BeExpressionUnsupported]
      Diagnostic.unsupported(unsupported.originalSource, TextRange.of(source, span), unsupported.reason)
    }.filterNot(found => marked(found.location)).sortBy(found => (found.location.startLine, found.location.startColumn))
  }
}
