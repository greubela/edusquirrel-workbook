package it.evadid.homepage.webElements.editor.code.PythonEditor

import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.basic.PageScrollLock
import it.evadid.homepage.webElements.editor.code.component.CodeComponentLanguage.{Action, Structure}
import it.evadid.vm.editing.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.structure.PythonUmlDiagram
import it.evadid.workbook.interactions.programming.state.ProgrammingStatePythonStructured
import org.scalajs.dom

/** The modal dialogs that add a class or a member (function, attribute, constructor) to the module or a class of a
  * structured Python answer. A successful request writes the extended answer to `state` and passes the new entry to
  * `show`. Each dialog's kind is the `blockeditor` key of its caption.
  */
final class PythonStructureDialog(
    state: Var[ProgrammingStatePythonStructured],
    labels: PythonEditorLabels,
    show: Observer[UmlEntityKey]
) extends Structure {
  private val request = Var(Option.empty[String])
  private val owner = Var(PythonMethodEditing.module)
  private val name = Var("")
  private val parameters = Var("")
  private val annotation = Var("")
  private val initializer = Var("")
  private val static = Var(false)
  private val error = Var(false)

  override val dialog: Modifier[HtmlElement] = child.maybe <-- request.signal.map(_.map(renderDialog))

  override def addClass: Action = action("pythonAddClass", PythonMethodEditing.module)

  override def addMembers(umlClass: UmlClass): Seq[Action] =
    Seq(action("pythonAddFunction", umlClass.sourceKey), action("pythonAddAttribute", umlClass.sourceKey)) ++
      Option.when(umlClass.sourceKey != PythonMethodEditing.module)(action("pythonAddConstructor", umlClass.sourceKey))

  private def action(kind: String, className: BeEntityName): Action = Action(labels(kind), () => open(kind, className))

  private def open(kind: String, className: BeEntityName): Unit = {
    owner.set(className); name.set(""); parameters.set(""); annotation.set(""); initializer.set(""); static.set(false); error.set(false)
    request.set(Some(kind))
  }

  private def submit(kind: String): Unit = {
    val current = state.now()
    val className = owner.now()
    val module = className == PythonMethodEditing.module
    val identifier = name.now().trim
    val validName = PythonMethodEditing.validName(identifier)
    val result = if kind == "pythonAddClass" then {
      val key = BeEntityName.fromCodeString(identifier)
      Option.when(validName && !current.definedClasses.contains(key) && PythonMethodEditing.valid(s"class $identifier:\n    pass\n"))(
        current.copy(definedClasses = current.definedClasses.updated(key, s"class $identifier:\n    pass\n")))
    } else PythonMethodEditing.source(current, className).flatMap { code =>
      val functionName = if kind == "pythonAddConstructor" then "__init__" else identifier
      val ownParameters = parameters.now().trim
      val receiver = if module || static.now() then "" else "self" + (if ownParameters.nonEmpty then ", " else "")
      val returns = annotation.now().trim match { case "" | "None" => ""; case value => " -> " + value }
      val decorator = if static.now() && !module then "@staticmethod\n" else ""
      val declaration = if kind == "pythonAddAttribute" then
        identifier + Option.when(annotation.now().trim.nonEmpty)(": " + annotation.now().trim).getOrElse("") +
          " = " + Option(initializer.now().trim).filter(_.nonEmpty).getOrElse("None")
      else {
        val skeleton = s"${decorator}def $functionName($receiver$ownParameters)$returns:\n    pass"
        val parsed = SourceParsing.parse(skeleton, SourceLanguage.Python).structured.functions.headOption
        val assignments = if kind == "pythonAddConstructor" then parsed.toSeq.flatMap(_.parameters).filterNot(_.name == "self")
          .map(p => s"    self.${p.name} = ${p.name}").mkString("\n") else ""
        if assignments.nonEmpty then skeleton.stripSuffix("    pass") + assignments else skeleton
      }
      val next = PythonMethodEditing.insert(code, declaration, module)
      val duplicate = if kind == "pythonAddAttribute" then PythonUmlDiagram(current).classes.find(_.sourceKey == className)
        .exists(_.attributes.exists(_.name == identifier))
      else PythonMethodEditing.functions(code, module).exists(_.name == functionName)
      Option.when((validName || kind == "pythonAddConstructor") && !duplicate && PythonMethodEditing.valid(next))(
        PythonMethodEditing.updated(current, className, next))
    }
    result match {
      case Some(next) =>
        state.set(next); request.set(None)
        val key = if kind == "pythonAddClass" then BeEntityName.fromCodeString(identifier) else className
        val model = PythonUmlDiagram(next).classes.find(_.sourceKey == key)
        val member = if kind == "pythonAddFunction" || kind == "pythonAddConstructor" then
          model.flatMap(_.functions.find(_.name == (if kind == "pythonAddConstructor" then "__init__" else identifier))).map(_.key)
        else None
        model.foreach(clazz => show.onNext(member.getOrElse(clazz.key)))
      case _ => error.set(true)
    }
  }

  private def inputField(key: String, valueVar: Var[String]): Element = labelTag(cls := "java-function-editor__field",
    span(child.text <-- labels(key)), input(value <-- valueVar.signal, onInput.mapToValue --> valueVar.writer))

  private def renderDialog(kind: String): Element = dialogTag(cls := "java-function-editor__dialog", aria.label <-- labels(kind),
    onMountCallback(ctx => ctx.thisNode.ref.asInstanceOf[dom.html.Dialog].showModal()),
    onUnmountCallback(node => node.ref.asInstanceOf[dom.html.Dialog].close()), PageScrollLock.whileMounted,
    new EventProp[dom.Event]("cancel") --> { event => event.preventDefault(); request.set(None) },
    h2(child.text <-- labels(kind)),
    Option.when(kind != "pythonAddConstructor")(inputField("pythonName", name)),
    Option.when(kind == "pythonAddFunction" || kind == "pythonAddConstructor")(inputField("pythonParameters", parameters)),
    Option.when(kind == "pythonAddFunction" || kind == "pythonAddAttribute")(inputField("pythonType", annotation)),
    Option.when(kind == "pythonAddAttribute")(inputField("pythonInitializer", initializer)),
    Option.when(kind == "pythonAddFunction" && owner.now() != PythonMethodEditing.module)(labelTag(
      input(typ := "checkbox", checked <-- static.signal, onChange.mapToChecked --> static.writer), span(child.text <-- labels("pythonStatic")))),
    p(role := "alert", child.text <-- error.signal.combineWith(labels("pythonInvalidDeclaration")).map((bad, message) => if bad then message else "")),
    div(cls := "java-function-editor__dialog-actions",
      button(typ := "button", child.text <-- labels("cancel"), onClick --> (_ => request.set(None))),
      button(typ := "button", child.text <-- labels(kind), onClick --> (_ => submit(kind)))))
}
