package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

/** What differs per language in reading a structure editor's state ([[CodeComponentEditorState]]) as the named
  * sources a [[FragmentCodeEditor]] edits: its classes and its module code (Python's, a `.jsh` module's loose
  * statements). The state's printed program writes them where the program text holds them
  * ([[CodeComponentEditorState.written]]), which places fragments, marks and flags.
  */
sealed abstract class FragmentSource(val language: ProgrammingLanguage) {
  /** The sources in program order (Python's module last). */
  def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)]

  def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String]

  /** `code` as a source holding a whole module reads it when typed ([[updated]]): Python's open blocks with `pass`. The
    * editor keeps its text while the source shows that reading of it.
    */
  def asTyped(code: String): String = code

  /** Whether `[start, end)` of one owner's source `code` holds only whitespace and comments besides `spans`. */
  def onlyTriviaAround(code: String, start: Int, end: Int, spans: Seq[SourceSpan]): Boolean =
    ProgrammingStateConverter.source(code, language).onlyTriviaAround(start, end, spans)

  /** Whether `code` closes its brackets, strings and comments. */
  def balanced(code: String): Boolean = ProgrammingStateConverter.source(code, language).balanced

  /** `state` with `owner`'s source replaced by `code`, and the owner's key afterwards: a class is stored under the class
    * its source declares ([[ProgramOwners.keyAfter]]). The module code of a module holding nothing else is the module's
    * whole text, read as typed ([[CodeComponentEditorState.withText]]: Python's open blocks with `pass`).
    */
  def updated(state: CodeComponentEditorState, owner: BeEntityName, code: String): (CodeComponentEditorState, BeEntityName) =
    if owner == PythonMethodEditing.module && state.owners.map(_._1) == Vector(owner) then (state.withText(code), owner)
    else {
      val key = ProgramOwners.keyAfter(language, owner, code, state.owners.map(_._1).filterNot(_ == owner))
      (state.withOwners(state.owners.map((name, value) => if name == owner then key -> code else name -> value)), key)
    }
}

object FragmentSource {
  /** Java's classes, and a `.jsh` module's loose statements. */
  val java: FragmentSource = new FragmentSource(Java) {
    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] =
      state.owners.filter((owner, code) => owner != PythonMethodEditing.module || code.nonEmpty)
    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] =
      if owner == PythonMethodEditing.module && state.holdsModuleCode then Some(state.mainScript) else state.definedClasses.get(owner)
  }

  /** Python's classes and module code. */
  val python: FragmentSource = new FragmentSource(Python) {
    override def asTyped(code: String): String = ProgrammingStateTextBased.fromRaw(code, Python, Set.empty).text
    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] = state.owners.filter(_._2.nonEmpty)
    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] =
      if owner == PythonMethodEditing.module then Some(state.mainScript) else state.definedClasses.get(owner)
  }
}
