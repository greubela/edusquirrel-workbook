package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.basic.ModalDialog
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLanguage.{Action, Structure}
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased.SingleModule

/** The modal dialogs that add a class or a member (function, attribute, constructor) to the module or a class of a
  * structured Python answer. A successful request writes the extended answer to `state` and passes the new entry to
  * `show`. Each dialog's kind holds its caption ([[PythonStructureDialog.Kind]]).
  */
final class PythonStructureDialog(
    state: Var[SingleModule],
    labels: PythonEditorLabels,
    show: Observer[UmlEntityKey]
) extends Structure {

  import PythonStructureDialog.*

  /** The open dialog, with what the student typed into it. */
  private val request = Var(Option.empty[Request])
  /** Whether the last submission was refused. */
  private val error = Var(false)

  override val dialog: Modifier[HtmlElement] = child.maybe <-- request.signal.map(_.map(render))

  override def addClass: Action = action(Kind.AddClass, PythonMethodEditing.module)

  override def addMembers(umlClass: UmlClass): Seq[Action] =
    Seq(action(Kind.AddFunction, umlClass.sourceKey), action(Kind.AddAttribute, umlClass.sourceKey)) ++
      Option.when(umlClass.sourceKey != PythonMethodEditing.module)(action(Kind.AddConstructor, umlClass.sourceKey))

  private def action(kind: Kind, owner: BeEntityName): Action = Action(labels(kind.label), () => open(kind, owner))

  private def open(kind: Kind, owner: BeEntityName): Unit = {
    error.set(false)
    request.set(Some(Request(kind, owner, Var(Fields()))))
  }

  private def close(): Unit = request.set(None)

  /** Writes what `current` adds and shows the added entry, or refuses it. */
  private def submit(current: Request): Unit = current.added(state.now()) match {
    case Some(next) =>
      state.set(next)
      close()
      val model = ProgrammingStateConverter.umlDiagram(next.state).classes.find(_.sourceKey == current.revealedOwner)
      val member = current.revealedFunction.flatMap(name => model.flatMap(_.functions.find(_.name == name))).map(_.key)
      model.foreach(clazz => show.onNext(member.getOrElse(clazz.key)))
    case None => error.set(true)
  }

  private def inputField(label: LanguageMapContentId, field: Var[String]): Element = labelTag(cls := "java-function-editor__field",
    span(child.text <-- labels(label)), input(value <-- field.signal, onInput.mapToValue --> field.writer))

  private def render(current: Request): Element = {
    val kind = current.kind
    val fields = current.fields

    def text(get: Fields => String)(set: (Fields, String) => Fields) = fields.zoomLazy(get)(set)

    dialogTag(cls := "java-function-editor__dialog", aria.label <-- labels(kind.label),
      ModalDialog.whileMounted(() => close()),
      h2(child.text <-- labels(kind.label)),
      Option.when(kind != Kind.AddConstructor)(inputField(Label.Name, text(_.name)((value, next) => value.copy(name = next)))),
      Option.when(kind.addsFunction)(inputField(Label.Parameters, text(_.parameters)((value, next) => value.copy(parameters = next)))),
      Option.when(kind == Kind.AddFunction || kind == Kind.AddAttribute)(
        inputField(Label.Type, text(_.annotation)((value, next) => value.copy(annotation = next)))),
      Option.when(kind == Kind.AddAttribute)(inputField(Label.Initializer, text(_.initializer)((value, next) => value.copy(initializer = next)))),
      Option.when(kind == Kind.AddFunction && current.owner != PythonMethodEditing.module)(labelTag(
        input(typ := "checkbox", checked <-- fields.signal.map(_.static), onChange.mapToChecked --> (next => fields.update(_.copy(static = next)))),
        span(child.text <-- labels(Label.Static)))),
      p(role := "alert", child.text <-- error.signal.combineWith(labels(Label.InvalidDeclaration)).map((bad, message) => if bad then message else "")),
      div(cls := "java-function-editor__dialog-actions",
        button(typ := "button", child.text <-- labels(Label.Cancel), onClick --> (_ => close())),
        button(typ := "button", child.text <-- labels(kind.label), onClick --> (_ => submit(current)))))
  }
}

