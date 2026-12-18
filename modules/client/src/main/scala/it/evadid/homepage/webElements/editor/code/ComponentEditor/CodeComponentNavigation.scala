package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey, UmlEntityKind}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.core.datastructures.user.FractionalEditorMode as Mode

/** What a [[CodeComponentEditor]] shows: its editing mode, the configuration's `mode`, and the entry selected in the
  * class diagram of the committed answer (`diagram`), never of its drafts.
  *
  * Both change together, in one transaction, only through the transitions of [[CodeComponentNavigation.Position]].
  * The editor opens at the program's entry point `entry` in the configured mode ([[Position.initial]]). Choosing a
  * class or member picks the matching mode; switching to a mode picks a matching entry; a function renamed or
  * rewritten in Function Mode stays selected once committed; a committed draft that grew beyond its entry widens the
  * mode.
  *
  * Function Mode shows a function only while everything outside it is committed and readable (`functionBlocked`):
  * otherwise choosing it, switching to it or going to a definition lands in Class Mode on the function's class instead,
  * and [[refused]] says so until the next such move. The function editor would hide the rest of the program's drafts
  * and unreadable code, which then could not be seen or fixed. Following an edited function and widening are not
  * choices and stay as they are.
  */
final class CodeComponentNavigation(configuredMode: Var[Mode], entry: CodeComponentNavigation.Position,
    diagram: StrictSignal[UmlClassDiagram], functionBlocked: UmlEntityKey => Boolean = _ => false) {

  import CodeComponentNavigation.*

  private val selected = Var(Option.empty[UmlEntityKey])
  private val refusedFunction = Var(false)
  move(_ => Position.initial(entry, configuredMode.now(), diagram.now()))

  val mode: Signal[Mode] = configuredMode.signal.distinct
  val selection: Signal[Option[UmlEntityKey]] = selected.signal.distinct

  /** What the diagram highlights: what the mode shows ([[Position.highlight]]). The selection itself is kept, so a
    * mode switched to again continues where it was.
    */
  val highlighted: Signal[Option[UmlEntityKey]] =
    configuredMode.signal.combineWith(selected.signal, diagram).map((mode, key, classes) => Position(mode, key).highlight(classes)).distinct

  /** What the editor shows ([[Position.shown]]): none in UML Mode. */
  val shown: Signal[Option[UmlEntityKey]] =
    configuredMode.signal.combineWith(selected.signal, diagram).map((mode, key, classes) => Position(mode, key).shown(classes)).distinct

  /** The current mode and selection. */
  def position: Position = Position(configuredMode.now(), selected.now())

  /** Whether the last move into Function Mode landed in Class Mode, as the rest of the program holds drafts. */
  val refused: Signal[Boolean] = refusedFunction.signal.distinct

  /** A transition that keeps the position writes nothing: the configuration it belongs to stays as it is. A transition
    * into Function Mode on a blocked function shows its class in Class Mode instead.
    */
  private def move(transition: Position => Position, guarded: Boolean = true): Unit = {
    val current = position
    val wanted = transition(current)
    if wanted != current then {
      val refusing = guarded && wanted.mode == Mode.Function && wanted.selection.exists(functionBlocked)
      val next = if refusing then wanted.copy(mode = Mode.Class) else wanted
      Var.set(configuredMode -> next.mode, selected -> next.selection, refusedFunction -> refusing)
    }
  }

  /** A click in the diagram, or an entry that was just added. */
  val choose: Observer[UmlEntityKey] = Observer(key => move(_.choose(key)))

  def switchTo(next: Mode): Unit = move(_.switchTo(next, diagram.now()))

  /** Shows the whole fragment of the editor of mode `from` once it holds several declarations. */
  def widen(from: Mode, scope: Scope): Unit = move(_.widen(from, scope, diagram.now()), guarded = false)

  /** Keeps the edited function, now at `key` of the answer, selected while its source changes in Function Mode. */
  def follow(key: Option[UmlEntityKey]): Unit = move(_.follow(key), guarded = false)

  /** Whether a name leads to a definition near the selection ([[Position.definition]]). */
  val definitions: Signal[String => Boolean] = diagram.combineWith(selected.signal)
    .map((classes, key) => name => Position.definition(name, classes, key).nonEmpty)

  /** Chooses the definition that `name` leads to near the selection ([[Position.definition]]), as a click in the diagram
    * does; nothing for a name that leads to none.
    */
  def goTo(name: String): Unit = move(current => Position.definition(name, diagram.now(), current.selection).fold(current)(current.choose))

  /** Moves to `entry`, the entry point of a program that got definitions, while the editor still shows the empty program
    * it opened on: UML Mode with nothing selected ([[Position.initial]] of an empty program).
    */
  def opened(entry: Position): Unit = move(current => if current == Position(Mode.Uml, None) then entry else current)

  /** Keeps the mode on the entry that a committed rename turned the selection into ([[Position.renamed]]). */
  def rename(previous: UmlClassDiagram, next: UmlClassDiagram): Unit = move(_.renamed(previous, next), guarded = false)
}

object CodeComponentNavigation {
  def isFunction(key: UmlEntityKey): Boolean = key.member.exists(_.kind == UmlEntityKind.Function)

