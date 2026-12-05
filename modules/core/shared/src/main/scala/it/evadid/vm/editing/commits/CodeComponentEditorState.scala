package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.{ConvertibleToProgrammingState, ProgrammingState, ProgrammingStateTextBased, PseudoProgrammingState}
import it.evadid.core.util.io.serializer.DefaultSerializer
import upickle.default.*

import scala.collection.immutable.VectorMap

/** What a code component editor holds locally while it is shown: the committed answer (`fullProgram`), the definition
  * its editor shows (`currentlyShowing`, the whole program in Program Mode) and the drafts not yet committed, keyed by
  * the paths of the definitions they replace ([[ProgramCommits.Drafts]]). Keystrokes change only the drafts; commits
  * ([[ProgramCommits.automatic]], [[ProgramCommits.forced]]) move them into `fullProgram` and the central answer.
  *
  * The structure editors read and change it as owners ([[owners]]: Java's classes, Python's classes and module), as
  * they show them: drafts keep the text as written.
  *
  * It is no programming state: converting it commits its drafts (a pipeline step,
  * [[it.evadid.vm.conversion.ProgrammingStateConverter.convert]]). Held as an answer
  * ([[PseudoProgrammingState.of]]), it is only ever a TEMPORARY one: the drafts a forced commit leaves, kept across a
  * reload ([[opened]]).
  */
final case class CodeComponentEditorState(fullProgram: ProgrammingStateTextBased, currentlyShowing: StructurePath,
    uncommittedChanges: ProgramCommits.Drafts) extends ConvertibleToProgrammingState.CodeEditorState {

  /** The owners as the editors show them: committed, with the drafts in place ([[ProgramCommits.shown]]). */
  lazy val owners: ProgramCommits.Owners =
    if uncommittedChanges.isEmpty then fullProgram.owners else ProgramCommits.shown(fullProgram, uncommittedChanges)

  /** The shown classes: Java's owners; Python's owners without the module. */
  lazy val definedClasses: VectorMap[BeEntityName, String] = VectorMap.from(owners.filterNot(_._1 == PythonMethodEditing.module))

  /** Python's shown module code; empty for Java. */
  def mainScript: String = owners.find(_._1 == PythonMethodEditing.module).fold("")(_._2)

  /** The program as shown, drafts included: what the class diagram and the full source show. */
  lazy val program: ProgrammingStateTextBased = ProgramCommits.showing(fullProgram, uncommittedChanges)

  /** The class diagram of the shown program, drafts included. */
  lazy val diagram: UmlClassDiagram = ProgrammingStateConverter.umlDiagram(program)

  /** The editable classes of the committed program's class diagram: the mode, the selection and what the editor shows
    * follow it, so drafts alone, read or not, never change them.
    */
  lazy val committedDiagram: UmlClassDiagram = ProgrammingStateConverter.umlDiagram(fullProgram).editable

  /** The shown program's text with where each shown owner is written in it ([[ProgramCommits.written]], as [[program]]
    * writes them): the fragment editors place their fragments, marks and flags through it.
    */
  lazy val written: ProgramOwners.Written = ProgramCommits.written(fullProgram, uncommittedChanges, owners)

  /** The shown program's text. */
  def text: String = written.text

  /** Whether drafts change the committed text ([[ProgramCommits.pending]]): a commit leaving them is MINOR. */
  lazy val pending: Boolean = ProgramCommits.pending(fullProgram, uncommittedChanges)

  /** This state showing `shown` as its owners: the drafts with which the committed program shows them. */
  def withOwners(shown: ProgramCommits.Owners): CodeComponentEditorState =
    copy(uncommittedChanges = ProgramCommits.drafts(fullProgram, shown))

  /** This state showing the classes `classes` (Python's module code stays). */
  def withClasses(classes: Iterable[(BeEntityName, String)]): CodeComponentEditorState =
    withOwners(classes.toVector ++ owners.filter(_._1 == PythonMethodEditing.module))

  /** This state showing the whole program `shown` (the full source's text, or a structure dialog's result). */
  def withProgram(shown: ProgrammingStateTextBased): CodeComponentEditorState = withOwners(shown.owners)

  /** This state showing the program text `edited` as typed in the full source ([[ProgramCommits.typed]]). */
  def withText(edited: String): CodeComponentEditorState = copy(uncommittedChanges = ProgramCommits.typed(fullProgram, edited))

  /** This state after `commit`. */
  def committed(commit: ProgramCommits.Commit): CodeComponentEditorState =
    copy(fullProgram = commit.program, uncommittedChanges = commit.drafts)

  /** This state on the central answer `answer` after an outside change: drafts of definitions the change left alone
    * stay, the others are dropped ([[ProgramCommits.rebased]]).
    */
  def rebasedOn(answer: ProgrammingStateTextBased): CodeComponentEditorState =
    if answer == fullProgram then this
    else copy(fullProgram = answer, uncommittedChanges = ProgramCommits.rebased(fullProgram, answer, uncommittedChanges))
}

object CodeComponentEditorState {
  /** An editor's state when it is opened on `answer`: nothing drafted, showing the whole program. */
  def of(answer: ProgrammingStateTextBased): CodeComponentEditorState =
    CodeComponentEditorState(answer, StructurePath.program, Map.empty)

  /** An editor's state when it is opened on the central answer `answer`, shown as `committed`: the editor state it holds
    * when it is a pseudo state of one in the same language (its drafts and shown definition restored), else [[of]].
    */
  def opened(answer: ProgrammingState, committed: ProgrammingStateTextBased): CodeComponentEditorState = answer match {
    case PseudoProgrammingState(saved: CodeComponentEditorState, _) if saved.fullProgram == committed => saved
    case _ => of(committed)
  }

  private given ReadWriter[ProgramCommits.Drafts] = DefaultSerializer.canonicalMap(summon[ReadWriter[StructurePath]], readwriter[String])
  @upickle.implicits.key("CodeComponentEditorState")
  private final case class Saved(fullProgram: ProgrammingStateTextBased, currentlyShowing: StructurePath,
      uncommittedChanges: ProgramCommits.Drafts) derives ReadWriter
  /** Persisted only inside a TEMPORARY pseudo state: the committed program, the shown definition and the drafts. */
  given ReadWriter[CodeComponentEditorState] = readwriter[Saved].bimap(
    state => Saved(state.fullProgram, state.currentlyShowing, state.uncommittedChanges),
    saved => CodeComponentEditorState(saved.fullProgram, saved.currentlyShowing, saved.uncommittedChanges))
}
