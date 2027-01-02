package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.{LanguageMark, LanguageProfile, ProgramView, ProgrammingStateConverter, ReadLanguageProfile, SourceSyntax, WritingSteps}
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.layer.{BehaviorDifference, PipelineResult, SyncPipeline}
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression}

/** Scala's answers to the [[LanguageProfile]]: a file of definitions with the function that starts the program. */
object ScalaProfile extends ReadLanguageProfile {
  override val language: AppLanguage.ProgrammingLanguage = AppLanguage.Scala

  override def mark: LanguageMark = LanguageMark.Scala

  override def view: ProgramView = ProgramView.Text

  override def charted: Boolean = true

  override def download(title: String): Option[ProgrammingProjectFormat] = Some(ProgrammingProjectFormat.source(SourceKind.ScalaFile))

  override private[conversion] def stateReading(typed: String, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] =
    ProgrammingStateConverter.textState(typed, language, dependencies)

  override private[conversion] def stateWriting: SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = WritingSteps.textState(language)

  override private[conversion] def writers: Vector[LanguageWriter] = Vector(ScalaWriter)

  override val sourceSyntax: SourceSyntax = new SourceSyntax {
    override def fragment(value: BeExpression, humanLanguage: HumanLanguage): String = BeToScala.fragment(value, humanLanguage)

    override val selfKeyword: String = "this"

    override val statementEnd: String = ""

    override def construction(className: String, arguments: Seq[String]): String = s"new $className(${arguments.mkString(", ")})"

    override def forEachHead(variable: String, collection: String): String = s"for ($variable <- $collection)"

    override def handlerHead(caught: String): String = s"case ...: $caught =>"
  }

  override private[conversion] def writtenForms: WrittenForms = ScalaWrittenForms

  /** Scala stops at a negative position, as Java does. */
  override private[conversion] val positionFromEnd: Option[BehaviorDifference] = Some(BehaviorDifference("scala-position-from-end", silent = false))

  override private[conversion] def arranged(statements: List[BeExpression]): List[BeExpression] = statements
}
