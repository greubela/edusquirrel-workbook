package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo}
import it.evadid.vm.conversion.writing.{LanguageWriter, WrittenPart, WrittenProgram}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import scala.collection.immutable.VectorMap

/** Java compilation units ([[BeToJava]]): one part per class and the generated `Main` as global code. Each module starts
  * with the `java.util` imports the program uses. Loose code (`.jsh`) is not written yet: Java's global code is `Main`.
  */
private[conversion] object JavaWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.JavaCompilationUnit
  override val splittable: Boolean = true
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-java", PipelineLayer.Writing, "Write Java", "Java schreiben")

  override def write(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram = {
    val (imports, parts) = BeToJava.program(program.expression, humanLanguage)
    WrittenProgram(kind, imports, parts)
  }

  /** The unused code is the class `UnusedCode` of their static methods, as `Main` would hold them. */
  override def writeWithUnusedCodeApart(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram = {
    val (imports, parts) = BeToJava.program(program.expression, humanLanguage, unusedCodeApart = true)
    WrittenProgram(kind, imports, parts)
  }

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = module(written.imports, parts)

  /** The imports, then the parts' texts. */
  def module(imports: Option[String], parts: Vector[WrittenPart]): String = classTexts(imports, parts).values.mkString("\n\n")

  /** The texts as Java states hold them, keyed by their spelled names: the imports lead the first. */
  def classTexts(written: WrittenProgram): VectorMap[BeEntityName, String] = classTexts(written.imports, written.parts)

  private def classTexts(imports: Option[String], parts: Vector[WrittenPart]): VectorMap[BeEntityName, String] =
    VectorMap.from(parts.zipWithIndex.map((part, index) =>
      part.spelled -> (if index == 0 then imports.fold(part.text)(_ + "\n" + part.text) else part.text)))
}
