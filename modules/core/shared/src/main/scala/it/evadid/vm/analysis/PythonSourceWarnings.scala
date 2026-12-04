package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

object PythonSourceWarnings {
  /** The uses of the dotted `paths` in the Python `state`'s text ([[ProgrammingStateConverter.uses]]), then its
    * unreadable and unsupported parts ([[ParsedSourceWarnings.located]]).
    */
  def of(state: ProgrammingStateInternalRepresentation, paths: Set[Seq[String]]): Seq[SourceWarning] =
    if state.associatedLanguage != AppLanguage.Python then Nil
    else ParsedSourceWarnings.located(state, ProgrammingStateConverter.uses(state.raw, paths).map((path, span) =>
      ParsedSourceWarnings.at(state.text, SourceWarning.Kind.UnknownDependency, path.mkString("."), span)))
}
