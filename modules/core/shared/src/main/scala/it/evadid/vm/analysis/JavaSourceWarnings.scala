package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** Locates uses of unknown dependencies, unreadable statements, redeclared locals, redefined methods and unsupported
  * parts of a Java text,
  * as the conversion API reads them.
  */
object JavaSourceWarnings {
  /** The uses of the dotted `paths` (unknown calls and attributes, [[ProgrammingStateConverter.uses]]) and the
    * unreadable statements and redeclared locals ([[ProgrammingStateConverter.redeclaredLocals]]) of the Java module
    * `module`'s text in source order, then what reading cannot represent
    * ([[ParsedSourceWarnings.located]]).
    */
  def of(module: SingleModule, paths: Set[Seq[String]]): Seq[SourceWarning] =
    if module.associatedLanguage != AppLanguage.Java then Nil
    else {
      val state = module.state
      val text = module.text
      val unreadable = ProgrammingStateConverter.source(text, AppLanguage.Java).unreadable.map(span =>
        span -> ParsedSourceWarnings.at(text, SourceWarning.Kind.Unreadable, span.text(text).trim.linesIterator.nextOption().getOrElse(""), span))
      val uses = ProgrammingStateConverter.uses(state, paths).map((path, span) =>
        span -> ParsedSourceWarnings.at(text, SourceWarning.Kind.UnknownDependency, path.mkString("."), span))
      val redeclared = ProgrammingStateConverter.redeclaredLocals(state).map((name, span) =>
        span -> ParsedSourceWarnings.at(text, SourceWarning.Kind.Redeclared, name, span))
      val redefined = ProgrammingStateConverter.redefinedFunctions(state).map((name, span) =>
        span -> ParsedSourceWarnings.at(text, SourceWarning.Kind.Redefined, name, span))
      ParsedSourceWarnings.located(module, (unreadable ++ uses ++ redeclared ++ redefined).sortBy(_._1.start).map(_._2))
    }
}
