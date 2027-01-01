package it.evadid.vm.conversion

import it.evadid.vm.execution.ModuleInputs
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.{Pipeline, PipelineResult}
import it.evadid.vm.conversion.project.ProgrammingProjectFormat
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured, ProgrammingStateTextBased}

import java.time.Instant

/** Saving a program for use outside the workbook, the counterpart of [[ProgramImport]]: the program as the plain language
  * runs it, in its own language normalized ([[ProgrammingStateConverter.normalization]]) or, of several modules, written
  * as one program ([[ProgrammingStateConverter.mergeModules]], as modules use each other's names and only read together);
  * in another language converted ([[ProgrammingStateConverter.convertToLanguage]]). A program of its own language that
  * does not read is saved as typed, a Snap project as it is, with its generated images. With it go the files of the libraries it uses, in the language's format
  * ([[LanguageProfile.download]]).
  */
object ProgramDownload {
  /** A download's format and bytes. */
  final case class File(format: ProgrammingProjectFormat, bytes: Array[Byte])

  /** Whether programs can be downloaded in `language`. */
  def supports(language: ProgrammingLanguage): Boolean = LanguageProfile.of(language).exists(_.download.nonEmpty)

  /** The program of `state` in `language` as the project `title`, an archive's entries modified at `modified`; none for a
    * language without a download. Outside the workbook, the program starts from `inputs` where the files of its libraries
    * can hold them (the robot's world).
    */
  def file(state: ProgrammingState, language: ProgrammingLanguage, title: String, modified: Instant, inputs: ModuleInputs = ModuleInputs.none): Option[PipelineResult[File]] =
    packed(written(state, language), language, title, modified, inputs)

  /** `state` as typed in `language`, its own: a file its author wrote, which keeps its comments and layout. */
  def asTyped(state: ProgrammingStateTextBased, language: ProgrammingLanguage, title: String, modified: Instant): Option[PipelineResult[File]] =
    packed(PipelineResult.Succeeded(state), language, title, modified, ModuleInputs.none)

  private def packed(written: => PipelineResult[ProgrammingState], language: ProgrammingLanguage, title: String,
      modified: Instant, inputs: ModuleInputs): Option[PipelineResult[File]] =
    LanguageProfile.of(language).flatMap(_.download).map { formatOf =>
      Pipeline.continue(written) { program =>
        val format = formatOf(program, title)
        ProgrammingStateConverter.toBytes(program, format, modified = modified, inputs = inputs).map(File(format, _))
      }
    }

  /** What downloading `state` in `language` changes, by one `analysis` of it ([[ProgrammingStateConverter.conversionAnalysis]],
    * which also normalized it): a program of this language that does not read is saved as typed, unchanged.
    */
  def consequence(state: ProgrammingState, language: ProgrammingLanguage, analysis: ConversionAnalysis): Option[Consequence] =
    analysis.targets.get(language).map {
      case _: Consequence.Blocked if own(state, language) => Consequence.Unchanged
      case Consequence.Unchanged => analysis.normalization.filter(_ => own(state, language)).fold(Consequence.Unchanged)(found => Consequence.Changes(found.changes))
      case changed => changed
    }

  /** `state` in `language`, several modules of it with one in that language merged. */
  private[conversion] def converted(state: ProgrammingState, language: ProgrammingLanguage): PipelineResult[ProgrammingState] = state match {
    case text: ProgrammingStateTextBased if text.modules.size > 1 && text.associatedLanguages(language) =>
      ProgrammingStateConverter.mergeModules(text, language).map(_.state)
    case _ => ProgrammingStateConverter.convertToLanguage(state, language)
  }

  private def own(state: ProgrammingState, language: ProgrammingLanguage): Boolean = state.associatedLanguages == Set(language)

  private def written(state: ProgrammingState, language: ProgrammingLanguage): PipelineResult[ProgrammingState] = (converted(state, language), state) match {
    case (_, project: ProgrammingStateSnapStructured) if own(state, language) => PipelineResult.Succeeded(project)
    case (_: PipelineResult.Failed, typed: ProgrammingStateTextBased) if own(state, language) => PipelineResult.Succeeded(typed)
    case (done, _) => done.map {
      case text: ProgrammingStateTextBased if own(state, language) => ProgrammingStateConverter.normalization(text).fold(text)(_.state)
      case other => other
    }
  }
}
