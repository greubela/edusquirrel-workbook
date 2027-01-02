package it.evadid.homepage.webElements.editor.code.component

import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.homepage.webElements.basic.ModalDialog
import it.evadid.homepage.webElements.editor.code.component.CodeComponentLanguage.{Action, Structure}
import it.evadid.homepage.webElements.editor.code.component.StructureDialogLabels.Key
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing, StructureEdits, StructureWriter}
import it.evadid.vm.editing.text.StructureEdits.{Attribute, Function, Refusal, Request as Edit}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule
import it.evadid.vm.uml.{UmlClass, UmlEntityKey}

/** The modal dialogs that add a class or a member to a structured answer or edit an attribute, and the deletion of a
  * selected function: only their UI, with the fields the language's `writer` needs; the edits are [[StructureEdits]]'.
  *
  * A successful request writes the extended answer to `state` and passes the new entry to `show`. A class of a language
  * whose modules hold module code joins the module; any other becomes a module of its own (`addModule`).
  */
final class StructureDialog(
    writer: StructureWriter,
    state: Var[SingleModule],
    labels: StructureDialogLabels,
    show: Observer[UmlEntityKey],
    removingShown: Signal[Boolean],

    /** Adds a class as a module of its own: its name and text; whether it was added. */
    addModule: (String, String) => Boolean
) extends Structure {

  import StructureDialog.*

  private val holdsModuleCode = SourceKind.holdsModuleCode(writer.language)

  private def reveal(path: StructurePath): Unit = CodeComponentLanguage.shownAfterEdit(state.now(), path).foreach(show.onNext)

  private def action(key: Key, request: => Request): Action = Action(labels(key), () => open(request))

  override def addClass: Option[Action] = Some(action(Key.AddClass, Request.AddClass(Var(""))))

  /** The adding actions of a class, or of module code where the language's texts hold it (a Java `.jsh` module's members
    * are written in Class Mode).
    */
  override def addMembers(umlClass: UmlClass): Seq[Action] = {
    val owner = ProgramOwners.path(umlClass.sourceKey)
    val isModule = umlClass.sourceKey == PythonMethodEditing.module
    if isModule && !holdsModuleCode then Nil
    else Seq(action(Key.AddFunction, Request.AddFunction(owner, Var(writer.newFunction))),
      action(Key.AddAttribute, Request.SetAttribute(owner, None, Var(writer.newAttribute)))) ++
      Option.when(!isModule && !umlClass.isInterface)(action(Key.AddConstructor, Request.AddConstructor(owner, Var(""), Var(true))))
  }

  override def functionActions(umlClass: UmlClass, key: UmlEntityKey): Seq[Action] =
    Seq(Action(labels(Key.Delete), () => ProgrammingStateConverter.umlDiagram(state.now().state).pathOf(key).foreach(path => edit(Edit.Remove(path)))))

  /** An attribute opens its dialog when its declaration is unique in its class. */
  override def chooseAttribute(className: BeEntityName, name: String): Unit = {
    val owner = ProgramOwners.path(className)
    val path = owner / StructureDefinition(StructureType.Variable, name)
    StructureEdits.attribute(state.now(), path).foreach(found => open(Request.SetAttribute(owner, Some(path),
      Var(Attribute(found.name, found.typeText.getOrElse(""), found.initializer.getOrElse(""), found.modifiers.visibility, found.modifiers.isStatic)))))
  }

  private val request = Var(Option.empty[Request])
  private val error = Var(Option.empty[Refusal])

  override val dialog: Modifier[HtmlElement] = child.maybe <-- request.signal.map(_.map(render))

  private def open(next: Request): Unit = {
    error.set(None)
    request.set(Some(next))
  }

  private def close(): Unit = request.set(None)

  /** Applies `change`: writes the answer, closes the dialog and shows the result, or shows why it is refused. */
  private def edit(change: Edit): Unit = finish(StructureEdits.applied(state.now(), change))

  private def finish(edited: Either[Refusal, (SingleModule, StructurePath)]): Unit = edited match {
    case Right((next, path)) =>
      state.set(next)
      close()
      reveal(path)
    case Left(refusal) => error.set(Some(refusal))
  }

  private def submitClass(name: String): Unit = {
    val current = state.now()
    StructureEdits.newClass(current, name) match {
      case Right((source, path)) if holdsModuleCode =>
        finish(Right(current.withClasses(current.definedClasses.toVector :+ (BeEntityName.fromCodeString(name) -> source)) -> path))
      case Right((source, path)) if addModule(name, source) =>
        close()
        reveal(path)
      case Right(_) => error.set(Some(Refusal.Exists))
      case Left(refusal) => error.set(Some(refusal))
    }
  }

  private def render(current: Request): Element = {
    val (caption, fields, submit) = current match {
      case Request.AddClass(name) => (Key.AddClass, Seq(field(Key.Name, name)), () => submitClass(name.now().trim))
      case Request.AddFunction(owner, function) => (Key.AddFunction,
        Seq(field(Key.Name, function.zoomLazy(_.name)((value, next) => value.copy(name = next))),
          field(Key.Parameters, function.zoomLazy(_.parameters)((value, next) => value.copy(parameters = next)), Val(writer.parametersExample)),
          typeField(Key.ReturnType, function.zoomLazy(_.returnType)((value, next) => value.copy(returnType = next)))) ++
          Option.when(owner != StructurePath.moduleCode)(
            option(Key.StaticMethod, function.zoomLazy(_.isStatic)((value, next) => value.copy(isStatic = next)))),
        () => edit(Edit.AddFunction(owner, function.now())))
      case Request.SetAttribute(owner, previous, attribute) =>
        val isClass = owner != StructurePath.moduleCode
        (if previous.isEmpty then Key.AddAttribute else Key.EditAttribute,
          Seq(field(Key.Name, attribute.zoomLazy(_.name)((value, next) => value.copy(name = next))),
            typeField(Key.Type, attribute.zoomLazy(_.typeText)((value, next) => value.copy(typeText = next))),
            field(Key.Initializer, attribute.zoomLazy(_.initializer)((value, next) => value.copy(initializer = next)))) ++
            Option.when(isClass && writer.visibilities.nonEmpty)(
              visibilityField(attribute.zoomLazy(_.visibility)((value, next) => value.copy(visibility = next)))) ++
            Option.when(isClass && writer.staticAttributes)(
              option(Key.StaticAttribute, attribute.zoomLazy(_.isStatic)((value, next) => value.copy(isStatic = next)))),
          () => edit(Edit.SetAttribute(owner, previous, attribute.now())))
      case Request.AddConstructor(owner, parameters, assign) => (Key.AddConstructor,
        Seq(field(Key.Parameters, parameters, Val(writer.parametersExample)),
          option(if writer.constructorAddsAttributes then Key.ParametersAsAttributes else Key.AssignAttributes, assign)),
        () => edit(Edit.AddConstructor(owner, parameters.now(), assign.now())))
    }
    val deleteButton: Option[Element] = current match {
      case Request.SetAttribute(_, Some(old), _) => Some(button(typ := "button", cls := "structure-editor__button",
        child.text <-- labels(Key.Delete), onClick --> (_ => edit(Edit.Remove(old)))))
      case _ => None
    }
    dialogTag(role := "dialog", aria.label <-- labels(caption), cls := "structure-editor__dialog",
      ModalDialog.whileMounted(() => close()),
      h2(cls := "structure-editor__dialog-title", child.text <-- labels(caption)),
      div(cls := "structure-editor__dialog-fields", fields),
      p(cls := "structure-editor__dialog-error", role := "alert",
        child.text <-- error.signal.combineWith(labels.all).map((refusal, texts) => refusal.fold("")(found => texts(message(found))))),
      div(cls := "structure-editor__dialog-actions",
        // Like the diagram's removing buttons, Delete is offered only with the structure buttons.
        child.maybe <-- removingShown.map(shown => deleteButton.filter(_ => shown)),
        button(typ := "button", cls := "structure-editor__button structure-editor__button--secondary",
          child.text <-- labels(Key.Cancel), onClick --> (_ => close())),
        button(typ := "button", cls := "structure-editor__button structure-editor__button--primary",
          child.text <-- labels(caption), onClick --> (_ => submit()))))
  }

  private def field(caption: Key, value: Var[String], example: Signal[String] = Val("")): Element =
    labelTag(cls := "structure-editor__field", span(child.text <-- labels(caption)),
      input(typ := "text", placeholder <-- example, com.raquo.laminar.api.L.value <-- value.signal, onInput.mapToValue --> value.writer))

  private def typeField(caption: Key, value: Var[String]): Element = field(caption, value, if writer.typesRequired then Val("") else labels(Key.Optional))

  private def option(caption: Key, chosen: Var[Boolean]): Element = labelTag(cls := "structure-editor__method-option",
    input(typ := "checkbox", checked <-- chosen.signal, onChange.mapToChecked --> chosen.writer), span(child.text <-- labels(caption)))

  private def visibilityField(chosen: Var[BeVisibility]): Element = labelTag(cls := "structure-editor__field", span(child.text <-- labels(Key.Visibility)),
    select(value <-- chosen.signal.map(writer.keyword),
      onChange.mapToValue --> (next => writer.visibilities.find(writer.keyword(_) == next).foreach(chosen.set)),
      writer.visibilities.map(writer.keyword).map(keyword => com.raquo.laminar.api.L.option(value := keyword, if keyword.isEmpty then "~" else keyword))))
}

object StructureDialog {
  /** An open dialog with what is typed into it; owners and attributes are named by their definition paths. */
  private enum Request {
    case AddClass(name: Var[String])
    case AddFunction(owner: StructurePath, function: Var[Function])
    case SetAttribute(owner: StructurePath, previous: Option[StructurePath], attribute: Var[Attribute])
    case AddConstructor(owner: StructurePath, parameters: Var[String], assign: Var[Boolean])
  }

  private def message(refusal: Refusal): Key = refusal match {
    case Refusal.InvalidName => Key.InvalidName
    case Refusal.MissingType => Key.MissingType
    case Refusal.Exists => Key.Exists
    case Refusal.Unreadable | Refusal.NotFound | Refusal.NoStructureWriter | Refusal.Ambiguous => Key.Unreadable
  }
}
