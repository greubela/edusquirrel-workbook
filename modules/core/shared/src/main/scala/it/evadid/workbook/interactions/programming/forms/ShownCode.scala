package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.conversion.{LanguageProfile, ProgramView, ProgrammingStateConverter}
import it.evadid.vm.editing.text.ProgramEntryPoint
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured, ProgrammingStateTextBased}
import upickle.default.ReadWriter

import scala.util.Try

/** Code as a read-only view shows it in one language. */
enum ShownCode derives ReadWriter {
  /** A Snap! project as blocks, by its XML; none for a draft that has no blocks. */
  case Blocks(projectXml: Option[String])

  /** Source text of one language other than Snap!, whose programs are always [[Blocks]], read as a program
    * depending on `dependencies` (the flowchart gutter charts it so).
    */
  case Source(sourceLanguage: ProgrammingLanguage, code: String, dependencies: Set[BeDependency] = Set.empty)

  def language: ProgrammingLanguage = this match {
    case Blocks(_) => SnapLanguage
    case Source(language, _, _) => language
  }
}

object ShownCode {
  /** The languages a program is shown in: as blocks or as source, from its entry point ([[ProgramEntryPoint.source]]). */
  val languages: Seq[ProgrammingLanguage] = LanguageProfile.all.map(_.language)
    .filter(language => blocks(language) || ProgramEntryPoint.source(language).isDefined)

  /** Whether programs of `language` are shown as Snap's blocks ([[LanguageProfile.view]]). */
  def blocks(language: ProgrammingLanguage): Boolean = LanguageProfile.view(language) == ProgramView.SnapBlocks

  /** Where `state` starts ([[ProgramEntryPoint]]) in `language`: its `main` method or class, or its green-flag
    * scripts, never a whole larger program. A draft without that form is shown in its own language.
    */
  def entry(state: ProgrammingState, language: ProgrammingLanguage): ShownCode =
    if blocks(language) then greenFlag(state)
    else sourceIn(state, language).getOrElse(sourceIn(state, state.associatedLanguage).getOrElse(greenFlag(state)))

  /** A complete project, including helper definitions and detached scripts rather than just its entry point. */
  def project(state: ProgrammingState, language: ProgrammingLanguage): ShownCode =
    ProgrammingStateConverter.convertToLanguage(state, language).toOption match {
      case Some(snap: ProgrammingStateSnapStructured) => Blocks(Some(snap.projectXml))
      case Some(source: ProgrammingStateTextBased) => Source(language, source.toString, source.availableDependencies)
      case _ => Blocks(snap(state).map(_.projectXml))
    }

  /** Code written for one language; Snap! code is a project shown as blocks. */
  def authored(code: LanguageMapContent.Code): ShownCode =
    if blocks(code.programmingLanguage) then Blocks(ProgrammingStateConverter.readState(code.code, code.programmingLanguage)
      .toOption.flatMap(snap).map(_.projectXml))
    else Source(code.programmingLanguage, code.code)

  private def snap(state: ProgrammingState): Option[ProgrammingStateSnapStructured] =
    ProgrammingStateConverter.convertToLanguage(state, SnapLanguage).toOption.collect { case snap: ProgrammingStateSnapStructured => snap }

  private def greenFlag(state: ProgrammingState): ShownCode =
    Blocks(snap(state).map(snap => snap.copy(model = ProgramEntryPoint.snap(snap.model)).projectXml))

  /** The entry point's source in `language`, if programs are converted to it and the conversion succeeds. */
  private def sourceIn(state: ProgrammingState, language: ProgrammingLanguage): Option[ShownCode] =
    ProgramEntryPoint.source(language).flatMap(entry => ProgrammingStateConverter.convertToLanguage(state, language).toOption.collect {
      case converted: ProgrammingStateTextBased => Try(Source(language, entry(converted), converted.availableDependencies))
    }.flatMap(_.toOption))
}
