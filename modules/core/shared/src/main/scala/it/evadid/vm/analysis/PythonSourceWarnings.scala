package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

object PythonSourceWarnings {
  /** The uses of the dotted `paths` in the Python module `module`'s text ([[ProgrammingStateConverter.uses]]) and its
    * functions defined again ([[ProgrammingStateConverter.redefinedFunctions]]) in source order, then its unreadable and
    * unsupported parts ([[ParsedSourceWarnings.located]]).
    */
  def of(module: SingleModule, paths: Set[Seq[String]]): Seq[SourceWarning] =
    if module.associatedLanguage != AppLanguage.Python then Nil
    else {
      val uses = ProgrammingStateConverter.uses(module.state, paths).map((path, span) =>
        span -> ParsedSourceWarnings.at(module.text, SourceWarning.Kind.UnknownDependency, path.mkString("."), span))
      val redefined = ProgrammingStateConverter.redefinedFunctions(module.state).map((name, span) =>
        span -> ParsedSourceWarnings.at(module.text, SourceWarning.Kind.Redefined, name, span))
      ParsedSourceWarnings.located(module, (uses ++ redefined).sortBy(_._1.start).map(_._2))
    }
}
