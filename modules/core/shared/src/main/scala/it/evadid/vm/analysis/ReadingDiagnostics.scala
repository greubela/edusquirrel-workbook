package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceIdentity, SourceSpan}
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** The diagnostics of a Java, Python or Scala module's text, as the conversion API reads it: uses of unknown names, unreadable
  * statements, redeclared Java and Scala locals, functions defined again, then what reading and binding cannot represent.
  */
object ReadingDiagnostics {
  /** The diagnostics of `module`'s text: the uses of the dotted `paths` (unknown calls and attributes,
    * [[ProgrammingStateConverter.uses]]), for Java and Scala also its unreadable statements and redeclared locals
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
      case language@(AppLanguage.Java | AppLanguage.Scala) =>
        val unreadable = ProgrammingStateConverter.source(text, language).unreadable.map(span =>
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
    * not known to be a list, at the source spans binding recorded for them; places `known` already marks are skipped.
    */
  private def bound(origins: Map[SourceIdentity[BeExpression], CodeLocation], known: Seq[Diagnostic]): Seq[Diagnostic] = {
    val marked = known.flatMap(_.location).toSet
    origins.toSeq.collect { case (identity, location) if identity.value.isInstanceOf[BeExpressionUnsupported] && !marked(location) =>
      val unsupported = identity.value.asInstanceOf[BeExpressionUnsupported]
      Diagnostic.unsupported(unsupported.originalSource, Some(location), unsupported.reason)
    }.sortBy(_.location.map(_.span.start))
  }
}
