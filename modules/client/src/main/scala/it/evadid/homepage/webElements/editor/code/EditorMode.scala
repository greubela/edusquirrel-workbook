package it.evadid.homepage.webElements.editor.code

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.execution.ModuleInputs
import it.evadid.workbook.abstractions.WorkbookInteractionElement
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator

/** How an editor is used, given to it when it is created: on its own ([[EditorMode.Standalone]]) or for a configured
  * exercise ([[EditorMode.InExercise]]), and the languages its owner can show the answer in.
  *
  * `switchLanguageCallback` holds, per language the owner (Eva) can switch to, the request to show the answer in that
  * language with a definition selected (`StructurePath.program` for the whole program): an editor showing a module of
  * another language offers «Show in original language» only for a language listed here. These are outward requests to
  * the owner, which switches its tab; they are not editor-listener callbacks, and nothing reports back through them.
  */
sealed trait EditorMode {
  def configuredExercise: Option[WorkbookInteractionElement[?]]

  def switchLanguageCallback: Map[ProgrammingLanguage, StructurePath => Unit]

  /** This mode with `callbacks` as the owner's language switches. */
  def withSwitchLanguageCallback(callbacks: Map[ProgrammingLanguage, StructurePath => Unit]): EditorMode = this match {
    case mode: EditorMode.Standalone => mode.copy(switchLanguageCallback = callbacks)
    case mode: EditorMode.InExercise => mode.copy(switchLanguageCallback = callbacks)
  }

  /** The name of projects downloaded from the editor: the exercise's id, or `program`. */
  def projectName: String = configuredExercise.fold("program")(_.elementId.text)

  /** What the learner's own runs of the exercise read, which a downloaded project starts from; nothing without one. */
  def inputs: ModuleInputs = configuredExercise.fold(ModuleInputs.none)(ProgramRunAnnotator.inputsOf)
}

object EditorMode {
  /** An editor on its own, e.g. a code display or a test page: no exercise. */
  final case class Standalone(switchLanguageCallback: Map[ProgrammingLanguage, StructurePath => Unit] = Map.empty) extends EditorMode {
    override def configuredExercise: Option[WorkbookInteractionElement[?]] = None
  }

  /** An editor of the answer to `exercise`. */
  final case class InExercise(exercise: WorkbookInteractionElement[?],
      switchLanguageCallback: Map[ProgrammingLanguage, StructurePath => Unit] = Map.empty) extends EditorMode {
    override def configuredExercise: Option[WorkbookInteractionElement[?]] = Some(exercise)
  }
}
