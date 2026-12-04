package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.editing.commits.ProgramCommits
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.SourceSpan


/** A structured answer `S` as the named sources a [[FragmentCodeEditor]] edits: Java's classes, Python's classes
  * and module. The printed program writes them where the program text holds them ([[written]]).
  */
trait FragmentSource[S] {
  def language: ProgrammingLanguage

  /** The sources in program order (Python's module last). */
  def sources(state: S): Seq[(BeEntityName, String)]

  def source(state: S, owner: BeEntityName): Option[String]

  /** The libraries the program depends on, which its sources are read with. */
  def dependencies(state: S): Set[BeDependency]

  /** `state` with `owner`'s source replaced by `code`, and the owner's key afterwards (a renamed class). */
  def updated(state: S, owner: BeEntityName, code: String): (S, BeEntityName)

  /** The printed program with where each source is written in it: fragments, marks and flags are placed through it. */
  def written(state: S): ProgramOwners.Written

  /** Whether `[start, end)` of one owner's source `code` holds only whitespace and comments besides `spans`. */
  def onlyTriviaAround(code: String, start: Int, end: Int, spans: Seq[SourceSpan]): Boolean

  /** Whether `code` closes its brackets, strings and comments. */
  def balanced(code: String): Boolean

  /** Whether all that `shown` shows is committed in `current`: no draft of either changes `current`'s committed program. */
  def committedIn(shown: S, current: S): Boolean
}
object FragmentSource {
  /** A structure editor's state ([[CodeComponentEditorState]]) as its shown owners; the editors of a language pass
    * their instance explicitly, as both share the state type.
    */
  private abstract class Owners(val language: ProgrammingLanguage) extends FragmentSource[CodeComponentEditorState] {
    def written(state: CodeComponentEditorState): ProgramOwners.Written = state.written
    def dependencies(state: CodeComponentEditorState): Set[BeDependency] = state.availableDependencies
    def onlyTriviaAround(code: String, start: Int, end: Int, spans: Seq[SourceSpan]): Boolean =
      ProgrammingStateConverter.source(code, language).onlyTriviaAround(start, end, spans)
    def balanced(code: String): Boolean = ProgrammingStateConverter.source(code, language).balanced
    def committedIn(shown: CodeComponentEditorState, current: CodeComponentEditorState): Boolean =
      !current.pending && (if shown.fullProgram == current.fullProgram then !shown.pending
        else !ProgramCommits.pending(current.fullProgram, ProgramCommits.drafts(current.fullProgram, shown.owners)))

    /** A class is stored under the class its source declares ([[ProgramOwners.keyAfter]]). */
    def updated(state: CodeComponentEditorState, owner: BeEntityName, code: String): (CodeComponentEditorState, BeEntityName) = {
      val key = ProgramOwners.keyAfter(language, owner, code, state.owners.map(_._1).filterNot(_ == owner))
      (state.withOwners(state.owners.map((name, value) => if name == owner then key -> code else name -> value)), key)
    }
  }

  val java: FragmentSource[CodeComponentEditorState] = new Owners(Java) {
    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] = state.definedClasses.toSeq
    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] = state.definedClasses.get(owner)
  }

  val python: FragmentSource[CodeComponentEditorState] = new Owners(Python) {
    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] = state.owners.filter(_._2.nonEmpty)
    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] =
      if owner == PythonMethodEditing.module then Some(state.mainScript) else state.definedClasses.get(owner)
  }
}
