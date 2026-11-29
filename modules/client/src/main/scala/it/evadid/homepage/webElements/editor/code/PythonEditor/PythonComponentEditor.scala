package it.evadid.homepage.webElements.editor.code.PythonEditor

import it.evadid.vm.editing.ProgramEntryPoint

import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.uml.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.basic.PageScrollLock
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaConfigControls, EvaEditorContext, EvaEditorTab, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.code.EvaEditor.uml.UmlStructureSelector
import it.evadid.homepage.webElements.editor.code.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.fragment.FragmentCodeEditor
import it.evadid.homepage.webElements.editor.code.fragment.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.code.ProgrammingStateView
import it.evadid.homepage.webElements.editor.code.program.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig.{codeMirrorConfigVar, diagramShownVar, modeVar}
import it.evadid.vm.editing.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.structure.PythonUmlDiagram
import it.evadid.workbook.interactions.programming.state.*
import org.scalajs.dom

/** Python's class/function/full views share source parsing, UML rendering and CodeMirror with Java. Its modes are
  * Eva toolbar controls, the class diagram's display an Eva setting; both, the diagram's contents and the CodeMirror
  * settings are `config`. It opens in the configured mode at the program's entry point.
  */
final class PythonComponentEditor(state: Var[ProgrammingStatePythonStructured], context: EvaEditorContext,
    config: Var[FractionalCodeEditorConfig] = Var(FractionalCodeEditorConfig.Default), analyzer: ProgramAnalyzer = ProgramAnalyzer.shared)
    extends HtmlAppElement with EvaToolbarControls with EvaConfigControls {
  private val labels = context.labels.python
  private val mode = config.modeVar
  private val editorConfig = config.codeMirrorConfigVar
  private val umlConfig = config.signal.map(_.umlConfig).distinct
  private val addingShown = umlConfig.map(_.showButtonsForAdding).distinct
  private val selection = Var(Option.empty[UmlEntityKey])
  private val dialog = Var(Option.empty[String])
  private val structure = EvaConfigControls.DiagramDisplay(config.diagramShownVar)
  /** The printed-program offset to continue at in the editor created after a draft widened. */
  private val pendingCursor = Var(Option.empty[Int])
  private val owner = Var(PythonMethodEditing.module)
  private val name = Var("")
  private val parameters = Var("")
  private val annotation = Var("")
  private val initializer = Var("")
  private val static = Var(false)
  private val error = Var(false)
  /** The program's modules and classes, then the read-only modules it uses without defining them (worker analysis). */
  private val diagram = state.signal.map(PythonUmlDiagram(_)).combineWith(ProgramAnalyzer.latest(
    analyzer.statusOf(state.signal, context.environment.programming), UmlClassDiagram(Nil))(result =>
      PythonUmlDiagram.external(result.libraryDependencies, result.unknownDependency))).map(_.including(_))

  private def choose(key: UmlEntityKey): Unit =
    Var.set(selection -> Some(key), mode -> (if key.member.exists(_.kind == UmlEntityKind.Function) then Mode.Function else Mode.Class))

  /** Shows a draft holding several declarations: its module or class in Class Mode, or the full program. */
  private def widen(scope: Scope, owner: BeEntityName): Unit = scope match {
    case Scope.Owner => Var.set(mode -> Mode.Class,
      selection -> PythonUmlDiagram(state.now()).classes.find(_.sourceKey == owner).map(_.key).orElse(selection.now()))
    case Scope.Program => mode.set(Mode.Program)
  }

  private def open(kind: String, className: BeEntityName): Unit = {
    owner.set(className); name.set(""); parameters.set(""); annotation.set(""); initializer.set(""); static.set(false); error.set(false)
    dialog.set(Some(kind))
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
        state.set(next); dialog.set(None)
        val key = if kind == "pythonAddClass" then BeEntityName.fromCodeString(identifier) else className
        val model = PythonUmlDiagram(next).classes.find(_.sourceKey == key)
        val member = if kind == "pythonAddFunction" || kind == "pythonAddConstructor" then
          model.flatMap(_.functions.find(_.name == (if kind == "pythonAddConstructor" then "__init__" else identifier))).map(_.key)
        else None
        model.foreach(clazz => choose(member.getOrElse(clazz.key)))
      case _ => error.set(true)
    }
  }

  private def inputField(key: String, valueVar: Var[String]): Element = labelTag(cls := "java-function-editor__field",
    span(child.text <-- labels(key)), input(value <-- valueVar.signal, onInput.mapToValue --> valueVar.writer))

  private def renderDialog(kind: String): Element = dialogTag(cls := "java-function-editor__dialog", aria.label <-- labels(kind),
    onMountCallback(ctx => ctx.thisNode.ref.asInstanceOf[dom.html.Dialog].showModal()),
    onUnmountCallback(node => node.ref.asInstanceOf[dom.html.Dialog].close()), PageScrollLock.whileMounted,
    new EventProp[dom.Event]("cancel") --> { event => event.preventDefault(); dialog.set(None) },
    h2(child.text <-- labels(kind)),
    Option.when(kind != "pythonAddConstructor")(inputField("pythonName", name)),
    Option.when(kind == "pythonAddFunction" || kind == "pythonAddConstructor")(inputField("pythonParameters", parameters)),
    Option.when(kind == "pythonAddFunction" || kind == "pythonAddAttribute")(inputField("pythonType", annotation)),
    Option.when(kind == "pythonAddAttribute")(inputField("pythonInitializer", initializer)),
    Option.when(kind == "pythonAddFunction" && owner.now() != PythonMethodEditing.module)(labelTag(
      input(typ := "checkbox", checked <-- static.signal, onChange.mapToChecked --> static.writer), span(child.text <-- labels("pythonStatic")))),
    p(role := "alert", child.text <-- error.signal.combineWith(labels("pythonInvalidDeclaration")).map((bad, message) => if bad then message else "")),
    div(cls := "java-function-editor__dialog-actions",
      button(typ := "button", child.text <-- labels("cancel"), onClick --> (_ => dialog.set(None))),
      button(typ := "button", child.text <-- labels(kind), onClick --> (_ => submit(kind)))))

  /** The editor of the selected entry, created for this selection and released when another one is chosen. */
  private def sourceEditor(key: Option[UmlEntityKey], view: Mode): Element = {
    val owner = key.map(entry => BeEntityName.fromCodeString(entry.className)).getOrElse(PythonMethodEditing.module)
    val marks = context.conversionDiagnostics.combineWith(context.sourceDiagnostics(state.signal)).map(_ ++ _)
    def selected[I](editor: FragmentCodeEditor[ProgrammingStatePythonStructured, I], identity: I): Element = {
      editor.select(identity)
      pendingCursor.now().foreach(editor.placeCursor)
      editor.getDomElement().amend(onMountCallback(_ => pendingCursor.set(None)),
        editor.widened.changes.collect { case Some(scope) => scope } --> { scope =>
          pendingCursor.set(editor.printedCursor)
          widen(scope, owner)
        })
    }
    (view, key.flatMap(_.member)) match {
      case (Mode.Program, _) => div(cls := "java-function-editor__source", onMountCallback(_ => pendingCursor.set(None)), CodeMirrorEditor(context.logger,
        state.bimap(_.toString)(ProgrammingStatePythonStructured(_)).distinct, Python, editorConfig, context.loading, diagnostics = marks,
        sameSource = (left, right) => left == right || ProgrammingStatePythonStructured(left) == ProgrammingStatePythonStructured(right),
        caret = Var(pendingCursor.now())).getDomElement())
      case (Mode.Function, Some(member)) if member.kind == UmlEntityKind.Function =>
        selected(PythonFunctionEditor(context.logger, state, context.loading, editorConfig, marks),
          PythonFunctionEditor.Function(owner, member.name, member.occurrence))
      case _ => selected(PythonClassEditor(context.logger, state, context.loading, editorConfig, marks), owner)
    }
  }

  /** The mode tabs. */
  override lazy val toolbarControls: Element = div(cls := "eva-editor__controls",
    EvaToolbarControls.segments(labels("pythonModes"), "tablist", Mode.values.toSeq.map(value =>
      button(typ := "button", role := "tab", PythonComponentEditor.modeIcon(value).element, span(child.text <-- labels(PythonComponentEditor.modeLabel(value))),
        aria.selected <-- mode.signal.map(_ == value), onClick --> (_ => mode.set(value))))))

  /** Showing or hiding the class diagram. */
  override def configControls: Element =
    structure.setting(labels("classDiagram"), labels("javaShowClasses"), labels("javaHideClasses"))

  override def getDomElement(): Element = div(cls := "java-function-based-editor python-component-editor",
    structure.binders(selection.signal.changes),
    onMountCallback { _ =>
      // Selects where the program starts (ProgramEntryPoint.python): its `main` function, else its module code.
      val module = UmlEntityKey(PythonMethodEditing.module.spelling(), None)
      selection.set(ProgramEntryPoint.python(state.now()) match {
        case ProgramEntryPoint.Python.Function(function) => PythonUmlDiagram(state.now()).classes
          .find(_.key == module).flatMap(_.functions.find(_.name == function.name)).map(_.key).orElse(Some(module))
        case ProgramEntryPoint.Python.Module => Some(module)
      })
    },
    navTag(cls := "java-function-editor__diagram-section", aria.label <-- labels("classDiagram"),
      structure.section.header(it.evadid.homepage.webElements.editor.code.JavaEditor.JavaComponentEditor.sectionTitle(
        labels("classDiagram"), labels("classDiagramHint"))),
      structure.section.body(new UmlStructureSelector(diagram, selection.signal, Observer(choose), classFooter = clazz => div(
      children <-- addingShown.map(shown => if !shown then Nil else Seq(
        button(typ := "button", child.text <-- labels("pythonAddFunction"), onClick --> (_ => open("pythonAddFunction", clazz.sourceKey))),
        button(typ := "button", child.text <-- labels("pythonAddAttribute"), onClick --> (_ => open("pythonAddAttribute", clazz.sourceKey)))) ++
        Option.when(clazz.sourceKey != PythonMethodEditing.module)(button(typ := "button", child.text <-- labels("pythonAddConstructor"),
          onClick --> (_ => open("pythonAddConstructor", clazz.sourceKey)))))),
      trailing = child.maybe <-- addingShown.map(shown => Option.when(shown)(button(typ := "button", cls := "uml-add-class",
        child.text <-- labels("pythonAddClass"), onClick --> (_ => open("pythonAddClass", PythonMethodEditing.module))))),
      showPrivateMethods = umlConfig.map(_.shouldShowPrivateMethods),
      labels = UmlStructureSelector.OriginLabels(labels(_))).getDomElement())),
    div(cls := "java-function-editor__workspace", child <-- selection.signal.combineWith(mode.signal).distinct.map(sourceEditor)),
    child.maybe <-- dialog.signal.map(_.map(renderDialog)))

  override def dismissOnOutsideClick: Boolean = false
}

object PythonComponentEditor {
  private def modeIcon(mode: Mode): UiIcon = mode match {
    case Mode.Function => UiIcon.Function
    case Mode.Class => UiIcon.Classes
    case Mode.Program => UiIcon.Source
  }

  /** The mode's `blockeditor` map key. */
  private def modeLabel(mode: Mode): String = mode match {
    case Mode.Function => "pythonModeFunction"
    case Mode.Class => "pythonModeClass"
    case Mode.Program => "pythonModeFull"
  }

  val forEvaTab: EvaEditorTab = new EvaEditorTab {
    override val language = Python
    override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
      val structured = ProgrammingStateView(binding.answer, inactive = ProgrammingStatePythonStructured("")) {
        case value: ProgrammingStatePythonStructured => value
        case value @ ProgrammingStateRaw(Python, _) => value.toPythonStructured
      }(identity)
      PythonComponentEditor(structured, binding.context, binding.fractionalConfig)
    }
  }
}
