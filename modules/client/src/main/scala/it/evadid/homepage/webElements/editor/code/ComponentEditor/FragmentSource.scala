package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.editing.commits.CommitSize
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation


/** A structured answer `S` as the named sources a [[FragmentCodeEditor]] edits: Java's classes, Python's classes
  * and module. The printed program joins `sources` with a blank line.
  */
trait FragmentSource[S] {
  def language: ProgrammingLanguage

  /** The sources in the order the printed program shows them. */
  def sources(state: S): Seq[(BeEntityName, String)]

  def source(state: S, owner: BeEntityName): Option[String]

  /** `state` with `owner`'s source replaced by `code`, and the owner's key afterwards (a renamed class). */
  def updated(state: S, owner: BeEntityName, code: String): (S, BeEntityName)

  def printed(state: S): String

  /** Whether `[start, end)` of one owner's source `code` holds only whitespace and comments besides `spans`. */
  def onlyTriviaAround(code: String, start: Int, end: Int, spans: Seq[SourceSpan]): Boolean

  /** Whether `code` closes its brackets, strings and comments. */
  def balanced(code: String): Boolean

  /** The answer's sources as edited, committed or not. */
  def edited(state: S): S

  /** `answer` with `view`'s sources as its edited ones. */
  def withEdited(answer: S, view: S): S

  /** `answer` with its uncommitted changes up to `upTo` committed. */
  def committed(answer: S, upTo: CommitSize): S
}
object FragmentSource {
  /** Java's and Python's internal representation as its owners ([[ProgrammingStateInternalRepresentation.owners]]); the
    * editors of a language pass their instance explicitly, as both share the state type.
    */
  private abstract class Owners(val language: ProgrammingLanguage) extends FragmentSource[ProgrammingStateInternalRepresentation] {
    def printed(state: ProgrammingStateInternalRepresentation): String = state.text
    def onlyTriviaAround(code: String, start: Int, end: Int, spans: Seq[SourceSpan]): Boolean =
      ProgrammingStateConverter.source(code, language).onlyTriviaAround(start, end, spans)
    def balanced(code: String): Boolean = ProgrammingStateConverter.source(code, language).balanced
    def edited(state: ProgrammingStateInternalRepresentation): ProgrammingStateInternalRepresentation = state.edited
    def withEdited(answer: ProgrammingStateInternalRepresentation, view: ProgrammingStateInternalRepresentation): ProgrammingStateInternalRepresentation =
      answer.withEdited(view)
    def committed(answer: ProgrammingStateInternalRepresentation, upTo: CommitSize): ProgrammingStateInternalRepresentation = answer.committed(upTo)
  }

  val java: FragmentSource[ProgrammingStateInternalRepresentation] = new Owners(Java) {
    def sources(state: ProgrammingStateInternalRepresentation): Seq[(BeEntityName, String)] = state.definedClasses.toSeq
    def source(state: ProgrammingStateInternalRepresentation, owner: BeEntityName): Option[String] = state.definedClasses.get(owner)

    /** A class whose edited declaration names another class that is not yet defined keeps its position under the new name. */
    def updated(state: ProgrammingStateInternalRepresentation, owner: BeEntityName, code: String): (ProgrammingStateInternalRepresentation, BeEntityName) = {
      val key = declaredJavaClass(code).filterNot(name => state.definedClasses.keys.exists(sameName(_, name))).getOrElse(owner)
      (state.withClasses(state.definedClasses.toVector.map((name, value) => if name == owner then key -> code else name -> value)), key)
    }
  }

  val python: FragmentSource[ProgrammingStateInternalRepresentation] = new Owners(Python) {
    def sources(state: ProgrammingStateInternalRepresentation): Seq[(BeEntityName, String)] = state.owners.filter(_._2.nonEmpty)
    def source(state: ProgrammingStateInternalRepresentation, owner: BeEntityName): Option[String] = PythonMethodEditing.source(state, owner)
    def updated(state: ProgrammingStateInternalRepresentation, owner: BeEntityName, code: String): (ProgrammingStateInternalRepresentation, BeEntityName) =
      (PythonMethodEditing.updated(state, owner, code), PythonMethodEditing.ownerAfter(owner, code))
  }

  /** The name of the first Java class declared in `source`. */
  def declaredJavaClass(source: String): Option[BeEntityName] =
    ProgrammingStateConverter.source(source, Java).declarations.classes.headOption.map(owner => BeEntityName.fromCodeString(owner.name))

  def sameName(left: BeEntityName, right: BeEntityName): Boolean =
    left.universalInterpretation() == right.universalInterpretation()
}
