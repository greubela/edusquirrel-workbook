package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo, StepResult}
import it.evadid.vm.conversion.writing.{KeptNames, LanguageWriter, WritingPattern, WrittenPart, WrittenProgram}
import it.evadid.vm.state.ProgrammingStateBeExpression
import scala.collection.immutable.VectorMap

/** A writer of Java text of one source kind ([[BeToJava]]): one part per class and the global code. Each module starts
  * with the `java.util` imports the program uses.
  */
private[conversion] sealed abstract class JavaKindWriter(override val kind: SourceKind) extends LanguageWriter {
  override val splittable: Boolean = true
  /** One step for both kinds: they write the same Java. */
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-java", PipelineLayer.Writing)

  override private[conversion] val patterns: Vector[WritingPattern] = JavaWritingPatterns.all

  override protected def writePrepared(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean, whole: BeExpression): StepResult[WrittenProgram] = {
    val names = JavaNames(humanLanguage, KeptNames.of(whole))
    val (imports, parts, reported) = BeToJava.program(program.expression, names, humanLanguage, kind, unusedCodeApart)
    StepResult.Succeeded(WrittenProgram(kind, imports, parts),
      reported ++ JavaWritingPatterns.NamesKeptApart.messages(program.expression, names.styled) ++
        JavaObjectText.written(program.expression))
  }

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = JavaWriter.module(written.imports, parts)
}

/** Java compilation units (`.java`): the generated `Main` is the global code; written apart, the unused code is the class
  * `UnusedCode` of their static methods, as `Main` would hold them.
  */
private[conversion] object JavaWriter extends JavaKindWriter(SourceKind.JavaCompilationUnit) {
  /** The imports, then the parts' texts (one per spelled name), the imports leading the first. */
  def module(imports: Option[String], parts: Vector[WrittenPart]): String =
    VectorMap.from(parts.zipWithIndex.map((part, index) =>
      part.spelled -> (if index == 0 then imports.fold(part.text)(_ + "\n" + part.text) else part.text))).values.mkString("\n\n")
}

/** Java loose code (`.jsh`, JShell's syntax): `Main`'s static members outside any class, then the body of its `main` as
  * statements; written apart, the unused code is their static methods alone. Classes are written as in `.java`.
  */
private[conversion] object JavaStatementsWriter extends JavaKindWriter(SourceKind.JavaStatements)
