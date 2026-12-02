package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.conversion.layer.{Program, ProgramPart, RawModuleId, RawProgram}

/** Module 1: reads a language's modules into its sealed syntax tree `T`. Every text is read (unfinished code
  * included): what the grammar cannot read stays as [[UnparsableAstElement]]s. A module is read independently of the
  * others, so a program with one changed class reads only that class again ([[parseModuleStep]] is cached by text).
  */
trait ProgramParser[T <: ParsedAstElement] {
  def language: ProgrammingLanguage

  /** The tree of the module `module` with the text `text`; its nodes' origins name the module. */
  def parseModule(module: ModuleId, text: String): T

  protected def moduleStepInfo: PipelineStepInfo
  protected def programStepInfo: PipelineStepInfo
  protected def moduleCacheCapacity: Int = 256

  /** One module's tree, cached by its module and text. */
  lazy val parseModuleStep: SyncPipeline[(ModuleId, String), T] =
    Pipeline.syncFromFunction[(ModuleId, String), T](moduleStepInfo)((module, text) => StepResult.Succeeded(parseModule(module, text)))
      .cached(Some(moduleCacheCapacity))

  /** The program's trees, warning about every unreadable or unsupported element. */
  lazy val parseProgramStep: SyncPipeline[RawProgram, ParsedProgram[T]] = Pipeline.syncFromFunction(programStepInfo) { (raw: RawProgram) =>
    def read(part: ProgramPart, texts: Vector[String]): Vector[T] = texts.zipWithIndex.map((text, index) =>
      parseModuleStep((ParsedProgram.moduleId(RawModuleId(part, index)), text)).toOption
        .getOrElse(throw IllegalStateException(s"Reading a $language module failed.")))
    val parsed = ParsedProgram(raw, Program(language, read(ProgramPart.ClassDefinition, raw.classDefinitions),
      read(ProgramPart.GlobalCode, raw.globalCode), read(ProgramPart.UnusedCode, raw.unusedCode), raw.containsDependencies))
    StepResult.Succeeded(parsed, parsed.unreadableWarnings)
  }

  def parseProgram(raw: RawProgram): ParsedProgram[T] =
    parseProgramStep(raw).toOption.getOrElse(throw IllegalStateException(s"Reading a $language program failed."))
}
