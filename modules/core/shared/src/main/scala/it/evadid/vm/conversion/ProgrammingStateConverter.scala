package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.vm.conversion.project.*
import it.evadid.vm.pipeline.{Pipeline, PipelineResult, PipelineStepInfo, StepResult}
import it.evadid.vm.pipeline.writing.ProjectLayout
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import scala.concurrent.{ExecutionContext, Future}

/** Public Layer 0 I/O and writing; reading derivations remain in the language pipelines. */
object ProgrammingStateConverter {
  def readProject(bytes: Array[Byte], format: ProgrammingProjectFormat)(using ExecutionContext): Future[Either[ProjectError, RawProgram]] =
    ProjectCodec.readProject(bytes, format)

  def readText(text: String, kind: SourceKind): RawProgram =
    RawProgram(Vector(RawModule(ModuleId.forKind(kind), ModuleFormat(kind, ModuleEncoding.Source), text)))

  def writeProject(raw: RawProgram, format: ProgrammingProjectFormat): Array[Byte] = ProjectCodec.writeProject(raw, format)

  /** `program` as the modules of `format` ([[ProjectLayout]]), names spelled in `humanLanguage`. */
  def toRaw(program: ProgrammingStateBeExpression, format: ProgrammingProjectFormat, humanLanguage: HumanLanguage = English): PipelineResult[RawProgram] =
    ProjectLayout.writing(format, humanLanguage)(program)

  /** `program` as the bytes of `format`: [[toRaw]], then [[writeProject]]. */
  def toBytes(program: ProgrammingStateBeExpression, format: ProgrammingProjectFormat, humanLanguage: HumanLanguage = English)
      : PipelineResult[Array[Byte]] =
    ProjectLayout.writing(format, humanLanguage).andThen(Pipeline.syncFromFunction(PipelineStepInfo("write-project-bytes",
      "Pack the project", "Das Projekt packen"))((raw: RawProgram) => StepResult.Succeeded(writeProject(raw, format))))(program)
}
