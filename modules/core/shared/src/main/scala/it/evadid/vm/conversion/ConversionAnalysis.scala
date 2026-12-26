package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.intrinsics.{IntrinsicMeanings, IntrinsicUse}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.project.{ModuleId, SourceKind}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind, Severity}
import upickle.default.ReadWriter
import upickle.implicits.key

/** One change converting a program makes: the layer and step reporting it, its kind (a relevant applied pattern, a loss
  * or a message) and description, and where it applies: the innermost definition holding it (`path`, [[StructurePath]])
  * and its span in the module text that was read (`location`). Steps that know no place (writing, Snap's reading) leave
  * both out.
  */
final case class ConversionChange(layer: PipelineLayer, step: PipelineStepId, kind: PipelineDiagnosticKind,
    message: MessageText, path: Option[StructurePath] = None, location: Option[CodeLocation] = None)
  derives ReadWriter

/** What an action on a program would do ([messages](../../../../../../../../docs/architecture/messages.md#model)), e.g. converting it
  * to one language: views show it at the action, in its dialog and, once done, in the notices row.
  */
enum Consequence derives ReadWriter {
  /** The action is not possible: `errors` are the program's errors that keep it from it, located in its text where
    * known.
    */
  @key("blocked") case Blocked(errors: Vector[Diagnostic])
  /** The action changes nothing relevant: no relevant pattern applies and the target holds everything. */
  @key("unchanged") case Unchanged
  /** The action succeeds with `changes`: the relevant patterns reading applies, then what writing the target loses. */
  @key("changes") case Changes(changes: Vector[ConversionChange])
}

/** The shared built-ins reading binds the code of one line to ([[it.evadid.vm.conversion.intrinsics.IntrinsicUse]]),
  * each once, in source order: `location` is the first statement starting on the line (`span.startLine` is the line),
  * `path` the innermost definition holding it.
  */
final case class IntrinsicLine(location: CodeLocation, path: Option[StructurePath], uses: Vector[IntrinsicUse])
  derives ReadWriter

/** What converting a program changes ([[ProgrammingStateConverter.conversionAnalysis]]): what reading it into the shared
  * tree changes (`reading`: the relevant patterns it applies and the parts it makes unsupported, located by definition)
  * and, per target language, whether converting is possible and what it changes. Patterns whose change is not relevant
  * ([[PatternInfo.relevant]], e.g. Java's main methods moved to global code) are no changes: what editors note, warn of
  * and hold back from automatic commits comes from here. `intrinsics` are what reading maps to shared built-ins, per
  * line: information, no change. `normalization` is what reading and writing the program again in its own language
  * changes, where it was asked for and changes something ([[Normalization]]). `differences` are where the shared tree
  * computes the program otherwise than its language ([[BehaviorDifference]], silent ones included: their kind says which),
  * no change either; editors warn of them. The worker computes it for the page.
  */
final case class ConversionAnalysis(reading: Vector[ConversionChange], targets: Map[ProgrammingLanguage, Consequence],
    intrinsics: Vector[IntrinsicLine] = Vector.empty, normalization: Option[Normalization] = None,
    differences: Vector[ConversionChange] = Vector.empty) derives ReadWriter

object ConversionAnalysis {
  /** The definitions of each text module of a program with its kind, by module. */
  private[conversion] type Definitions = Map[ModuleId, (SourceKind, Vector[StructurePath.Defined])]

  /** `diagnostics` as changes, located in `definitions` by the module of their location. Applied patterns whose change is not relevant and behavior
    * differences, which change nothing ([[differences]]), are left out.
    */
  private[conversion] def changes(diagnostics: Vector[StepDiagnostics], definitions: Definitions): Vector[ConversionChange] =
    located(diagnostics, definitions)(_.kind match {
      case PipelineDiagnosticKind.AppliedPattern(_, relevant) => relevant
      case _: PipelineDiagnosticKind.Differs => false
      case _ => true
    })

  /** The behavior differences among `diagnostics`, silent ones included, located as [[changes]] are. */
  private[conversion] def differences(diagnostics: Vector[StepDiagnostics], definitions: Definitions): Vector[ConversionChange] =
    located(diagnostics, definitions)(_.kind.isInstanceOf[PipelineDiagnosticKind.Differs])

