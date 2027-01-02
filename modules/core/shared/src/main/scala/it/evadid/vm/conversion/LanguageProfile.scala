package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.SourceIdentity
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.arduinocode.ArduinoProfile
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.javacode.JavaProfile
import it.evadid.vm.conversion.pythoncode.PythonProfile
import it.evadid.vm.conversion.snapcode.SnapProfile
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.layer.{BehaviorDifference, PipelineResult, SyncPipeline}
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, TextBasedProgramModule}
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression}

/** What one programming language is to the program model: the one place code asks a question whose answer depends on
  * the language ([[LanguageProfile.of]]), instead of matching on the language itself. Each language answers every
  * question in its own package (`JavaProfile` next to the Java frontend), mostly by naming its frontend's and writer's
  * parts; a question added here must be answered by every language, so no language falls to another's rule unnoticed.
  *
  * The client asks the same profile how to show a language ([[displayName]], [[mark]], [[view]], [[charted]],
  * [[download]]) and keeps only the parts that need the DOM: the icon files and the editors themselves.
  */
trait LanguageProfile {
  def language: ProgrammingLanguage

  /** The language's name as students read it on tabs, choices and in messages. */
  def displayName: String = language.name

  /** The mark of the language's tabs and choices. */
  def mark: LanguageMark

  /** How students see and edit the language's programs. */
  def view: ProgramView

  /** Whether the editors chart the language's source in the flowchart gutter
    * ([[ProgrammingStateConverter.controlFlow]]).
    */
  def charted: Boolean

  /** The format a program is downloaded in, by the program in this language and the project's title
    * ([[ProgramDownload]]); none for a language without a download.
    */
  def download: Option[(ProgrammingState, String) => ProgrammingProjectFormat]

  /** The writers of the language's source kinds; the first writes a whole program as one text
    * ([[it.evadid.vm.conversion.project.SourceKind.ofText]]). None for a language without a written form (Eva's state is
    * the shared tree itself).
    */
  private[conversion] def writers: Vector[LanguageWriter]

  /** The writer of a whole program in the language as one text or document ([[writers]]' first). */
  private[conversion] final def writer: Option[LanguageWriter] = writers.headOption

  /** Converter 1: `typed`, a program typed in the language depending on `dependencies`, as its state
    * ([[ProgrammingStateConverter.readState]]); fails for a language without one typed.
    */
  private[conversion] def stateReading(typed: String, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState]

  /** The steps writing a program as a state of the language, its writer's patterns first: a text module, a Snap
    * document, or the shared tree itself.
    */
  private[conversion] def stateWriting: SyncPipeline[ProgrammingStateBeExpression, ProgrammingState]

  /** How the modules of a program in the language see each other's definitions. */
  private[conversion] def moduleScope: ModuleScope = ModuleScope.Shared

  /** How the language's source writes a statement or value, and the source an unsupported part keeps; none for a
    * language whose programs are not text (Eva's state is the shared tree itself).
    */
  def syntax: Option[SourceSyntax]

  /** One statement or value as the language writes it ([[SourceSyntax.fragment]]), names spelled in `humanLanguage`. */
  final def fragment(value: BeExpression, humanLanguage: HumanLanguage): Option[String] = syntax.map(_.fragment(value, humanLanguage))

}

/** The profile of a language the program model reads from its source ([[it.evadid.vm.conversion.layer.LanguageFrontend]],
  * which names its profile): what binding its reading needs.
  */
trait ReadLanguageProfile extends LanguageProfile {
  /** How the language's source writes, which binding keeps where nothing bound stands for a part. */
  def sourceSyntax: SourceSyntax

  override def syntax: Option[SourceSyntax] = Some(sourceSyntax)

  /** The forms of the shared tree the language's writer writes otherwise, which binding reports
    * ([[it.evadid.vm.conversion.binding.WrittenForms]]).
    */
  private[conversion] def writtenForms: WrittenForms

  /** Whether a variable hides a function of its name, as `g(2)` of a parameter `g` calls its value: Java and Snap tell the
    * two apart.
    */
  private[conversion] def variablesHideFunctions: Boolean

