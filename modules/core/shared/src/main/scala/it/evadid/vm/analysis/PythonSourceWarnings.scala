package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased.SingleModule

object PythonSourceWarnings {
  /** The uses of the dotted `paths` in the Python module `module`'s text ([[ProgrammingStateConverter.uses]]), then its
    * unreadable and unsupported parts ([[ParsedSourceWarnings.located]]).
    */
  def of(module: SingleModule, paths: Set[Seq[String]]): Seq[SourceWarning] =
    if module.associatedLanguage != AppLanguage.Python then Nil
    else ParsedSourceWarnings.located(module, ProgrammingStateConverter.uses(module.state, paths).map((path, span) =>
      ParsedSourceWarnings.at(module.text, SourceWarning.Kind.UnknownDependency, path.mkString("."), span)))
}
