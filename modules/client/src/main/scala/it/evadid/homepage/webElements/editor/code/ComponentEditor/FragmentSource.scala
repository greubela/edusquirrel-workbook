package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased


/** A structured answer `S` as the named sources a [[FragmentCodeEditor]] edits: its classes and its module code
  * (Python's, a `.jsh` module's loose statements). The printed program writes them where the program text holds them
  * ([[written]]).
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

  /** `code` as a source holding a whole module reads it when typed ([[updated]]): Python's open blocks with `pass`. The
    * editor keeps its text while the source shows that reading of it.
    */
  def asTyped(code: String): String = code

  /** Whether `shown` held nothing to commit, or the committed program changed (a commit, whole or in parts) between
    * `shown` and `current`.
    */
  def committedSince(shown: S, current: S): Boolean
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
    def committedSince(shown: CodeComponentEditorState, current: CodeComponentEditorState): Boolean =
      shown.fullProgram != current.fullProgram || shown.focus != current.focus || !shown.pending

    /** A class is stored under the class its source declares ([[ProgramOwners.keyAfter]]). The module code of a module
      * holding nothing else is its full source, read as typed there ([[CodeComponentEditorState.withText]]: Python's
      * open blocks with `pass`).
      */
    def updated(state: CodeComponentEditorState, owner: BeEntityName, code: String): (CodeComponentEditorState, BeEntityName) =
      if owner == PythonMethodEditing.module && state.owners.map(_._1) == Vector(owner) then (state.withText(code), owner)
      else {
        val key = ProgramOwners.keyAfter(language, owner, code, state.owners.map(_._1).filterNot(_ == owner))
        (state.withOwners(state.owners.map((name, value) => if name == owner then key -> code else name -> value)), key)
      }
  }

  val java: FragmentSource[CodeComponentEditorState] = new Owners(Java) {
    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] =
      state.owners.filter((owner, code) => owner != PythonMethodEditing.module || code.nonEmpty)
    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] =
      if owner == PythonMethodEditing.module && state.holdsModuleCode then Some(state.mainScript) else state.definedClasses.get(owner)
  }

  val python: FragmentSource[CodeComponentEditorState] = new Owners(Python) {
    override def asTyped(code: String): String = ProgrammingStateTextBased.fromRaw(code, Python, Set.empty).text
    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] = state.owners.filter(_._2.nonEmpty)
    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] =
      if owner == PythonMethodEditing.module then Some(state.mainScript) else state.definedClasses.get(owner)
  }
}