  final case class Position(mode: Mode, selection: Option[UmlEntityKey]) {
    def choose(key: UmlEntityKey): Position = Position(if isFunction(key) then Mode.Function else Mode.Class, Some(key))

    def switchTo(next: Mode, diagram: UmlClassDiagram): Position = next match {
      case Mode.Class if selection.isEmpty => Position(next, diagram.classes.headOption.map(_.key))
      case Mode.Function if !selection.exists(isFunction) =>
        val owner = selection.flatMap(key => diagram.classes.find(_.name == key.className))
        Position(next, owner.orElse(diagram.classes.headOption).flatMap(_.functions.headOption).map(_.key).orElse(selection))
      case _ => copy(mode = next)
    }

    /** Class Mode shows the methods of one class: a function's draft holding more widens to it. A class's draft holding
      * more (another class, code beside it) stays in Class Mode; its commit places what it holds
      * ([[it.evadid.vm.editing.commits.CodeComponentEditorState.committed]]). Only the open editor widens.
      */
    def widen(from: Mode, scope: Scope, diagram: UmlClassDiagram): Position =
      if mode != from then this
      else scope match {
        case Scope.Owner if mode == Mode.Function =>
          Position(Mode.Class, selection.flatMap(key => diagram.classes.find(_.name == key.className)).map(_.key).orElse(selection))
        case _ => this
      }

    /** The function in Function Mode, its class (or the chosen class or attribute) in Class Mode, the selection in UML
      * Mode, where the next choice continues.
      */
    def highlight(diagram: UmlClassDiagram): Option[UmlEntityKey] = mode match {
      case Mode.Function | Mode.Uml => selection
      case Mode.Class => selection.filter(isFunction).flatMap(key => diagram.classes.find(_.name == key.className)).map(_.key).orElse(selection)
    }

    /** The entry the editor shows: what it highlights, except in UML Mode, which shows the whole program. */
    def shown(diagram: UmlClassDiagram): Option[UmlEntityKey] = if mode == Mode.Uml then None else highlight(diagram)

    /** The mode kept on the entry that took the place of the selection when `previous` became `next` by a rename
      * ([[Position.renamedKey]]); any other selection stays.
      */
    def renamed(previous: UmlClassDiagram, next: UmlClassDiagram): Position = selection match {
      case Some(key) if next.entity(key).isEmpty => Position.renamedKey(key, previous, next).fold(this)(found => copy(selection = Some(found)))
      case _ => this
    }

    /** A function not found in the answer never falls back to its class. */
    def follow(key: Option[UmlEntityKey]): Position =
      if mode != Mode.Function then this
      else key.filter(isFunction).fold(this)(found => copy(selection = Some(found)))
  }

  object Position {
    /** The entry of `next` that took the place of `key` of `previous` in a rename: as many classes, and in its class as
      * many members, with exactly one of them, of the kind of `key`, named anew. A renamed class keeps its members'
      * names. `None` when the counts differ or the rename is ambiguous.
      */
    def renamedKey(key: UmlEntityKey, previous: UmlClassDiagram, next: UmlClassDiagram): Option[UmlEntityKey] = {
      def replacement[A](before: Seq[A], after: Seq[A], found: A, same: (A, A) => Boolean): Option[A] =
        if after.contains(found) then Some(found)
        else Option.when(before.size == after.size)((before.filterNot(after.contains), after.filterNot(before.contains))).collect {
          case (Seq(gone), Seq(added)) if gone == found && same(gone, added) => added
        }

      def classes(diagram: UmlClassDiagram) = diagram.editable.classes

      for {
        className <- replacement(classes(previous).map(_.name), classes(next).map(_.name), key.className, (_, _) => true)
        renamed <- key.member.fold(Option(UmlEntityKey(className, None))) { member =>
          def members(diagram: UmlClassDiagram, name: String) =
            classes(diagram).find(_.name == name).toSeq.flatMap(_.members.flatMap(_.key.member))

          replacement(members(previous, key.className), members(next, className), member, _.kind == _.kind)
            .map(found => UmlEntityKey(className, Some(found)))
        }
      } yield renamed
    }

    /** The definition a name in the source leads to: the class of that name, else the function of that name in the
      * class of `near` or, if there is none there, in exactly one class (its first overload). Variables and attributes
      * lead nowhere.
      */
    def definition(name: String, diagram: UmlClassDiagram, near: Option[UmlEntityKey]): Option[UmlEntityKey] = {
      val classes = diagram.editable.classes
      classes.find(_.name == name).map(_.key).orElse {
        val functions = classes.flatMap(_.functions.map(_.key)).filter(_.member.exists(_.name == name))
        val candidates = Some(functions.filter(key => near.exists(_.className == key.className))).filter(_.nonEmpty).getOrElse(functions)
        candidates.headOption.filter(first => candidates.forall(_.className == first.className))
      }
    }

    /** The configured `mode` at the program's `entry` point. A program without an entry function opens where its
      * entry point does (its main class or module code, or the diagram) instead of Function Mode; any other mode is kept.
      */
    def initial(entry: Position, mode: Mode, diagram: UmlClassDiagram): Position =
      if mode == Mode.Function && !entry.selection.exists(isFunction) then entry
      else entry.switchTo(mode, diagram)
  }
}