object PythonStructureDialog {
  /** The dialogs' field and message labels. */
  private object Label {
    val Name: LanguageMapContentId = InteractionEditorLabel.PythonEditor("Name")
    val Parameters: LanguageMapContentId = InteractionEditorLabel.PythonEditor("Parameters")
    val Type: LanguageMapContentId = InteractionEditorLabel.PythonEditor("Type")
    val Initializer: LanguageMapContentId = InteractionEditorLabel.PythonEditor("Initializer")
    val Static: LanguageMapContentId = InteractionEditorLabel.PythonEditor("Static")
    val InvalidDeclaration: LanguageMapContentId = InteractionEditorLabel.PythonEditor("InvalidDeclaration")
    val Cancel: LanguageMapContentId = InteractionEditorLabel.Editor("Cancel")
  }

  /** What a dialog adds, with the `label` of its caption. */
  private enum Kind(val label: LanguageMapContentId) {
    case AddClass extends Kind(InteractionEditorLabel.PythonEditor("AddClass"))
    case AddFunction extends Kind(InteractionEditorLabel.PythonEditor("AddFunction"))
    case AddAttribute extends Kind(InteractionEditorLabel.PythonEditor("AddAttribute"))
    case AddConstructor extends Kind(InteractionEditorLabel.PythonEditor("AddConstructor"))

    def addsFunction: Boolean = this == AddFunction || this == AddConstructor
  }

  /** What the student typed into a dialog. */
  private final case class Fields(name: String = "", parameters: String = "", annotation: String = "", initializer: String = "",
      static: Boolean = false)

  /** An open dialog adding a `kind` of entry to the module or class stored under `owner`, with its `fields`. */
  private final case class Request(kind: Kind, owner: BeEntityName, fields: Var[Fields]) {
    private def identifier = fields.now().name.trim

    private def module = owner == PythonMethodEditing.module

    private def functionName = if kind == Kind.AddConstructor then "__init__" else identifier

    /** The owner whose box shows the added entry. */
    def revealedOwner: BeEntityName = if kind == Kind.AddClass then BeEntityName.fromCodeString(identifier) else owner

    /** The added function's name, which is shown instead of its owner. */
    def revealedFunction: Option[String] = Option.when(kind.addsFunction)(functionName)

    /** `current` with the entry added, unless it is invalid or exists already. */
    def added(current: SingleModule): Option[SingleModule] = {
      val validName = PythonMethodEditing.validName(identifier)
      if kind == Kind.AddClass then {
        val key = BeEntityName.fromCodeString(identifier)
        Option.when(validName && !current.definedClasses.contains(key) && PythonMethodEditing.valid(s"class $identifier:\n    pass\n"))(
          current.withClasses(current.definedClasses.toVector :+ (key -> s"class $identifier:\n    pass")))
      } else PythonMethodEditing.source(current, owner).flatMap { code =>
        val next = PythonMethodEditing.insert(code, declaration, module)
        val duplicate = if kind == Kind.AddAttribute then ProgrammingStateConverter.umlDiagram(current.state).classes.find(_.sourceKey == owner)
          .exists(_.attributes.exists(_.name == identifier))
        else PythonMethodEditing.functions(code, module).exists(_.name == functionName)
        Option.when((validName || kind == Kind.AddConstructor) && !duplicate && PythonMethodEditing.valid(next))(
          PythonMethodEditing.updated(current, owner, next))
      }
    }

    /** The added member's declaration: an attribute, or a function's skeleton (a constructor assigning its parameters). */
    private def declaration: String = {
      val typed = fields.now()
      val annotation = typed.annotation.trim
      if kind == Kind.AddAttribute then
        identifier + Option.when(annotation.nonEmpty)(": " + annotation).getOrElse("") +
          " = " + Option(typed.initializer.trim).filter(_.nonEmpty).getOrElse("None")
      else {
        val ownParameters = typed.parameters.trim
        val receiver = if module || typed.static then "" else "self" + (if ownParameters.nonEmpty then ", " else "")
        val returns = annotation match {
          case "" | "None" => "";
          case value => " -> " + value
        }
        val decorator = if typed.static && !module then "@staticmethod\n" else ""
        val skeleton = s"${decorator}def $functionName($receiver$ownParameters)$returns:\n    pass"
        val parsed = PythonMethodEditing.functions(skeleton, moduleScope = true).headOption
        val assignments = if kind == Kind.AddConstructor then parsed.toSeq.flatMap(_.parameters).filterNot(_.name == "self")
          .map(parameter => s"    self.${parameter.name} = ${parameter.name}").mkString("\n") else ""
        if assignments.nonEmpty then skeleton.stripSuffix("    pass") + assignments else skeleton
      }
    }
  }
}
