package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.vm.conversion.project.*
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.pipeline.{ControllerPipelines, Pipeline, PipelineResult, PipelineStepInfo, StepDiagnostics, StepResult}
import it.evadid.vm.pipeline.layer.ProgramDeclarations
import it.evadid.vm.pipeline.views.LayoutFreeProgram
import it.evadid.vm.pipeline.writing.ProjectLayout
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import scala.concurrent.{ExecutionContext, Future}

/** The public entry point of conversions: Layer 0 I/O, reading a program's modules to the shared tree, writing it back,
  * and read-only views of fixed layers. Reading is cached per program (and environment) behind it.
  */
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

  /** `raw` in `environment` as the shared tree: each language's modules read by its frontend, merged at the
    * language-independent layer and bound ([[ControllerPipelines.rawToBe]]); kept per program and environment.
    */
  def toBeExpression(raw: RawProgram, environment: ProgrammingEnvironment = ProgrammingEnvironment.all): PipelineResult[ProgrammingStateBeExpression] =
    ControllerPipelines.rawToBeIn((raw, environment))

  /** [[toBeExpression]] in a `Future`, sharing its cache. */
  def toBeExpressionAsync(raw: RawProgram, environment: ProgrammingEnvironment = ProgrammingEnvironment.all)(using ExecutionContext)
      : Future[PipelineResult[ProgrammingStateBeExpression]] =
    ControllerPipelines.rawToBeIn.toAsync.apply((raw, environment))

  /** The program at the Normalized layer without positions: two programs are the same when these are equal. Programs
    * of Java or of Python modules only.
    */
  def comparable(raw: RawProgram): PipelineResult[LayoutFreeProgram] = ControllerPipelines.rawComparable(raw)

  /** The classes, functions and attributes the program declares as written. Programs of Java or of Python modules only. */
  def declarations(raw: RawProgram): PipelineResult[ProgramDeclarations] = ControllerPipelines.rawDeclarations(raw)

  /** What reading `raw` in `environment` reported, step by step: applied patterns, warnings and, last, a failure. */
  def diagnostics(raw: RawProgram, environment: ProgrammingEnvironment = ProgrammingEnvironment.all): Vector[StepDiagnostics] =
    toBeExpression(raw, environment) match {
      case PipelineResult.Succeeded(_, warnings) => warnings
      case PipelineResult.Failed(step, error, warnings) => warnings :+ StepDiagnostics(step, Vector(error))
    }
}
