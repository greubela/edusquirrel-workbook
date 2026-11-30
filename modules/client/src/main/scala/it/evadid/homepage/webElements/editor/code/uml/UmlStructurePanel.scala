package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClass, UmlClassDiagram, UmlEntityKey}

/** An editor's class diagram for Eva's class diagram tab ([[EvaClassDiagramControls]]) with its [[UmlStructure]]
  * as buttons: adding a class after the boxes, adding members and changing the selected function below each class,
  * and renaming and deleting a class below its collapse button. While `buttonsShown` does not hold, only the
  * diagram is shown; while the structure is not `ready` (for example unbalanced source), its buttons are disabled.
  * Choosing an entry goes to `choose`; a renamed class is chosen as well. While `stale` holds, the diagram is the
  * last one derived from a readable version of the program (see [[ClassDiagramSource]]), which a hint says.
  *
  * @param navigation the diagram's accessible name
  * @param empty      the heading and hint shown while the program has no classes of its own, if any
  */
final class UmlStructurePanel(
    diagram: Signal[UmlClassDiagram],
    selection: Signal[Option[UmlEntityKey]],
    choose: Observer[UmlEntityKey],
    structure: UmlStructure,
    labels: UmlDiagramLabels,
    navigation: Signal[String],
    hint: Signal[String],
    empty: Option[(Signal[String], Signal[String])] = None,
    ready: Signal[Boolean] = Val(true),
    buttonsShown: Signal[Boolean] = Val(true),
    showPrivateMembers: Signal[Boolean] = Val(true),
    stale: Signal[Boolean] = Val(false)) {

  private val request = Var(Option.empty[UmlClassRequest])

  private def actionButton(action: UmlAction, modifiers: Modifier[Button]*): Button =
    button(typ := "button", cls := "java-function-editor__button", child.text <-- action.label, onClick --> (_ => action.run()), modifiers)


  private def footer(umlClass: UmlClass): Modifier[HtmlElement] = div(
    children <-- selection.map(_.filter(key => key.className == umlClass.name && key.isFunction)).combineWith(buttonsShown)
      .map((selected, shown) => if shown then selected.toSeq.flatMap(structure.functionActions(umlClass, _)).map(actionButton(_)) else Nil),
    children <-- buttonsShown.map(shown => if shown then structure.addMembers(umlClass).map(actionButton(_, disabled <-- ready.map(!_))) else Nil))

  /** Rename and delete, for the program's own classes. */
  private def classTools(umlClass: UmlClass): Modifier[HtmlElement] =
    if !structure.editsClass(umlClass) then emptyMod
    else children <-- buttonsShown.map(shown => if !shown then Nil else Seq(
      button(typ := "button", cls := "uml-class__tool uml-class__rename", title <-- labels.renameClass, aria.label <-- labels.renameClass,
        disabled <-- ready.map(!_), "✎", onClick --> (_ => request.set(Some(UmlClassRequest.Rename(umlClass, umlClass.name))))),
      button(typ := "button", cls := "uml-class__tool uml-class__delete", title <-- labels.deleteClass, aria.label <-- labels.deleteClass,
        disabled <-- ready.map(!_), "🗑", onClick --> (_ => request.set(Some(UmlClassRequest.Delete(umlClass)))))))

  private val selector = UmlStructureSelector(diagram, selection, choose,
    classFooter = footer,
    trailing = child.maybe <-- buttonsShown.map(shown => Option.when(shown)(
      actionButton(structure.addClass, cls := "uml-add-class", disabled <-- ready.map(!_)))),
    showPrivateMembers = showPrivateMembers,
    labels = labels,
    classTools = classTools)

  private val confirm: Observer[Unit] = Observer(_ => request.now().foreach {
    case UmlClassRequest.Rename(umlClass, name, _) => structure.renameClass(umlClass, name.trim) match {
      case Some(key) => request.set(None); choose.onNext(key)
      case None => request.set(Some(UmlClassRequest.Rename(umlClass, name, failed = true)))
    }
    case UmlClassRequest.Delete(umlClass) => request.set(None); structure.deleteClass(umlClass)
  })

  private def classDialog(open: UmlClassRequest): Element = open match {
    case UmlClassRequest.Rename(umlClass, _, _) =>
      UmlStructureDialog(labels.renameClass,
        label(cls := "java-function-editor__field", span(child.text <-- labels.newName),
          input(typ := "text", cls := "uml-dialog__name", value := umlClass.name,
            onMountCallback(context => context.thisNode.ref.select()),
            onInput.mapToValue --> (next => request.update(_.map {
              case rename: UmlClassRequest.Rename => rename.copy(name = next, failed = false)
              case other => other
            })),
            onKeyDown.filter(_.key == "Enter").preventDefault.mapToUnit --> confirm)),
        request.signal.map(_.exists { case rename: UmlClassRequest.Rename => rename.failed; case _ => false })
          .flatMapSwitch(if _ then labels.classNotChanged else Val("")),
        labels.renameClass, labels.cancel, confirm, () => request.set(None))
    case UmlClassRequest.Delete(umlClass) =>
      UmlStructureDialog(labels.deleteClass,
        p(child.text <-- labels.deleteQuestion.map(_.replace("{name}", umlClass.name))),
        Val(""), labels.deleteClass, labels.cancel, confirm, () => request.set(None))
  }

  def element: Element = navTag(aria.label <-- navigation, cls := "class-diagram-tab",
    p(cls := "java-function-editor__section-hint", child.text <-- hint),
    child.maybe <-- stale.map(Option.when(_)(p(cls := "uml-structure-panel__stale", role := "status", child.text <-- labels.staleDiagram))),
    // A disabled fieldset disables the diagram's buttons while the structure cannot be changed.
    fieldSet(cls := "java-component-editor__diagram", disabled <-- ready.map(!_), selector.getDomElement()),
    empty.fold(emptyMod) { (heading, explanation) =>
      child.maybe <-- diagram.map(_.editable.classes.isEmpty).distinct.map(none => Option.when(none)(
        div(cls := "java-function-editor__empty-diagram", strong(child.text <-- heading), span(child.text <-- explanation))))
    },
    child.maybe <-- request.signal.distinctBy(_.map(open => (open.getClass, open.umlClass.name))).map(_.map(classDialog)))
}
