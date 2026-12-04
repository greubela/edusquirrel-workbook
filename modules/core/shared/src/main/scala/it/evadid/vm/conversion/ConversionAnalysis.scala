package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.project.{ModuleId, RawProgram}
import upickle.default.ReadWriter
import upickle.implicits.key

/** One change converting a program makes: the layer and step reporting it, its kind (a relevant applied pattern, a loss
  * or a message) and description, and where it applies: the innermost definition holding it (`path`, [[StructurePath]])
  * and its span in the module text that was read (`location`). Steps that know no place (writing, Snap's reading) leave
  * both out.
  */
final case class ConversionChange(layer: PipelineLayer, step: PipelineStepId, kind: PipelineDiagnosticKind,
    message: LanguageMap[HumanLanguage], path: Option[StructurePath] = None, location: Option[PipelineLocation] = None)
    derives ReadWriter

/** What converting a program to one language does. */
enum TargetConversion derives ReadWriter {
  /** Converting fails: `error` says what fails and where, `message` why, in each language. */
  @key("blocked") case Blocked(error: ProgrammingConversionError, message: LanguageMap[HumanLanguage])
  /** Converting changes nothing relevant: no relevant pattern applies and the target holds everything. */
  @key("lossless") case Lossless
  /** Converting succeeds with `changes`: the relevant patterns reading applies, then what writing the target loses. */
  @key("with-changes") case WithChanges(changes: Vector[ConversionChange])
}

/** What converting a program changes ([[ProgrammingStateConverter.conversionAnalysis]]): what reading it into the shared
  * tree changes (`reading`: the relevant patterns it applies and the parts it makes unsupported, located by definition)
  * and, per target language, whether converting is possible and what it changes. Patterns whose change is not relevant
  * ([[PatternInfo.relevant]], e.g. Java's main methods moved to global code) are no changes: what editors note, warn of
  * and hold back from automatic commits comes from here. The worker computes it for the page.
  */
final case class ConversionAnalysis(reading: Vector[ConversionChange], targets: Map[ProgrammingLanguage, TargetConversion])
    derives ReadWriter

object ConversionAnalysis {
  /** The definitions of each text module of a program with its language, by module. */
  private[conversion] type Definitions = Map[ModuleId, (ProgrammingLanguage, Vector[StructurePath.Defined])]

  /** `diagnostics` as changes, located in `definitions`: a location without a module (the neutral layer and the binder
    * keep only spans) lies in the program's only text module. Applied patterns whose change is not relevant are left out.
    */
  private[conversion] def changes(diagnostics: Vector[StepDiagnostics], definitions: Definitions): Vector[ConversionChange] = {
    val only = Option.when(definitions.size == 1)(definitions.head._1)
    def relevant(diagnostic: PipelineDiagnostic) = diagnostic.kind match {
      case PipelineDiagnosticKind.AppliedPattern(_, relevant) => relevant
      case _ => true
    }
    diagnostics.flatMap(step => step.diagnostics.filter(relevant).map { diagnostic =>
      val location = diagnostic.location.map(found => found.copy(module = found.module.orElse(only)))
      val path = location.flatMap(found => found.module.flatMap(definitions.get).map((language, defined) =>
        StructurePath.at(defined, language, found.span.start)))
      ConversionChange(step.step.layer, step.step.id, diagnostic.kind, diagnostic.message, path, location)
    })
  }

  /** A conversion's result as what converting does: its failure, or its diagnostics as changes. */
  private[conversion] def target(result: PipelineResult[?], definitions: Definitions): TargetConversion = result.failure match {
    case Some(failure) => TargetConversion.Blocked(failure.conversion.getOrElse(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct)),
      failure.message)
    case None => changes(result.stepDiagnostics, definitions) match {
      case Vector() => TargetConversion.Lossless
      case found => TargetConversion.WithChanges(found)
    }
  }

  /** The definitions of `raw`'s text modules; none for other programs. */
  private[conversion] def definitionsOf(raw: Option[RawProgram]): Definitions =
    raw.flatMap(program => ProgrammingStateConverter.definitionPaths(program).toOption).getOrElse(Map.empty)
}
