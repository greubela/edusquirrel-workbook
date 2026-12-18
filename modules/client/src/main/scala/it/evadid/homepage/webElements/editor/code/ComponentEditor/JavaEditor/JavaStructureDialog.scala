package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.editing.text.{JavaStructureWriter, ProgramOwners, PythonMethodEditing, StructureEdits}
import it.evadid.vm.editing.text.StructureEdits.{Attribute, Refusal, Request as Edit}
import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.basic.ModalDialog
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.JavaEditorLabels.Key
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLanguage
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLanguage.{Action, Structure}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** The modal dialogs that add a class or a member to a structured Java answer or edit an attribute, and the deletion
  * of a selected method: only their UI; the edits are [[StructureEdits]]'.
  *
  * A successful request writes the extended answer to `state` (a class: a module of its own, `addModule`) and passes the
  * new entry to `show`.
  */
final class JavaStructureDialog(
    state: Var[SingleModule],
    labels: JavaEditorLabels,
    show: Observer[UmlEntityKey],
    removingShown: Signal[Boolean],

    /** Adds a class as a module of its own: its name and text; whether it was added. */
    addModule: (String, String) => Boolean
) extends Structure {

  import JavaStructureDialog.*

  private def reveal(path: StructurePath): Unit = CodeComponentLanguage.shownAfterEdit(state.now(), path).foreach(show.onNext)

  override def addClass: Action = Action(labels(Key.AddClass), () => open(Request.AddClass(Var(""))))

  /** A class's adding actions; a `.jsh` module's module code box has none (its members are written in Class Mode). */
  override def addMembers(umlClass: UmlClass): Seq[Action] =
    if umlClass.sourceKey == PythonMethodEditing.module then Nil
    else {
      val owner = ProgramOwners.path(umlClass.sourceKey)
      Seq(Action(labels(Key.AddAttribute), () => open(Request.Field(owner, None, Var(FieldFields()))))) ++
        Option.when(!umlClass.isInterface)(Action(labels(Key.AddConstructor), () => open(Request.Constructor(owner, Var(""), Var(true))))) :+
        Action(labels(Key.AddFunction), () => open(Request.AddFunction(owner, Var(MethodFields()))))
    }

  override def functionActions(umlClass: UmlClass, key: UmlEntityKey): Seq[Action] =
    Seq(Action(labels(Key.Delete), () => ProgrammingStateConverter.umlDiagram(state.now().state).pathOf(key)
      .foreach(path => edit(Edit.Remove(path), _ => Key.FunctionNotAdded))))

  /** An attribute opens its dialog when its declaration is unique in its class. */
  override def chooseAttribute(className: BeEntityName, name: String): Unit = {
    val owner = ProgramOwners.path(className)
    val path = owner / StructureDefinition(StructureType.Variable, name)
    StructureEdits.attribute(state.now(), path).foreach(field => open(Request.Field(owner, Some(path),
      Var(FieldFields(field.name, field.typeText.getOrElse(""), field.initializer.getOrElse(""), field.modifiers.visibility,
        field.modifiers.isStatic)))))
  }

  private val request = Var(Option.empty[Request])
  private val error = Var(Option.empty[Key])

  override val dialog: Modifier[HtmlElement] = child <-- request.signal.map(_.fold(emptyNode)(render))

  private def open(next: Request): Unit = {
    error.set(None)
    request.set(Some(next))
  }

  private def close(): Unit = request.set(None)

  /** Applies `change`: writes the answer, closes the dialog and shows the result, or shows the refusal's message. */
  private def edit(change: Edit, message: Refusal => Key): Unit = StructureEdits.applied(state.now(), change) match {
    case Right((next, path)) =>
      state.set(next)
      close()
      reveal(path)
    case Left(refusal) => error.set(Some(message(refusal)))
  }

  private def submitClass(name: String): Unit = StructureEdits.newClass(state.now(), name) match {
    case Right((source, path)) if addModule(name.trim, source) =>
      close()
      reveal(path)
    case Right(_) | Left(Refusal.Exists) => error.set(Some(Key.ClassExists))
    case Left(Refusal.InvalidName) => error.set(Some(Key.InvalidClassName))
    case Left(_) => error.set(Some(Key.ClassNotAdded))
  }

  private def render(current: Request): Element = {
    val (caption, fields, submit) = current match {
      case Request.AddClass(name) =>
        (Key.AddClass, field(Key.ClassName, name), () => submitClass(name.now().trim))
      case Request.Field(className, previous, draft) => (if previous.isEmpty then Key.AddAttribute else Key.EditAttribute,
        div(cls := "java-function-editor__dialog-fields",
          field(Key.AttributeName, draft.zoomLazy(_.name)((v, n) => v.copy(name = n))),
          field(Key.AttributeType, draft.zoomLazy(_.javaType)((v, n) => v.copy(javaType = n))),
          field(Key.Initializer, draft.zoomLazy(_.initializer)((v, n) => v.copy(initializer = n))),
          labelTag(cls := "java-function-editor__field", span(child.text <-- labels(Key.Visibility)),
            select(value <-- draft.signal.map(fields => JavaStructureWriter.keyword(fields.visibility)),
              onChange.mapToValue --> (next => draft.update(_.copy(visibility = visibilities.find(JavaStructureWriter.keyword(_) == next).getOrElse(BeVisibility.Package)))),
              visibilities.map(v => option(value := JavaStructureWriter.keyword(v), if v == BeVisibility.Package then "~" else JavaStructureWriter.keyword(v))))),
          labelTag(input(typ := "checkbox", checked <-- draft.signal.map(_.isStatic),
            onChange.mapToChecked --> (next => draft.update(_.copy(isStatic = next)))), span(child.text <-- labels(Key.StaticMethod)))),
        () => {
          val fields = draft.now()
          edit(Edit.SetAttribute(className, previous, Attribute(fields.name, fields.javaType, fields.initializer, fields.visibility,
            fields.isStatic)), fieldMessage)
        })
      case Request.Constructor(className, parameters, assign) => (Key.AddConstructor,
        div(cls := "java-function-editor__dialog-fields", field(Key.Parameters, parameters),
          labelTag(input(typ := "checkbox", checked <-- assign.signal, onChange.mapToChecked --> assign.writer),
            span(child.text <-- labels(Key.AssignFields)))), () => edit(Edit.AddConstructor(className, parameters.now(), assign.now()), _ => Key.FunctionNotAdded))
      case Request.AddFunction(className, method) => (Key.AddFunction, div(cls := "java-function-editor__dialog-fields",
        field(Key.FunctionName, method.zoomLazy(_.name)((value, next) => value.copy(name = next))),
        field(Key.ReturnType, method.zoomLazy(_.returnType)((value, next) => value.copy(returnType = next))),
        field(Key.Parameters, method.zoomLazy(_.parameters)((value, next) => value.copy(parameters = next))),
        labelTag(cls := "java-function-editor__method-option",
          input(typ := "checkbox", checked <-- method.signal.map(_.isStatic),
            onChange.mapToChecked --> (checked => method.update(_.copy(isStatic = checked)))),
          span(child.text <-- labels(Key.StaticMethod)))), () => {
        val fields = method.now()
        edit(Edit.AddFunction(className, fields.name, fields.parameters, fields.returnType, fields.isStatic), functionMessage)
      })
    }
    val deleteButton: Option[Element] = current match {
      case Request.Field(className, Some(old), _) => Some(button(typ := "button", cls := "java-function-editor__button",
        child.text <-- labels(Key.Delete), onClick --> (_ => edit(Edit.Remove(old), fieldMessage))))
      case _ => None
    }
    dialogTag(role := "dialog", aria.label <-- labels(caption), cls := "java-function-editor__dialog",
      ModalDialog.whileMounted(() => close()),
      h2(cls := "java-function-editor__dialog-title", child.text <-- labels(caption)),
      fields,
      p(cls := "java-function-editor__dialog-error", role := "alert",
        child.text <-- error.signal.combineWith(labels.all).map((key, texts) => key.fold("")(texts))),
      div(cls := "java-function-editor__dialog-actions",
        // Like the diagram's removing buttons, Delete is offered only with the structure buttons.
        child.maybe <-- removingShown.map(shown => deleteButton.filter(_ => shown)),
        button(typ := "button", cls := "java-function-editor__button java-function-editor__button--secondary",
          child.text <-- labels(Key.Cancel), onClick --> (_ => close())),
        button(typ := "button", cls := "java-function-editor__button java-function-editor__button--primary",
          child.text <-- labels(caption), onClick --> (_ => submit()))))
  }

  private def field(caption: Key, fieldValue: Var[String]): Element =
    labelTag(cls := "java-function-editor__field", span(child.text <-- labels(caption)),
      input(typ := "text", value <-- fieldValue.signal, onInput.mapToValue --> fieldValue.writer))
}

