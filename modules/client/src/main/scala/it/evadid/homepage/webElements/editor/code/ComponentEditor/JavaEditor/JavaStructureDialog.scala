package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

import it.evadid.vm.editing.text.JavaMethodEditing
import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.basic.PageScrollLock
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.JavaEditorLabels.Key
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLanguage.{Action, Structure}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased
import org.scalajs.dom

import scala.collection.immutable.VectorMap

/** The modal dialogs that add a class or a member to a structured Java answer or edit an attribute, and the deletion
  * of a selected method.
  *
  * A successful request writes the extended answer to `state` (a class: a module of its own, `addModule`) and passes the
  * new entry to `show`.
  */
final class JavaStructureDialog(
    state: Var[ProgrammingStateTextBased],
    labels: JavaEditorLabels,
    show: Observer[UmlEntityKey],
    removingShown: Signal[Boolean],
    /** Adds a class as a module of its own: its name and text; whether it was added. */
    addModule: (String, String) => Boolean
) extends Structure {
  import JavaMethodEditing.*
  import JavaStructureDialog.*

  /** Shows the class stored under `className` or, when `functionCode` names one, its function. */
  private def reveal(className: BeEntityName, functionCode: Option[String]): Unit =
    ProgrammingStateConverter.umlDiagram(state.now()).editable.key(className, functionCode).foreach(show.onNext)

  override def addClass: Action = Action(labels(Key.AddClass), () => addClassDialog())

  /** A class's adding actions; a `.jsh` module's module code box has none (its members are written in Class Mode). */
  override def addMembers(umlClass: UmlClass): Seq[Action] =
    if umlClass.sourceKey == it.evadid.vm.editing.text.PythonMethodEditing.module then Nil
    else Seq(Action(labels(Key.AddAttribute), () => addField(umlClass.sourceKey))) ++
      Option.when(!umlClass.isInterface)(Action(labels(Key.AddConstructor), () => addConstructor(umlClass.sourceKey))) :+
      Action(labels(Key.AddFunction), () => addFunction(umlClass.sourceKey))

  override def functionActions(umlClass: UmlClass, key: UmlEntityKey): Seq[Action] =
    Seq(Action(labels(Key.Delete), () => deleteFunction(umlClass.sourceKey, key)))

  /** An attribute opens its dialog when its declaration is unique in its class. */
  override def chooseAttribute(className: BeEntityName, name: String): Unit =
    state.now().definedClasses.get(className).foreach { code =>
      val owner = ProgrammingStateConverter.source(code, AppLanguage.Java).declarations.classes.headOption
      owner.flatMap(_.attributes.find(_.name == name)).filter(field => owner.get.attributes.count(_.span == field.span) == 1)
        .foreach(editField(className, _))
    }

  private def deleteFunction(className: BeEntityName, key: UmlEntityKey): Unit =
    for code <- state.now().definedClasses.get(className); entity <- ProgrammingStateConverter.umlDiagram(state.now()).entity(key);
      owner <- ProgrammingStateConverter.source(code, AppLanguage.Java).declarations.programClasses.headOption;
      method <- owner.functions.find(_.code.trim == entity.fullCode.trim) do {
      state.update(current => current.withClasses(current.definedClasses.updated(className,
        code.substring(0, method.span.start) + code.substring(method.span.end))))
      reveal(className, None)
    }

  private val request = Var(Option.empty[Request])
  private val error = Var(Option.empty[Key])

  private def addClassDialog(): Unit = open(Request.AddClass(Var("")))

  private def addFunction(className: BeEntityName): Unit = open(Request.AddFunction(className, Var(MethodFields())))

  private def addField(className: BeEntityName): Unit = open(Request.Field(className, None, Var(FieldFields())))

  private def editField(className: BeEntityName, field: AttributeDeclaration): Unit =
    open(Request.Field(className, Some(field), Var(FieldFields(field.name, field.typeText.getOrElse(""), field.initializer.getOrElse(""),
      field.modifiers.visibility match {
        case BeVisibility.Public => "public"
        case BeVisibility.Private => "private"
        case BeVisibility.Protected => "protected"
        case BeVisibility.Package => ""
      }, field.modifiers.isStatic))))

  private def addConstructor(className: BeEntityName): Unit = open(Request.Constructor(className, Var(""), Var(true)))

  private def sourceOf(className: BeEntityName) = state.now().definedClasses.get(className)
  private def ownerOf(text: String) = discover(text).headOption

  private def commitMember(className: BeEntityName, edited: String, function: Boolean, before: String): Unit = {
    val parsed = ProgrammingStateConverter.source(edited, AppLanguage.Java)
    if parsed.unreadable.isEmpty && ownerOf(edited).nonEmpty then {
      state.update(current => current.withClasses(current.definedClasses.updated(className, edited)))
      close()
      val added = if function then ownerOf(edited).toSeq.flatMap(_.functions).find(method => !before.contains(method.code)).map(_.code) else None
      reveal(className, added)
    } else error.set(Some(Key.FunctionNotAdded))
  }

  private def saveField(className: BeEntityName, previous: Option[AttributeDeclaration], fields: FieldFields): Unit =
    for text <- sourceOf(className); owner <- ownerOf(text) do {
      val currentField = previous.flatMap(old => owner.attributes.find(field => field.name == old.name && field.code == old.code))
      if previous.nonEmpty && (currentField.isEmpty || owner.attributes.count(_.span == currentField.get.span) != 1) then error.set(Some(Key.FunctionNotAdded))
      else if !validName(fields.name.trim) || fields.javaType.trim.isEmpty then error.set(Some(Key.InvalidFunctionName))
      else if owner.attributes.exists(field => field.name == fields.name.trim && !previous.exists(_.name == field.name)) then
        error.set(Some(Key.FieldExists))
      else {
        val declaration = s"${fields.visibility} ${if fields.isStatic then "static " else ""}${fields.javaType.trim} ${fields.name.trim}" +
          Option.when(fields.initializer.trim.nonEmpty)(s" = ${fields.initializer.trim}").getOrElse("") + ";"
        val edited = currentField.fold(insertMethod(text, owner, declaration))(field =>
          text.substring(0, field.span.start) + declaration + text.substring(field.span.end))
        commitMember(className, edited, false, text)
      }
    }

  private def submitConstructor(className: BeEntityName, parameters: String, assign: Boolean): Unit =
    for text <- sourceOf(className); owner <- ownerOf(text) do {
      val declaration = s"public ${owner.name}($parameters) {\n  }"
      val candidate = insertMethod(text, owner, declaration)
      val constructor = ownerOf(candidate).toSeq.flatMap(_.functions).find(method => method.isConstructor && method.span.start >= owner.body.end)
      constructor match {
        case Some(method) if !owner.functions.exists(existing => existing.isConstructor && existing.parameters.map(_.typeText) == method.parameters.map(_.typeText)) =>
          val assignments = if assign then method.parameters.filter(parameter => owner.attributes.exists(field => field.name == parameter.name && !field.modifiers.isStatic))
            .map(parameter => s"    this.${parameter.name} = ${parameter.name};").mkString("\n") else ""
          val complete = s"public ${owner.name}($parameters) {\n$assignments\n  }"
          commitMember(className, insertMethod(text, owner, complete), true, text)
        case _ => error.set(Some(Key.FunctionNotAdded))
      }
    }

  override val dialog: Modifier[HtmlElement] = child <-- request.signal.map(_.fold(emptyNode)(render))

  private def open(next: Request): Unit = {
    error.set(None)
    request.set(Some(next))
  }

  private def close(): Unit = request.set(None)

  private def submitClass(name: String): Unit = {
    val current = state.now()
    val key = BeEntityName.fromCodeString(name)
    if !validName(name) then error.set(Some(Key.InvalidClassName))
    else if current.definedClasses.keys.exists(it.evadid.vm.editing.text.ProgramOwners.sameName(_, key)) then error.set(Some(Key.ClassExists))
    else if addModule(name, s"class $name {\n}\n") then {
      close()
      reveal(key, None)
    } else error.set(Some(Key.ClassExists))
  }

  private def submitFunction(className: BeEntityName, fields: MethodFields): Unit = {
    val current = state.now()
    val name = fields.name.trim
    if !validName(name) then error.set(Some(Key.InvalidFunctionName))
    else if fields.returnType.trim.isEmpty then error.set(Some(Key.MissingReturnType))
    else for {
      text <- current.definedClasses.get(className)
      target <- discover(text).headOption
    } {
      val edited = insertMethod(text, target, methodDeclaration(fields.returnType.trim, name, fields.parameters.trim, fields.isStatic))
      val next = current.withClasses(current.definedClasses.updated(className, edited))
      if parses(next.toString) then {
        state.set(next)
        close()
        reveal(className, discover(edited).flatMap(_.functions)
          .find(method => method.span.start >= target.body.end && method.name == name)
          .map(_.code))
      } else error.set(Some(Key.FunctionNotAdded))
    }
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
            select(value <-- draft.signal.map(_.visibility), onChange.mapToValue --> (next => draft.update(_.copy(visibility = next))),
              Seq("public", "protected", "private", "").map(v => option(value := v, if v.isEmpty then "~" else v)))),
          labelTag(input(typ := "checkbox", checked <-- draft.signal.map(_.isStatic),
            onChange.mapToChecked --> (next => draft.update(_.copy(isStatic = next)))), span(child.text <-- labels(Key.StaticMethod)))),
        () => saveField(className, previous, draft.now()))
      case Request.Constructor(className, parameters, assign) => (Key.AddConstructor,
        div(cls := "java-function-editor__dialog-fields", field(Key.Parameters, parameters),
          labelTag(input(typ := "checkbox", checked <-- assign.signal, onChange.mapToChecked --> assign.writer),
            span(child.text <-- labels(Key.AssignFields)))), () => submitConstructor(className, parameters.now(), assign.now()))
      case Request.AddFunction(className, method) => (Key.AddFunction, div(cls := "java-function-editor__dialog-fields",
        field(Key.FunctionName, method.zoomLazy(_.name)((value, next) => value.copy(name = next))),
        field(Key.ReturnType, method.zoomLazy(_.returnType)((value, next) => value.copy(returnType = next))),
        field(Key.Parameters, method.zoomLazy(_.parameters)((value, next) => value.copy(parameters = next))),
        labelTag(cls := "java-function-editor__method-option",
          input(typ := "checkbox", checked <-- method.signal.map(_.isStatic),
            onChange.mapToChecked --> (checked => method.update(_.copy(isStatic = checked)))),
          span(child.text <-- labels(Key.StaticMethod)))), () => submitFunction(className, method.now()))
    }
    val deleteButton: Option[Element] = current match {
          case Request.Field(className, Some(old), _) => Some(button(typ := "button", cls := "java-function-editor__button",
            child.text <-- labels(Key.Delete), onClick --> { _ =>
              for text <- sourceOf(className); owner <- ownerOf(text); field <- owner.attributes.find(field => field.name == old.name && field.code == old.code)
                if owner.attributes.count(_.span == field.span) == 1 do
                commitMember(className, text.substring(0, field.span.start) + text.substring(field.span.end), false, text)
            }))
          case _ => None
    }
    dialogTag(role := "dialog", aria.label <-- labels(caption), cls := "java-function-editor__dialog",
      new EventProp[dom.Event]("cancel") --> { event =>
        event.preventDefault()
        event.stopPropagation()
        close()
      },
      onMountCallback(ctx => ctx.thisNode.ref.asInstanceOf[dom.html.Dialog].showModal()),
      onUnmountCallback(node => node.ref.asInstanceOf[dom.html.Dialog].close()),
      PageScrollLock.whileMounted,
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

  private final case class FieldFields(name: String = "value", javaType: String = "int", initializer: String = "", visibility: String = "private", isStatic: Boolean = false)

  private enum Request {
    case Field(className: BeEntityName, previous: Option[AttributeDeclaration], fields: Var[FieldFields])
    case Constructor(className: BeEntityName, parameters: Var[String], assign: Var[Boolean])
    case AddClass(name: Var[String])
    case AddFunction(className: BeEntityName, fields: Var[MethodFields])
  }

  private def validName(name: String): Boolean = name.matches("[A-Za-z_$][A-Za-z0-9_$]*")
}
