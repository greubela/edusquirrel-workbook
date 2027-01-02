package it.evadid.homepage.webElements.editor.code.component

import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage}
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.state.ProgrammingStateTextBased

/** What differs per language in reading a structure editor's state ([[CodeComponentEditorState]]) as the named
  * sources an [[OwnerCodeEditor]] edits: its classes and its module code (Python's, a `.jsh` module's loose
  * statements). The state's printed program writes them where the program text holds them
  * ([[CodeComponentEditorState.written]]), which places fragments, marks and flags.
  */
sealed abstract class OwnerSources(val language: ProgrammingLanguage) {
  /** The sources in program order (Python's module last). */
  def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)]

  def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String]

  /** The spans of `owner`'s own declaration in its source `code`, e.g. a class with its imports; none for an owner that
    * never holds more (Python's module).
    */
  def declaration(owner: BeEntityName, code: String): Seq[SourceSpan]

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

object OwnerSources {
  /** Java's classes, and a `.jsh` module's loose statements. */
  val java: OwnerSources = new OwnerSources(Java) {
    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] =
      state.owners.filter((owner, code) => owner != PythonMethodEditing.module || code.nonEmpty)

    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] =
      if owner == PythonMethodEditing.module && state.holdsModuleCode then Some(state.mainScript) else state.definedClasses.get(owner)

    /** The class with its imports. */
    def declaration(owner: BeEntityName, code: String): Seq[SourceSpan] = {
      val declarations = ProgrammingStateConverter.source(code, Java).declarations
      declarations.topLevelClasses.filterNot(_.library).take(1).map(_.span) ++ declarations.preamble
    }
  }

  /** An Arduino sketch: module code only, its structs included ([[it.evadid.vm.conversion.ParsedProgram.classes]]). */
  val arduino: OwnerSources = new OwnerSources(AppLanguage.ArduinoC) {
    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] = state.owners.filter(_._2.nonEmpty)

    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] =
      Option.when(owner == PythonMethodEditing.module)(state.mainScript)

    def declaration(owner: BeEntityName, code: String): Seq[SourceSpan] = Nil
  }

  /** The classes and module code of a `language` whose texts hold both (Python, Scala). */
  def ofModule(language: ProgrammingLanguage): OwnerSources = new OwnerSources(language) {
    override def asTyped(code: String): String = ProgrammingStateTextBased.readModule(code, this.language).text

    def sources(state: CodeComponentEditorState): Seq[(BeEntityName, String)] = state.owners.filter(_._2.nonEmpty)

    def source(state: CodeComponentEditorState, owner: BeEntityName): Option[String] =
      if owner == PythonMethodEditing.module then Some(state.mainScript) else state.definedClasses.get(owner)

    /** A class, with its companion object; the module is the whole program's own source and never holds more. */
    def declaration(owner: BeEntityName, code: String): Seq[SourceSpan] =
      if owner == PythonMethodEditing.module then Nil
      else ProgrammingStateConverter.source(code, this.language).declarations.topLevelClasses.headOption.toSeq
        .flatMap(found => found.span +: found.companion.map(_.span).toSeq)
  }
}