  private def located(diagnostics: Vector[StepDiagnostics], definitions: Definitions)(kept: PipelineDiagnostic => Boolean): Vector[ConversionChange] = {
    diagnostics.flatMap(step => step.diagnostics.filter(kept).map { diagnostic =>
      val location = diagnostic.location
      val path = location.flatMap(found => definitions.get(found.module).map((kind, defined) =>
        StructurePath.at(defined, kind, found.span.start)))
      ConversionChange(step.step.layer, step.step.id, diagnostic.kind, diagnostic.message, path, location)
    })
  }

  /** A conversion's result as what converting does: blocked by its failure as an error and the program's other errors
    * (`errors`, the parts reading keeps without a shared form, which no conversion writes; the editor shows the same),
    * in source order; or its diagnostics as changes.
    */
  private[conversion] def target(result: PipelineResult[?], definitions: Definitions, errors: => Vector[Diagnostic],
      texts: Map[ModuleId, String]): Consequence = result.failure match {
    case Some(failure) =>
      val failed = error(failure, texts)
      // The failure, where it names a place, says best why; the program's other errors also block. An error holding
      // the failure's place (e.g. its class) says the same less precisely.
      if errors.isEmpty then Consequence.Blocked(Vector(failed))
      else failed.location.fold(Consequence.Blocked(errors))(place =>
        Consequence.Blocked((failed +: errors.filterNot(_.location.exists(holds(_, place)))).sortBy(_.location.map(_.span.start))))
    case None => changes(result.stepDiagnostics, definitions) match {
      case Vector() => Consequence.Unchanged
      case found => Consequence.Changes(found)
    }
  }

  /** Whether `outer` holds the start of `inner`. */
  private def holds(outer: CodeLocation, inner: CodeLocation): Boolean =
    outer.module == inner.module && outer.span.start <= inner.span.start && inner.span.start <= outer.span.end

  /** `failure` as the error it reports: unreadable or unsupported, at its location in `texts`, or at its line and column
    * of the only text where it names no more, the code there as its subject.
    */
  private def error(failure: PipelineDiagnostic, texts: Map[ModuleId, String]): Diagnostic = {
    val error = failure.conversion.getOrElse(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct))
    val atLine = for {
      line <- error.line
      (module, source) <- Option.when(texts.size == 1)(texts.head)
    } yield {
      val offset = SourceLines(source).offset(line, error.column.getOrElse(1))
      CodeLocation(module, SourceSpan(offset, offset, line, line))
    }
    val location = error.location.orElse(failure.location).filter(found => texts.get(found.module).exists(found.span.end <= _.length))
      .orElse(atLine)
    val subject = location.flatMap(found => texts.get(found.module).map(found.span.text(_).trim.linesIterator.nextOption().getOrElse("")))
      .getOrElse("")
    val kind = error.kind match {
      case ProgrammingConversionKind.Unparsable => DiagnosticKind.Unreadable
      case ProgrammingConversionKind.UnsupportedConstruct => DiagnosticKind.Unsupported
    }
    Diagnostic(kind, Severity.Error, subject, location, failure.message)
  }

  /** The calls of shared built-ins in `read`, a program of one text module, per line of that module: each statement and field value binding records ([[ReadProgram.sourceOrigins]]) with the
    * built-ins called in it outside its nested statements, those of a line joined.
    */
  private[conversion] def intrinsicLines(read: ReadProgram, definitions: Definitions): Vector[IntrinsicLine] =
    Option.when(definitions.size == 1)(definitions.head).toVector.flatMap { case (module, (kind, defined)) =>
      val language = kind.language
      val roots = read.sourceOrigins

      /** The built-ins called in `value` outside the recorded statements nested in it. */
      def uses(value: BeExpression): Vector[IntrinsicUse] = (value match {
        case call: BeFunctionCall => IntrinsicMeanings.use(call, language).toVector
        case _ => Vector.empty
      }) ++ value.children.filterNot(child => roots.contains(SourceIdentity(child))).flatMap(uses)

      roots.toVector.collect { case (identity, location) if location.module == module => location -> uses(identity.value) }
        .filter(_._2.nonEmpty).groupBy(_._1.span.startLine).toVector.sortBy(_._1).map { (_, found) =>
          val ordered = found.sortBy(_._1.span.start)
          val first = ordered.head._1
          IntrinsicLine(first, Some(StructurePath.at(defined, kind, first.span.start)),
            ordered.flatMap(_._2).distinct)
        }
    }

  /** The definitions of a text state's modules; none for other programs. */
  private[conversion] def definitionsOf(state: Option[ProgrammingStateTextBased]): Definitions =
    state.flatMap(program => ProgrammingStateConverter.definitionPaths(program).toOption).getOrElse(Map.empty)
}
