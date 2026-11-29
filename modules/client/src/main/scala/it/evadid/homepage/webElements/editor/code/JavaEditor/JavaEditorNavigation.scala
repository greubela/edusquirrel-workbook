package it.evadid.homepage.webElements.editor.code.JavaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey, UmlEntityKind}
import it.evadid.homepage.webElements.editor.code.fragment.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.config.FractionalEditorMode as Mode
import it.evadid.vm.editing.ProgramEntryPoint
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.structure.JavaUmlDiagram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured

/** What [[JavaComponentEditor]] shows: its editing mode, the configuration's `mode`, and the entry selected in the
  * class diagram.
  *
  * Both change together, in one transaction, only through the transitions of [[JavaEditorNavigation.Position]] below.
  * The editor opens in the configured mode at the program's entry point. Choosing a class or member picks the
  * matching mode; switching to a mode picks a matching entry; a function renamed or rewritten in Function Mode stays
  * selected; a draft that grew beyond its entry widens the mode.
  */
final class JavaEditorNavigation(state: Var[ProgrammingStateJavaStructured], configuredMode: Var[Mode]) {
  import JavaEditorNavigation.*

  private val selected = Var(Position.initial(state.now(), configuredMode.now()).selection)

  val mode: Signal[Mode] = configuredMode.signal.distinct
  val selection: Signal[Option[UmlEntityKey]] = selected.signal.distinct

  private def move(transition: Position => Position): Unit = {
    val next = transition(Position(configuredMode.now(), selected.now()))
    Var.set(configuredMode -> next.mode, selected -> next.selection)
  }

  /** A click in the diagram. */
  val choose: Observer[UmlEntityKey] = Observer(key => move(_.choose(key)))

  def switchTo(next: Mode): Unit = move(_.switchTo(next, JavaUmlDiagram(state.now()).editable))

  /** Shows an entry that was just added: its class, or its function when `functionCode` names one. */
  def reveal(className: BeEntityName, functionCode: Option[String]): Unit =
    move(_.reveal(JavaUmlDiagram(state.now()).editable, className, functionCode))

  /** Shows the whole draft of the editor of mode `from` once it holds several declarations. */
  def widen(from: Mode, scope: Scope): Unit = move(_.widen(from, scope, JavaUmlDiagram(state.now()).editable))

  /** Keeps the edited function selected while its source changes in Function Mode. */
  def follow(function: JavaFunctionEditor.Function, program: ProgrammingStateJavaStructured): Unit =
    move(_.follow(function, program))
}

object JavaEditorNavigation {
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

    def reveal(diagram: UmlClassDiagram, className: BeEntityName, functionCode: Option[String]): Position =
      Position(if functionCode.isDefined then Mode.Function else Mode.Class, diagram.key(className, functionCode))

    /** Class Mode shows the methods of one class, Full Mode any other combination; only the open editor widens. */
    def widen(from: Mode, scope: Scope, diagram: UmlClassDiagram): Position =
      if mode != from then this
      else scope match {
        case Scope.Owner if mode == Mode.Function =>
          Position(Mode.Class, selection.flatMap(key => diagram.classes.find(_.name == key.className)).map(_.key).orElse(selection))
        case _ => copy(mode = Mode.Program)
      }

    def follow(function: JavaFunctionEditor.Function, program: ProgrammingStateJavaStructured): Position =
      if mode != Mode.Function then this
      else {
        val code = program.definedClasses.get(function.className).filter(_.length >= function.method.span.end)
          .map(function.method.span.text)
        JavaUmlDiagram(program).key(function.className, code).filter(isFunction).fold(this)(key => copy(selection = Some(key)))
      }
  }

  object Position {
    /** The configured `mode` at the program's start ([[ProgramEntryPoint.java]]): its `main` method, else its main
      * class, as far as the mode shows them (see [[Position.switchTo]]).
      */
    def initial(state: ProgrammingStateJavaStructured, mode: Mode): Position =
      entryPoint(state).switchTo(mode, JavaUmlDiagram(state).editable)

    private def entryPoint(state: ProgrammingStateJavaStructured): Position = {
      def at(mode: Mode, key: Option[UmlEntityKey]) = key.fold(Position(Mode.Program, None))(found => Position(mode, Some(found)))
      ProgramEntryPoint.java(state) match {
        case ProgramEntryPoint.Java.Method(className, function) => at(Mode.Function,
          JavaUmlDiagram(state).key(className, Some(state.definedClasses(className).substring(function.span.start, function.span.end))))
        case ProgramEntryPoint.Java.Class(className) => at(Mode.Class, JavaUmlDiagram(state).key(className))
        case ProgramEntryPoint.Java.Whole => Position(Mode.Program, None)
      }
    }
  }
}
