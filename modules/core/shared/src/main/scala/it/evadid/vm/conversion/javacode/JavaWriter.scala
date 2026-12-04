package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo}
import it.evadid.vm.conversion.writing.{LanguageWriter, WrittenPart, WrittenProgram}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import scala.collection.immutable.VectorMap

/** A writer of Java text of one source kind ([[BeToJava]]): one part per class and the global code. Each module starts
  * with the `java.util` imports the program uses.
  */
private[conversion] sealed abstract class JavaKindWriter(override val kind: SourceKind) extends LanguageWriter {
  override val splittable: Boolean = true
  /** One step for both kinds: they write the same Java. */
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-java", PipelineLayer.Writing, "Write Java", "Java schreiben")

  override def write(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram = {
    val (imports, parts) = BeToJava.program(program.expression, humanLanguage, kind)
    WrittenProgram(kind, imports, parts)
  }

  override def writeWithUnusedCodeApart(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram = {
    val (imports, parts) = BeToJava.program(program.expression, humanLanguage, kind, unusedCodeApart = true)
    WrittenProgram(kind, imports, parts)
  }

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = JavaWriter.module(written.imports, parts)
}

/** Java compilation units (`.java`): the generated `Main` is the global code; written apart, the unused code is the class
  * `UnusedCode` of their static methods, as `Main` would hold them.
  */
private[conversion] object JavaWriter extends JavaKindWriter(SourceKind.JavaCompilationUnit) {
  /** The imports, then the parts' texts. */
  def module(imports: Option[String], parts: Vector[WrittenPart]): String = classTexts(imports, parts).values.mkString("\n\n")

  /** The texts as Java states hold them, keyed by their spelled names: the imports lead the first. */
  def classTexts(written: WrittenProgram): VectorMap[BeEntityName, String] = classTexts(written.imports, written.parts)

  private def classTexts(imports: Option[String], parts: Vector[WrittenPart]): VectorMap[BeEntityName, String] =
    VectorMap.from(parts.zipWithIndex.map((part, index) =>
      part.spelled -> (if index == 0 then imports.fold(part.text)(_ + "\n" + part.text) else part.text)))
}

/** Java loose code (`.jsh`, JShell's syntax): `Main`'s static members outside any class, then the body of its `main` as
  * statements; written apart, the unused code is their static methods alone. Classes are written as in `.java`.
  */
private[conversion] object JavaStatementsWriter extends JavaKindWriter(SourceKind.JavaStatements)
