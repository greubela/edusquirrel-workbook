package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.core.datastructures.user.FractionalEditorMode as Mode
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.editing.commits.CodeComponentEditorState

/** Where a [[CodeComponentEditor]] is: the `navigation`'s mode and selection over the committed program's
  * `committedDiagram`, the module it edits and what its editors show.
  *
  * The selection's module is the focused one: choosing an entry focuses its module once the drafts are committed
  * ([[CodeComponentCommits.focusOn]]), and the editors show the selection only once its module is focused ([[shown]]),
  * so one click opens an entry of another module. Switching the mode or entry and following a name commit the drafts
  * first. Its [[binders]] keep the focus, the state's shown definition (`currentlyShowing`) and a renamed selection in
  * step with it, and select what the editor's owner asks for (`target`).
  */
final class CodeComponentSelection(state: Var[CodeComponentEditorState], navigation: CodeComponentNavigation,
    commits: CodeComponentCommits, committedDiagram: StrictSignal[UmlClassDiagram], target: Signal[Option[StructurePath]]) {

  /** The selection the editors show: the navigation's, once its module is the focused one; none while it is not. */
  val shown: Signal[Option[UmlEntityKey]] = navigation.selection.combineWith(state.signal)
    .map((key, current) => key.filter(found => current.diagram.moduleOf(found).forall(_ == current.focus))).distinct

  /** A diagram click: an entry of another module is chosen only once the focused module's drafts are committed, as
    * focusing its module needs ([[CodeComponentEditorState.focusedOn]]). The state a click's commit and focus set is
    * written after the click's transaction, so whether the module is focused is read from what focusing returns.
    */
  val choose: Observer[UmlEntityKey] = Observer { key =>
    state.now().diagram.moduleOf(key).filter(_ != state.now().focus) match {
      case Some(module) => if commits.focusOn(module).focus == module then navigation.choose.onNext(key)
      case None =>
        commits.forceCommit()
        navigation.choose.onNext(key)
    }
  }

  /** Switches the mode, its drafts committed first. */
  def switchTo(mode: Mode): Unit = {
    commits.forceCommit()
    navigation.switchTo(mode)
  }

  /** Chooses the definition a name clicked with Ctrl or Cmd leads to, its drafts committed first. */
  def goTo(name: String): Unit = {
    commits.forceCommit()
    navigation.goTo(name)
  }

  /** Whether the mode `choice` can be switched to: any while the sources read structurally (`structureReady`); else
    * the shown one, so an unbalanced draft keeps its editor, UML Mode, whose diagram shows what still reads (its
    * entries and buttons wait meanwhile, [[CodeComponentDiagram]]), and from UML Mode, which shows no source, either
    * editor.
    */
  def reachable(structureReady: Signal[Boolean])(choice: Mode): Signal[Boolean] = structureReady.combineWith(navigation.mode)
    .map((ready, current) => ready || choice == current || choice == Mode.Uml || current == Mode.Uml).distinct

  /** The definition the editor shows of `current`: what the navigation shows in its committed program, or the whole
    * program.
    */
  private def showing(current: CodeComponentEditorState): StructurePath = {
    val diagram = current.committedDiagram
    navigation.position.shown(diagram).flatMap(diagram.pathOf).getOrElse(StructurePath.program)
  }

  /** Changes of what the editor shows; each writes [[showing]] of the state as it is then, so the last one wins. */
  private val currentlyShowing: Signal[StructurePath] = navigation.shown.combineWith(committedDiagram)
    .map((key, diagram) => key.flatMap(diagram.pathOf).getOrElse(StructurePath.program)).distinct

  /** The committed diagram before and after each of its changes. */
  private val diagramChanges: EventStream[(UmlClassDiagram, UmlClassDiagram)] =
    committedDiagram.distinct.scanLeft(diagram => (diagram, diagram))((pair, next) => (pair._2, next)).changes

  /** A committed rename keeps the mode on the renamed entry, the state records what the editor shows, and the
    * selection's module is focused.
    */
  val binders: Seq[Modifier[HtmlElement]] = Seq(
    diagramChanges --> ((previous, next) => navigation.rename(previous, next)),
    currentlyShowing --> (_ => if state.now().currentlyShowing != showing(state.now()) then
      state.update(current => current.copy(currentlyShowing = showing(current)))),
    navigation.selection --> (_.foreach(key => state.now().diagram.moduleOf(key).foreach(commits.focusOn))))

  /** Selects the definition the editor's owner selected for it: the whole program's diagram, or the entry of its path.
    * Bound after the editors open what is [[shown]].
    */
  val targeting: Modifier[HtmlElement] = target --> (_.foreach(path => if path.isProgram then navigation.switchTo(Mode.Uml)
    else committedDiagram.now().entityOf(path).foreach(navigation.choose.onNext)))
}
