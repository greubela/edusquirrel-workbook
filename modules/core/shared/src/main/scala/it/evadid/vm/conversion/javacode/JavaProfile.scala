package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.project.ProgrammingProjectFormat
import it.evadid.vm.conversion.{LanguageMark, ProgramView, LanguageProfile, ProgrammingStateConverter, ReadLanguageProfile, SourceSyntax, WritingSteps}
import it.evadid.vm.conversion.binding.{JavaToExpression, WrittenForms}
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.code.defining.{BeDependency, BeVisibility}
import it.evadid.vm.conversion.layer.{BehaviorDifference, PipelineResult, SourceIdentity, SyncPipeline}
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression}

/** Java's answers to the [[LanguageProfile]]: a compilation unit and loose statements (`.jsh`), each with its writer. */
object JavaProfile extends ReadLanguageProfile {
  override val language: AppLanguage.ProgrammingLanguage = AppLanguage.Java

  override def mark: LanguageMark = LanguageMark.Java

  override def view: ProgramView = ProgramView.Text

  override def charted: Boolean = true

  /** A BlueJ project, which students open with the classes as they wrote them. */
  override def download: Option[(ProgrammingState, String) => ProgrammingProjectFormat] = Some((_, title) => ProgrammingProjectFormat.BlueJ(title))

  override private[conversion] def stateReading(typed: String, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] =
    ProgrammingStateConverter.textState(typed, language, dependencies)

  override private[conversion] def stateWriting: SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = WritingSteps.textState(language)

  override private[conversion] def writers: Vector[LanguageWriter] = Vector(JavaWriter, JavaStatementsWriter)

  override val sourceSyntax: SourceSyntax = new SourceSyntax {
    override def fragment(value: BeExpression, humanLanguage: HumanLanguage): String = BeToJava.fragment(value, humanLanguage)

    override val selfKeyword: String = "this"

    override val statementEnd: String = ";"

    override def memberName(name: String, visibility: BeVisibility): String = name

    override def plainMemberName(source: String): String = source

    override def construction(className: String, arguments: Seq[String]): String = s"new $className(${arguments.mkString(", ")})"

    override def forEachHead(variable: String, collection: String): String = s"for (... $variable : $collection)"

    override def handlerHead(caught: String): String = s"catch ($caught ...)"
  }

  override private[conversion] def writtenForms: WrittenForms = JavaWrittenForms

  override private[conversion] val variablesHideFunctions: Boolean = false

  override private[conversion] def boundDifferences(origins: Map[SourceIdentity[BeExpression], CodeLocation]): Vector[Diagnostic] =
    JavaObjectText.read(origins)

  override private[conversion] val positionFromEnd: Option[BehaviorDifference] = Some(BehaviorDifference("java-position-from-end", silent = false))

  override private[conversion] def arranged(statements: List[BeExpression]): List[BeExpression] = JavaToExpression.arranged(statements)
}
