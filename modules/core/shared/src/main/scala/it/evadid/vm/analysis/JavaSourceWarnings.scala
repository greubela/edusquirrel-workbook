package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Locates uses of unknown dependencies, unreadable statements, redeclared locals and unsupported parts of a Java text,
  * as the conversion API reads them.
  */
object JavaSourceWarnings {
  /** The uses of the dotted `paths` (unknown calls and attributes, [[ProgrammingStateConverter.uses]]) and the
    * unreadable statements and redeclared locals ([[ProgrammingStateConverter.redeclaredLocals]]) of the Java `state`'s
    * text in source order, then what reading cannot represent
    * ([[ParsedSourceWarnings.located]]).
    */
  def of(state: ProgrammingStateInternalRepresentation, paths: Set[Seq[String]]): Seq[SourceWarning] =
    if state.associatedLanguage != AppLanguage.Java then Nil
    else {
      val text = state.text
      val unreadable = ProgrammingStateConverter.source(text, AppLanguage.Java).unreadable.map(span =>
        span -> ParsedSourceWarnings.at(text, SourceWarning.Kind.Unreadable, span.text(text).trim.linesIterator.nextOption().getOrElse(""), span))
      val uses = ProgrammingStateConverter.uses(state.raw, paths).map((path, span) =>
        span -> ParsedSourceWarnings.at(text, SourceWarning.Kind.UnknownDependency, path.mkString("."), span))
      val redeclared = ProgrammingStateConverter.redeclaredLocals(state.raw).map((name, span) =>
        span -> ParsedSourceWarnings.at(text, SourceWarning.Kind.Redeclared, name, span))
      ParsedSourceWarnings.located(state, (unreadable ++ uses ++ redeclared).sortBy(_._1.start).map(_._2))
    }
}
