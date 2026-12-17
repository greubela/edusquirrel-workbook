package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.project.{ModuleId, TextBasedProgramModule}

/** Layer 1: reads a language's modules into its sealed syntax tree `T`. Every text is read (unfinished code
  * included): what the grammar cannot read stays as [[UnparsableAstElement]]s. A module is read independently of the
  * others, so a program with one changed class reads only that class again ([[parseModuleStep]] is cached by text).
  */
private[conversion] trait ProgramParser[T <: ParsedAstElement] {
  def language: ProgrammingLanguage

  /** The tree of the module `module` with the text `text`; its nodes' origins name the module. */
  def parseModule(module: ModuleId, text: String): T

  protected def moduleStepInfo: PipelineStepInfo

  protected def moduleCacheCapacity: Int = 256

  /** One module's tree, cached by its module and text. */
  lazy val parseModuleStep: SyncPipeline[(ModuleId, String), T] =
    Pipeline.syncFromFunction[(ModuleId, String), T](moduleStepInfo)((module, text) => StepResult.Succeeded(parseModule(module, text)))
      .cached(Some(moduleCacheCapacity))

  /** `modules` read one by one ([[parseModuleStep]]) as one program with their texts, the frontend's Parsed layer: the
    * trees of modules holding the program's unused code ([[ModuleId.holdsUnusedCode]]) are its unused code, the others
    * where `placed` puts them (Java's compilation units as class definitions, Python's modules as global code).
    */
  def program(modules: Vector[TextBasedProgramModule])(placed: Vector[T] => Program[T]): SourceProgram[T] = {
    val (unused, others) = modules.partition(_.id.holdsUnusedCode)

    def trees(read: Vector[TextBasedProgramModule]) = read.map(module =>
      parseModuleStep((module.id, module.text)).toOption.getOrElse(throw IllegalStateException(s"Reading ${language.name} failed.")))

    SourceProgram(modules.map(module => module.id -> module.text).toMap, placed(trees(others)).copy(unusedCode = trees(unused)))
  }
}
