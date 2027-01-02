package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.conversion.{LanguageMark, ProgramView, LanguageProfile, ProgrammingStateConverter, ReadLanguageProfile, SourceSyntax, WritingSteps}
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.code.defining.{BeDependency, BeVisibility}
import it.evadid.vm.conversion.layer.{BehaviorDifference, PipelineResult, SourceIdentity, SyncPipeline}
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression}

/** Arduino C's answers to the [[LanguageProfile]]: a sketch of module code, its top-level statements as written. */
object ArduinoProfile extends ReadLanguageProfile {
  override val language: AppLanguage.ProgrammingLanguage = AppLanguage.ArduinoC

  override def mark: LanguageMark = LanguageMark.Source

  override def view: ProgramView = ProgramView.Text

  /** Sketches have no control flow reading yet ([[ArduinoParsedReading]]). */
  override def charted: Boolean = false

  override def download: Option[(ProgrammingState, String) => ProgrammingProjectFormat] =
    Some((_, _) => ProgrammingProjectFormat.source(SourceKind.ArduinoSketch))

  override private[conversion] def stateReading(typed: String, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] =
    ProgrammingStateConverter.textState(typed, language, dependencies)

  override private[conversion] def stateWriting: SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = WritingSteps.textState(language)

  override private[conversion] def writers: Vector[LanguageWriter] = Vector(ArduinoWriter)

  override val sourceSyntax: SourceSyntax = new SourceSyntax {
    override def fragment(value: BeExpression, humanLanguage: HumanLanguage): String = BeToArduino.fragment(value, humanLanguage)

    override val selfKeyword: String = "this"

    override val statementEnd: String = ";"

    override def memberName(name: String, visibility: BeVisibility): String = name

    override def plainMemberName(source: String): String = source

    override def construction(className: String, arguments: Seq[String]): String = s"$className(${arguments.mkString(", ")})"

    override def forEachHead(variable: String, collection: String): String = s"for (... $variable : $collection)"

    override def handlerHead(caught: String): String = s"catch ($caught ...)"
  }

  override private[conversion] def writtenForms: WrittenForms = ArduinoWrittenForms

  override private[conversion] val variablesHideFunctions: Boolean = true

  override private[conversion] def boundDifferences(origins: Map[SourceIdentity[BeExpression], CodeLocation]): Vector[Diagnostic] = Vector.empty

  override private[conversion] val positionFromEnd: Option[BehaviorDifference] = None

  override private[conversion] def arranged(statements: List[BeExpression]): List[BeExpression] = statements
}
