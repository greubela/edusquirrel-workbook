package it.evadid.homepage.webElements.editor.code.uml.JavaEditor

import it.evadid.vm.editing.JavaMethodEditing
import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentSource
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.JavaEditorLabels
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.JavaEditorLabels.Key
import it.evadid.homepage.webElements.editor.code.uml.{UmlAction, UmlStructure, UmlStructureDialog}
import it.evadid.vm.editing.ClassRenaming
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.structure.JavaUmlDiagram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured
import scala.collection.immutable.VectorMap

/** The modal dialogs that add a class or a member to a structured Java answer or edit an attribute, the deletion
  * of a selected method, and renaming (with its uses and constructors) and deleting a class.
  *
  * A successful request writes the extended answer to `state` and passes the new entry to `show`.
  */
final class JavaStructureDialog(
    state: Var[ProgrammingStateJavaStructured],
    labels: JavaEditorLabels,
    show: Observer[UmlEntityKey],
    removingShown: Signal[Boolean]
) extends UmlStructure {
  import JavaMethodEditing.*

  /** Shows the class stored under `className` or, when `functionCode` names one, its function. */
  private def reveal(className: BeEntityName, functionCode: Option[String]): Unit =
    JavaUmlDiagram(state.now()).editable.key(className, functionCode).foreach(show.onNext)

  override def addClass: UmlAction = UmlAction(labels(Key.AddClass), () => addClassDialog())

  override def addMembers(umlClass: UmlClass): Seq[UmlAction] =
    Seq(UmlAction(labels(Key.AddAttribute), () => addField(umlClass.sourceKey))) ++
      Option.when(!umlClass.isInterface)(UmlAction(labels(Key.AddConstructor), () => addConstructor(umlClass.sourceKey))) :+
      UmlAction(labels(Key.AddFunction), () => addFunction(umlClass.sourceKey))

  override def functionActions(umlClass: UmlClass, key: UmlEntityKey): Seq[UmlAction] =
    Seq(UmlAction(labels(Key.Delete), () => deleteFunction(umlClass.sourceKey, key)))

  /** An attribute opens its dialog when its declaration is unique in its class. */
  override def chooseAttribute(className: BeEntityName, name: String): Unit =
    state.now().definedClasses.get(className).foreach { code =>
      val owner = SourceParsing.parse(code, SourceLanguage.Java).structured.classes.headOption
      owner.flatMap(_.fields.find(_.name == name)).filter(field => owner.get.fields.count(_.span == field.span) == 1)
        .foreach(editField(className, _))
    }

  override def editsClass(umlClass: UmlClass): Boolean = state.now().definedClasses.contains(umlClass.sourceKey)

  override def renameClass(umlClass: UmlClass, name: String): Option[UmlEntityKey] = {
    val current = state.now()
    val key = BeEntityName.fromCodeString(name)
    val taken = current.definedClasses.keys.exists(other => other != umlClass.sourceKey && FragmentSource.sameName(other, key))
    val classes = current.definedClasses.toVector
    val next = Option.when(validName(name) && !taken)(ClassRenaming.java(classes.map(_._2), umlClass.sourceKey.spelling(), name)).flatten
      .map(sources => current.withClasses(VectorMap.from(classes.map(_._1).map(className =>
        if className == umlClass.sourceKey then key else className).zip(sources))))
    next.filter(renamed => parses(renamed.toString)).flatMap { renamed =>
      state.set(renamed)
      JavaUmlDiagram(renamed).editable.key(key)
    }
  }

  override def deleteClass(umlClass: UmlClass): Unit =
    state.update(current => current.withClasses(VectorMap.from(current.definedClasses) - umlClass.sourceKey))

  private def deleteFunction(className: BeEntityName, key: UmlEntityKey): Unit =
    for code <- state.now().definedClasses.get(className); entity <- JavaUmlDiagram(state.now()).entity(key);
      owner <- SourceParsing.parse(code, SourceLanguage.Java).structured.programClasses.headOption;
      method <- owner.functions.find(_.code.trim == entity.fullCode.trim) do {
      state.update(current => current.withClasses(current.definedClasses.updated(className,
        code.substring(0, method.span.start) + code.substring(method.span.end))))
      reveal(className, None)
    }

  private val request = Var(Option.empty[JavaStructureRequest])
  private val error = Var(Option.empty[Key])

  private def addClassDialog(): Unit = open(JavaStructureRequest.AddClass(Var("")))

  private def addFunction(className: BeEntityName): Unit = open(JavaStructureRequest.AddFunction(className, Var(JavaMethodFields())))

  private def addField(className: BeEntityName): Unit = open(JavaStructureRequest.Field(className, None, Var(JavaFieldFields())))

  private def editField(className: BeEntityName, field: it.evadid.vm.parsing.source.JavaFieldStructured): Unit =
    open(JavaStructureRequest.Field(className, Some(field), Var(JavaFieldFields(field.name, field.javaType,
      field.initializer.getOrElse(""), field.modifiers.find(Set("public", "private", "protected")).getOrElse(""), field.isStatic))))

  private def addConstructor(className: BeEntityName): Unit = open(JavaStructureRequest.Constructor(className, Var(""), Var(true)))

  private def sourceOf(className: BeEntityName) = state.now().definedClasses.get(className)
  private def ownerOf(text: String) = discover(text).headOption

  private def commitMember(className: BeEntityName, edited: String, function: Boolean, before: String): Unit = {
    val parsed = SourceParsing.parse(edited, SourceLanguage.Java)
    if parsed.structured.balanced && parsed.syntax.isRight && ownerOf(edited).nonEmpty then {
      state.update(current => current.withClasses(current.definedClasses.updated(className, edited)))
      close()
      val added = if function then ownerOf(edited).toSeq.flatMap(_.functions).find(method => !before.contains(method.code)).map(_.code) else None
      reveal(className, added)
    } else error.set(Some(Key.FunctionNotAdded))
  }

  private def saveField(className: BeEntityName, previous: Option[it.evadid.vm.parsing.source.JavaFieldStructured], fields: JavaFieldFields): Unit =
    for text <- sourceOf(className); owner <- ownerOf(text) do {
      val currentField = previous.flatMap(old => owner.fields.find(field => field.name == old.name && field.code == old.code))
      if previous.nonEmpty && (currentField.isEmpty || owner.fields.count(_.span == currentField.get.span) != 1) then error.set(Some(Key.FunctionNotAdded))
      else if !validName(fields.name.trim) || fields.javaType.trim.isEmpty then error.set(Some(Key.InvalidFunctionName))
      else if owner.fields.exists(field => field.name == fields.name.trim && !previous.exists(_.name == field.name)) then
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
      val constructor = ownerOf(candidate).toSeq.flatMap(_.functions).find(method => method.isConstructor && method.span.start >= closingBrace(owner))
      constructor match {
        case Some(method) if !owner.functions.exists(existing => existing.isConstructor && existing.parameters.map(_.javaType) == method.parameters.map(_.javaType)) =>
          val assignments = if assign then method.parameters.filter(parameter => owner.fields.exists(field => field.name == parameter.name && !field.isStatic))
            .map(parameter => s"    this.${parameter.name} = ${parameter.name};").mkString("\n") else ""
          val complete = s"public ${owner.name}($parameters) {\n$assignments\n  }"
          commitMember(className, insertMethod(text, owner, complete), true, text)
        case _ => error.set(Some(Key.FunctionNotAdded))
      }
    }

  override val dialog: Modifier[HtmlElement] = child <-- request.signal.map(_.fold(emptyNode)(render))

  private def open(next: JavaStructureRequest): Unit = {
    error.set(None)
    request.set(Some(next))
  }

  private def close(): Unit = request.set(None)

  private def submitClass(name: String): Unit = {
    val current = state.now()
    val key = BeEntityName.fromCodeString(name)
    if !validName(name) then error.set(Some(Key.InvalidClassName))
    else if current.definedClasses.keys.exists(FragmentSource.sameName(_, key)) then error.set(Some(Key.ClassExists))
    else {
      val next = current.withClasses(VectorMap.from(current.definedClasses) + (key -> s"class $name {\n}"))
      if parses(next.toString) then {
        state.set(next)
        close()
        reveal(key, None)
      } else error.set(Some(Key.ClassNotAdded))
    }
  }

  private def submitFunction(className: BeEntityName, fields: JavaMethodFields): Unit = {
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
          .find(method => method.span.start >= closingBrace(target) && method.name == name)
          .map(_.code))
      } else error.set(Some(Key.FunctionNotAdded))
    }
  }

  private def render(current: JavaStructureRequest): Element = {
    val (caption, fields, submit) = current match {
      case JavaStructureRequest.AddClass(name) =>
        (Key.AddClass, field(Key.ClassName, name), () => submitClass(name.now().trim))
      case JavaStructureRequest.Field(className, previous, draft) => (if previous.isEmpty then Key.AddAttribute else Key.EditAttribute,
        div(cls := "java-function-editor__dialog-fields",
          field(Key.AttributeName, draft.zoomLazy(_.name)((v, n) => v.copy(name = n))),
          field(Key.AttributeType, draft.zoomLazy(_.javaType)((v, n) => v.copy(javaType = n))),
          field(Key.Initializer, draft.zoomLazy(_.initializer)((v, n) => v.copy(initializer = n))),
          labelTag(cls := "java-function-editor__field", span(child.text <-- labels(Key.Visibility)),
            select(value <-- draft.signal.map(_.visibility), onChange.mapToValue --> (next => draft.update(_.copy(visibility = next))),
              Seq("public", "protected", "private", "").map(v => option(value := v, if v.isEmpty then "~" else v)))),
          UmlStructureDialog.checkbox(labels(Key.StaticMethod), draft.zoomLazy(_.isStatic)((v, n) => v.copy(isStatic = n)))),
        () => saveField(className, previous, draft.now()))
      case JavaStructureRequest.Constructor(className, parameters, assign) => (Key.AddConstructor,
        div(cls := "java-function-editor__dialog-fields", field(Key.Parameters, parameters),
          UmlStructureDialog.checkbox(labels(Key.AssignFields), assign)), () => submitConstructor(className, parameters.now(), assign.now()))
      case JavaStructureRequest.AddFunction(className, method) => (Key.AddFunction, div(cls := "java-function-editor__dialog-fields",
        field(Key.FunctionName, method.zoomLazy(_.name)((value, next) => value.copy(name = next))),
        field(Key.ReturnType, method.zoomLazy(_.returnType)((value, next) => value.copy(returnType = next))),
        field(Key.Parameters, method.zoomLazy(_.parameters)((value, next) => value.copy(parameters = next))),
        UmlStructureDialog.checkbox(labels(Key.StaticMethod), method.zoomLazy(_.isStatic)((value, next) => value.copy(isStatic = next)),
          cls := "java-function-editor__method-option")), () => submitFunction(className, method.now()))
    }
    val deleteButton: Option[Element] = current match {
          case JavaStructureRequest.Field(className, Some(old), _) => Some(button(typ := "button", cls := "java-function-editor__button",
            child.text <-- labels(Key.Delete), onClick --> { _ =>
              for text <- sourceOf(className); owner <- ownerOf(text); field <- owner.fields.find(field => field.name == old.name && field.code == old.code)
                if owner.fields.count(_.span == field.span) == 1 do
                commitMember(className, text.substring(0, field.span.start) + text.substring(field.span.end), false, text)
            }))
          case _ => None
    }
    UmlStructureDialog(labels(caption), fields,
      error.signal.combineWith(labels.all).map((key, texts) => key.fold("")(texts)),
      labels(caption), labels(Key.Cancel), Observer(_ => submit()), () => close(),
      // Like the diagram's removing buttons, Delete is offered only with the structure buttons.
      extraActions = child.maybe <-- removingShown.map(shown => deleteButton.filter(_ => shown)))
  }

  private def field(caption: Key, fieldValue: Var[String]): Element = UmlStructureDialog.field(labels(caption), fieldValue)

  private def validName(name: String): Boolean = name.matches("[A-Za-z_$][A-Za-z0-9_$]*")
}
