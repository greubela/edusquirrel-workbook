package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey, UmlEntityKind}
import it.evadid.core.datastructures.user.FractionalEditorMode as Mode

/** What a [[CodeComponentEditor]] shows: its editing mode, the configuration's `mode`, and the entry selected in the
  * class diagram of the committed answer (`diagram`), never of its drafts.
  *
  * Both change together, in one transaction, only through the transitions of [[CodeComponentNavigation.Position]].
  * The editor opens at the program's entry point `entry` in the configured mode ([[Position.initial]]). Choosing a
  * class or member shows it in Class Mode: a chosen function is the focus of its class's code, which follows the
  * functions the reader moves to there ([[focusOn]]); a renamed entry stays selected once committed.
  */
final class CodeComponentNavigation(configuredMode: Var[Mode], entry: CodeComponentNavigation.Position,
    diagram: StrictSignal[UmlClassDiagram]) {

  import CodeComponentNavigation.*

  private val selected = Var(Option.empty[UmlEntityKey])
  move(_ => Position.initial(entry, configuredMode.now(), diagram.now()))

  val mode: Signal[Mode] = configuredMode.signal.distinct
  val selection: Signal[Option[UmlEntityKey]] = selected.signal.distinct

  /** What the diagram highlights: the selection, kept across modes, so a mode switched to again continues where it was. */
  val highlighted: Signal[Option[UmlEntityKey]] = selected.signal.distinct

  /** What the editor shows ([[Position.shown]]): none in UML Mode. */
  val shown: Signal[Option[UmlEntityKey]] =
    configuredMode.signal.combineWith(selected.signal, diagram).map((mode, key, classes) => Position(mode, key).shown(classes)).distinct

  /** The current mode and selection. */
  def position: Position = Position(configuredMode.now(), selected.now())

  /** A transition writes only what it changes: the mode belongs to the editor's configuration, which stays as it is
    * while only the selection moves (as the cursor does, from function to function).
    */
  private def move(transition: Position => Position): Unit = {
    val current = position
    val next = transition(current)
    if next.mode != current.mode then Var.set(configuredMode -> next.mode, selected -> next.selection)
    else if next.selection != current.selection then selected.set(next.selection)
  }

  /** A click in the diagram, or an entry that was just added. */
  val choose: Observer[UmlEntityKey] = Observer(key => move(_.choose(key)))

  def switchTo(next: Mode): Unit = move(_.switchTo(next, diagram.now()))

  /** The function the shown class's code is focused on ([[Position.focus]]). */
  val focus: Signal[Option[UmlEntityKey]] = configuredMode.signal.combineWith(selected.signal).map((mode, key) => Position(mode, key).focus).distinct

  /** Moves the focus to the function `key` of the shown class, where the reader unfolded it or placed the cursor. */
  def focusOn(key: UmlEntityKey): Unit = move(_.focusOn(key))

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
  def rename(previous: UmlClassDiagram, next: UmlClassDiagram): Unit = move(_.renamed(previous, next))
}

object CodeComponentNavigation {
  def isFunction(key: UmlEntityKey): Boolean = key.member.exists(_.kind == UmlEntityKind.Function)

  final case class Position(mode: Mode, selection: Option[UmlEntityKey]) {
    /** A class shows its code, a function its class's code focused on it. */
    def choose(key: UmlEntityKey): Position = Position(Mode.Class, Some(key))

    def switchTo(next: Mode, diagram: UmlClassDiagram): Position = next match {
      case Mode.Class if selection.isEmpty => Position(next, diagram.classes.headOption.map(_.key))
      case _ => copy(mode = next)
    }

    /** The function `key` of the shown class becomes the focus; any other key changes nothing. */
    def focusOn(key: UmlEntityKey): Position =
      if mode == Mode.Class && isFunction(key) && selection.exists(_.className == key.className) then copy(selection = Some(key)) else this

    /** The entry whose code the editor shows: the selected class or attribute, or the class of the selected function;
      * none in UML Mode, which shows the whole program.
      */
    def shown(diagram: UmlClassDiagram): Option[UmlEntityKey] =
      if mode == Mode.Uml then None
      else selection.filter(isFunction).flatMap(key => diagram.classes.find(_.name == key.className)).map(_.key).orElse(selection)

    /** The selected function in Class Mode: the shown code is focused on it. */
    def focus: Option[UmlEntityKey] = selection.filter(key => mode == Mode.Class && isFunction(key))

    /** The mode kept on the entry that took the place of the selection when `previous` became `next` by a rename
      * ([[Position.renamedKey]]); any other selection stays.
      */
    def renamed(previous: UmlClassDiagram, next: UmlClassDiagram): Position = selection match {
      case Some(key) if next.entity(key).isEmpty => Position.renamedKey(key, previous, next).fold(this)(found => copy(selection = Some(found)))
      case _ => this
    }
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

    /** The configured `mode` at the program's `entry` point; a program without one opens where its entry point does
      * (the diagram).
      */
    def initial(entry: Position, mode: Mode, diagram: UmlClassDiagram): Position =
      if entry.selection.isEmpty then entry else entry.switchTo(mode, diagram)
  }
}
