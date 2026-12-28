package it.evadid.vm.conversion

import it.evadid.vm.naming.SourceNames
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.javacode.JavaToNeutral
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.conversion.project.{ModuleId, RawProgram}
import upickle.default.ReadWriter

/** A main method of a program: where a run of it can start ([[ProgrammingStateConverter.mainEntries]]). `path` names it
  * as definitions are named ([[StructurePath]], e.g. `[class Main, function main(String[])]`); `span` is its
  * definition's span in the text of `module`, as [[ProgrammingStateConverter.definitionPaths]] gives it, without Java's
  * annotations or Python's decorators: it starts at its signature (`public static void main(…)`, the line of
  * `def main():`), where editors place its flag. `called`: whether the program's own code starts it; a run of one it
  * does not start (Python's `def main()` that no module code calls) calls it after the program's code
  * ([[ProgrammingStateConverter.withEntry]], [[calledAfter]]), as Java runs a static `main()` no code calls.
  */
final case class MainEntry(path: StructurePath, module: ModuleId, span: SourceSpan, called: Boolean = true) derives ReadWriter {
  /** What holds it: its class (`[class Main]`), or Python's module code. */
  def owner: StructurePath = StructurePath(path.definitions.dropRight(1))

  /** How a test names it ([[it.evadid.vm.execution.unittest.ProgrammingTestRunner]]'s `run_program(main=…)`), as code
    * calls it: `Game.main`, Python's `main`.
    */
  def name: String = path.definitions.filterNot(_.typeToDefine == StructureType.Module).map(_.identifierGiven).mkString(".")

  /** Python `text`, the module holding this main, as a run starting here executes it: as written, followed by the call
    * of this main when the program does not call it (`main()`, `Main.main()`), so the lines keep their numbers.
    */
  def calledAfter(text: String): String =
    if called then text
    else {
      val call = name + "()"
      text + (if text.isEmpty || text.endsWith("\n") then "" else "\n") + call + "\n"
    }
}

object MainEntry {
  private val info = PipelineStepInfo("main-entries", PipelineLayer.Normalized)

  /** The main methods of a program of one text language, in the order the program has them, as its language finds
    * them ([[it.evadid.vm.conversion.layer.ParsedReading.starts]]); a run starts at the first one.
    *
    * Kept per program; the trees come from the cached Parsed and Normalized layers, the definitions from the modules'
    * views ([[Pipelines.definitionPaths]]).
    */
  private[conversion] val step: SyncPipeline[RawProgram, Vector[MainEntry]] = new SyncPipeline[RawProgram, Vector[MainEntry]] {
    override val steps: Vector[PipelineStepInfo] =
      (Pipelines.parse.steps ++ Pipelines.textReadings.flatMap(_.normalize.steps) ++ Pipelines.definitionPaths.steps).distinct :+ info

    override def apply(raw: RawProgram): PipelineResult[Vector[MainEntry]] =
      Pipeline.continue(Pipelines.parse(raw)) { parsed =>
        // Each start with whether the program's code calls it.
        val starts = Pipelines.textReading(parsed.language).fold[PipelineResult[Vector[(ParsedAstElement, Boolean)]]](
          PipelineResult.Succeeded(Vector.empty))(_.starts(parsed))
        Pipeline.continue(starts)(found => Pipelines.definitionPaths(raw).map(definitions =>
          found.flatMap((function, called) => definitions.get(function.origin.module).map { (kind, defined) =>
            val offset = function.span.start
            val path = StructurePath.at(defined, kind, offset)
            val span = defined.find(entry => entry.path == path && entry.span.contains(offset)).fold(function.span)(_.span)
            val text = parsed.source.texts(function.origin.module)
            val signature = parsed.frontend.trees.signatureStart(function, text).getOrElse(span.start)
            MainEntry(path, function.origin.module, SourceLines(text).span(signature, span.end), called)
          })))
      }
  }.cached(Some(32))

  private val startInfo = PipelineStepInfo("start-at-main", PipelineLayer.BeExpression)

  /** A state of Java or Python modules read to the shared tree ([[StateConversion.reading]]) started at its main method
    * `main` ([[step]]) instead of its first one ([[EntryFunction.startingAt]]), calling it last when the program does not
    * ([[MainEntry.called]], [[EntryFunction.calling]]); fails for a main the program does not have. It starts the tree
    * read, not a second reading, whose nodes the places of the parts would not name ([[ReadState]]).
    */
  private[conversion] val starting: SyncPipeline[(ReadState, StructurePath), ProgrammingStateBeExpression] =
    new SyncPipeline[(ReadState, StructurePath), ProgrammingStateBeExpression] {
      override val steps: Vector[PipelineStepInfo] = step.steps :+ startInfo

      override def apply(input: (ReadState, StructurePath)): PipelineResult[ProgrammingStateBeExpression] = {
        val (read, main) = input
        val noMain = PipelineResult.Failed(startInfo, Diagnostic.failure(DiagnosticKind.Notice, Messages("NoMainMethod", Messages.code(main.label))))
        read.source.fold[PipelineResult[ProgrammingStateBeExpression]](noMain) { state =>
          Pipeline.continue(step(state.raw))(mains => mains.indexWhere(_.path == main) match {
            case index if index < 0 => noMain
            case index => PipelineResult.Succeeded(read.program.expression match {
              case start: BeStartProgram =>
                val started = EntryFunction.startingAt(start, BeEntityName.fromCodeString(JavaToNeutral.startName(index)),
                  JavaToNeutral.firstStartNames.map(BeEntityName.fromCodeString))
                read.program.copy(expression = if mains(index).called then started else EntryFunction.calling(started, BeEntityName.fromCodeString(SourceNames.entryFunction)))
              case _ => read.program
            })
          })
        }
      }
    }
}
