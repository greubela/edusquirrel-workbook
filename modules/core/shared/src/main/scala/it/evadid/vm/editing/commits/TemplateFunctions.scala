package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased.SingleModule

/** The functions of a Java or Python program that differ from an exercise's template (its starting program) and
  * resetting one of them to the template's. A function's template is the function the template defines at the same
  * definition path (its class or module code, its name and, in Java, its parameter types): in the module of the same
  * id, else in the first module defining one. Only the functions method drafts replace are compared, those directly in
  * an owner ([[ProgramCommits.methods]]); a reset writes the template's text there as committing a method draft does,
  * and the rest of the program stays as written.
  */
object TemplateFunctions {
  /** Where a function is defined: its module and its definition path there. */
  final case class Location(module: ModuleId, path: StructurePath)

  /** `start`, an exercise's starting program, as a template for an editor of `language`: its modules written in
    * `language`, else the whole program converted to `language` through the shared tree
    * ([[ProgrammingStateConverter.convertToLanguage]]); `None` where it does not convert.
    */
  def of(start: ProgrammingState, language: ProgrammingLanguage): Option[ProgrammingStateTextBased] = start match {
    case text: ProgrammingStateTextBased if text.modulesIn(language).isDefined => text.modulesIn(language)
    case other => ProgrammingStateConverter.convertToLanguage(other, language).toOption
      .collect { case converted: ProgrammingStateTextBased => converted }.flatMap(_.modulesIn(language))
  }

  /** The template's text of each function of `program` that `template` defines differently, by where it is defined. */
  def differing(program: ProgrammingStateTextBased, template: ProgrammingStateTextBased): Map[Location, String] =
    program.singleModules.flatMap { module =>
      val templates = templateMethods(module, template)
      ProgramCommits.methods(module).flatMap((path, text) =>
        templates.get(path).filter(_ != text).map(Location(module.module.id, path) -> _))
    }.toMap

  /** `program` with its function at `at` reset to `template`'s; `None` where the template defines no such function or
    * the function is written as the template's already.
    */
  def reset(program: ProgrammingStateTextBased, template: ProgrammingStateTextBased, at: Location): Option[ProgrammingStateTextBased] =
    for {
      text <- differing(program, template).get(at)
      module <- program.singleModules.find(_.module.id == at.module)
    } yield program.withModule(ProgramCommits.showing(module, Map(at.path -> text)))

  /** The methods `template` defines in the language of `module`, by path: of the module of its id, else of the first
    * module defining them.
    */
  private def templateMethods(module: SingleModule, template: ProgrammingStateTextBased): Map[StructurePath, String] =
    template.singleModules.filter(_.associatedLanguage == module.associatedLanguage).sortBy(_.module.id != module.module.id)
      .flatMap(ProgramCommits.methods).reverse.toMap
}