object JavaStructureDialog {
  private final case class MethodFields(name: String = "newFunction", returnType: String = "void",
      parameters: String = "", isStatic: Boolean = true)

  private final case class FieldFields(name: String = "value", javaType: String = "int", initializer: String = "",
      visibility: BeVisibility = BeVisibility.Private, isStatic: Boolean = false)

  /** An open dialog; owners and attributes are named by their definition paths. */
  private enum Request {
    case Field(owner: StructurePath, previous: Option[StructurePath], fields: Var[FieldFields])
    case Constructor(owner: StructurePath, parameters: Var[String], assign: Var[Boolean])
    case AddClass(name: Var[String])
    case AddFunction(owner: StructurePath, fields: Var[MethodFields])
  }

  private val visibilities = Seq(BeVisibility.Public, BeVisibility.Protected, BeVisibility.Private, BeVisibility.Package)

  private def functionMessage(refusal: Refusal): Key = refusal match {
    case Refusal.InvalidName => Key.InvalidFunctionName
    case Refusal.MissingType => Key.MissingReturnType
    case _ => Key.FunctionNotAdded
  }

  private def fieldMessage(refusal: Refusal): Key = refusal match {
    case Refusal.InvalidName | Refusal.MissingType => Key.InvalidFunctionName
    case Refusal.Exists => Key.FieldExists
    case _ => Key.FunctionNotAdded
  }
}