  /** The behavior differences that only a bound program's types show, each at its statement of `origins`
    * ([[it.evadid.vm.conversion.layer.BehaviorDifference]]).
    */
  private[conversion] def boundDifferences(origins: Map[SourceIdentity[BeExpression], CodeLocation]): Vector[Diagnostic] = Vector.empty

  /** What reading reports where a source of the language writes a negative position in a list or text
    * ([[it.evadid.vm.code.usage.BeFunctionCall.positionFromEnd]]), which counts from the end in the shared tree; none
    * where the language means it so or nothing is reported.
    */
  private[conversion] def positionFromEnd: Option[BehaviorDifference]

  /** A program's bound top-level statements in the order and form the language runs them. */
  private[conversion] def arranged(statements: List[BeExpression]): List[BeExpression]
}

/** How a language's source writes what binding keeps as written: a statement or value, and the parts of the source an
  * unsupported form keeps when nothing bound stands for them.
  */
trait SourceSyntax {
  /** One statement or value as the language writes it, names spelled in `humanLanguage`: a block's or a flowchart
    * node's label, and the source an unsupported part keeps.
    */
  def fragment(value: BeExpression, humanLanguage: HumanLanguage): String

  /** How the source names the current object (`this`, `self`). */
  def selfKeyword: String

  /** What ends a simple statement (`;`), empty where the line does. */
  def statementEnd: String

  /** How the source names the class member `name` of `visibility`. */
  def memberName(name: String, visibility: BeVisibility): String = name

  /** The class member's name without what the `source` spells of its visibility in it ([[memberName]]). */
  def plainMemberName(source: String): String = source

  /** `className` constructed with the written `arguments`. */
  def construction(className: String, arguments: Seq[String]): String

  /** The head of a loop over the items of the written `collection`. */
  def forEachHead(variable: String, collection: String): String

  /** The head of a handler of errors of the class `caught`. */
  def handlerHead(caught: String): String
}

/** How a program's modules see each other's definitions, which decides how each is written by itself
  * ([[ModuleConversion.rewriting]]).
  */
private[conversion] enum ModuleScope {
  /** All modules are one scope: a definition has the same name in each (Java's classes). */
  case Shared
  /** Each module has its own and imports the others' definitions: `connected` gives the modules written each by itself,
    * one for each module of the source, their imports; none where no import gives a module what it uses.
    */
  case Own(connected: (Vector[TextBasedProgramModule], Vector[TextBasedProgramModule]) => Option[Vector[TextBasedProgramModule]])
}

/** The mark of a language's tabs and choices, which the client draws as an icon. */
enum LanguageMark {
  case Java, Python, Snap, Blocks
  /** Source code in general: a language without a mark of its own. */
  case Source
}

/** How students see and edit a language's programs. */
enum ProgramView {
  /** As source text, in the code editors. */
  case Text
  /** As Snap's blocks. */
  case SnapBlocks
  /** As Eva's block program over the shared tree. */
  case EvaBlocks
}

object LanguageProfile {
  /** Every language with a profile: those the program model reads, writes or holds. */
  val all: Vector[LanguageProfile] = Vector(JavaProfile, PythonProfile, ArduinoProfile, SnapProfile, EvaProfile)

  /** The profile of `language`; none for a language the program model does not know (SQL, Rust, …). */
  def of(language: ProgrammingLanguage): Option[LanguageProfile] = all.find(_.language == language)

  /** The name students read for `language` ([[LanguageProfile.displayName]]); a language without a profile by its own name. */
  def displayName(language: ProgrammingLanguage): String = of(language).fold(language.name)(_.displayName)

  /** The mark of `language` ([[LanguageProfile.mark]]); a language without a profile is marked as source code. */
  def mark(language: ProgrammingLanguage): LanguageMark = of(language).fold(LanguageMark.Source)(_.mark)

  /** How programs of `language` are shown ([[LanguageProfile.view]]); a language without a profile as text. */
  def view(language: ProgrammingLanguage): ProgramView = of(language).fold(ProgramView.Text)(_.view)
}
