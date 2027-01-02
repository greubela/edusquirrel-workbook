package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.conversion.{LanguageMark, ModuleScope, ProgramView, LanguageProfile, ProgrammingStateConverter, ReadLanguageProfile, SourceSyntax, WritingSteps}
import it.evadid.vm.conversion.binding.{PythonToExpression, WrittenForms}
import it.evadid.vm.conversion.writing.{LanguageWriter, ProjectLayout}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.layer.{BehaviorDifference, PipelineResult, SourceIdentity, SyncPipeline}
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression}

/** Python's answers to the [[LanguageProfile]]: a module holding module code and its classes. */
object PythonProfile extends ReadLanguageProfile {
  override val language: AppLanguage.ProgrammingLanguage = AppLanguage.Python

  override def mark: LanguageMark = LanguageMark.Python

  override def view: ProgramView = ProgramView.Text

  override def charted: Boolean = true

  /** One file while one holds the whole program, else the folder of its files. */
  override def download: Option[(ProgrammingState, String) => ProgrammingProjectFormat] = Some((program, title) =>
    if ProjectLayout.pythonFolder(program).modules.size == 1 then ProgrammingProjectFormat.source(SourceKind.PythonModule)
    else ProgrammingProjectFormat.PythonFolder(title))

  override private[conversion] def stateReading(typed: String, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] =
    ProgrammingStateConverter.textState(typed, language, dependencies)

  override private[conversion] def stateWriting: SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = WritingSteps.textState(language)

  override private[conversion] def moduleScope: ModuleScope = ModuleScope.Own(PythonOwnModules.connected)

  override private[conversion] def writers: Vector[LanguageWriter] = Vector(PythonWriter)

  override val sourceSyntax: SourceSyntax = new PythonSourceSyntax

  override private[conversion] def writtenForms: WrittenForms = PythonWrittenForms

  override private[conversion] val variablesHideFunctions: Boolean = true

  override private[conversion] def boundDifferences(origins: Map[SourceIdentity[BeExpression], CodeLocation]): Vector[Diagnostic] = Vector.empty

  override private[conversion] val positionFromEnd: Option[BehaviorDifference] = None

  override private[conversion] def arranged(statements: List[BeExpression]): List[BeExpression] = PythonToExpression.arranged(statements)
}

/** Python's source; Snap's reading describes what it keeps as written in it, too ([[SnapProfile]]). */
private[conversion] class PythonSourceSyntax extends SourceSyntax {
  override def fragment(value: BeExpression, humanLanguage: HumanLanguage): String = BeToPython.fragment(value, humanLanguage)

  override val selfKeyword: String = "self"

  override val statementEnd: String = ""

  override def memberName(name: String, visibility: BeVisibility): String = PythonMemberVisibility.spelled(name, visibility)

  override def plainMemberName(source: String): String = PythonMemberVisibility.plain(source)

  override def construction(className: String, arguments: Seq[String]): String = s"$className(${arguments.mkString(", ")})"

  override def forEachHead(variable: String, collection: String): String = s"for $variable in $collection:"

  override def handlerHead(caught: String): String = s"except $caught:"
}
