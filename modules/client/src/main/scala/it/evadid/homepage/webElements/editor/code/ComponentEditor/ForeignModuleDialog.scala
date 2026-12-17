package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaStateDialogs
import it.evadid.vm.conversion.{ConvertedState, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.conversion.project.{ModuleId, TextBasedProgramModule}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

/** A structure editor's question about each module of its `central` answer written in another language than its own
  * (`language`), which it does not show: what converting the module reports (the pipeline's
  * [[ProgrammingStateConverter.convertModule]], computed in a Future), «Convert and display», which writes the
  * converted module as a MINOR change, and «Show in original language» (`original` of the module's language: its
  * owner's tab of that language) or, without one, «Cancel», which leaves the module unshown.
  */
final class ForeignModuleDialog(central: CodeComponentEditor.Central, language: ProgrammingLanguage,
    humanLanguage: Signal[HumanLanguage], original: ProgrammingLanguage => Option[() => Unit]) {
  /** The modules the student chose not to show («Cancel»). */
  private val unshown = Var(Set.empty[ModuleId])

  /** The first module in another language not chosen to stay unshown, in the answer it was found in; a new answer
    * holding the same module asks no new question.
    */
  private val foreign: Signal[Option[ForeignModuleDialog.Foreign]] = central.answer.signal.map {
      case program: ProgrammingStateTextBased => program.modulesNotIn(language).map(ForeignModuleDialog.Foreign(program, _))
      case _ => Vector.empty
    }.combineWith(unshown.signal).map((found, skipped) => found.find(foreign => !skipped(foreign.module.id)))
    .distinctBy(_.map(_.module))

  /** The module asked about with what converting it reports. */
  private val asked: Signal[Option[EvaStateDialogs.Asked[TextBasedProgramModule]]] =
    EvaStateDialogs.asking(foreign)(found => ProgrammingStateConverter.convertModule(found.program, found.module.id, language))
      .map(_.map(question => question.copy(item = question.item.module)))

  /** Writes the converted module as a MINOR change while the central answer still holds `module`. */
  private def convert(module: TextBasedProgramModule, result: PipelineResult[ConvertedState]): Unit =
    central.answer.now() match {
      case program: ProgrammingStateTextBased if program.modules.contains(module) =>
        result.toOption.foreach(converted => central.partial.getOrElse(central.answer).set(converted.state))
      case _ => ()
    }

  /** The dialog about the module of another language, if any. */
  val element: Signal[Option[Element]] = asked.combineWith(central.texts, humanLanguage).map {
    case (None, _, _) => None
    case (Some(EvaStateDialogs.Asked(module, result)), texts, human) =>
      val moduleLanguage = module.format.kind.language
      Some(EvaStateDialogs.moduleDialog(module.id.name, moduleLanguage, result, texts, human,
        convert = convert(module, _), original = original(moduleLanguage), cancel = () => unshown.update(_ + module.id)))
  }
}

object ForeignModuleDialog {
  /** A module of `program` written in another language than the editor's. */
  private final case class Foreign(program: ProgrammingStateTextBased, module: TextBasedProgramModule)
}
