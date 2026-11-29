package it.evadid.homepage.webElements.editor.code.JavaEditor

import it.evadid.vm.editing.JavaMethodEditing
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.structure.JavaUmlDiagram
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ProgrammingStateView
import it.evadid.homepage.webElements.editor.code.program.ProgramAnalyzer
import it.evadid.vm.analysis.SourceWarning
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.JavaEditor.JavaEditorLabels.Key
import it.evadid.homepage.webElements.editor.code.EditorAppearance
import it.evadid.homepage.webElements.editor.code.fragment.FragmentCodeEditor
import it.evadid.homepage.webElements.editor.code.fragment.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaConfigControls, EvaEditorTab, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.code.EvaEditor.uml.UmlStructureSelector
import it.evadid.core.datastructures.uml.*
import it.evadid.homepage.webElements.editor.code.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig.{codeMirrorConfigVar, diagramShownVar, modeVar}
import it.evadid.util.logging.Logger
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.*

import java.util.UUID

/** Edits a structured Java answer: its classes as a UML diagram on top and, below, the selection in a
  * [[JavaFunctionEditor]] (a function) or a [[JavaClassEditor]] (a class or one of its attributes), or the
  * full source. Both editors and the diagram observe the same answer Var. Its modes are Eva toolbar controls, the
  * diagram's display an Eva setting; both, the diagram's contents and the CodeMirror settings are `config`.
  */
final class JavaComponentEditor(
    logger: Logger,
    val state: Var[ProgrammingStateJavaStructured],
    labels: JavaEditorLabels,
    loadingLabel: Signal[String],
    reference: Option[() => Element] = None,
    appearance: Option[EditorAppearance] = None,
    config: Var[FractionalCodeEditorConfig] = Var(FractionalCodeEditorConfig.Default),
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil),
    environment: ProgrammingEnvironment = ProgrammingEnvironment.all,
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared
) extends HtmlAppElement with EvaToolbarControls with EvaConfigControls {
  import JavaComponentEditor.*
  import JavaEditorNavigation.isFunction

  private val classDiagram = state.signal.map(JavaUmlDiagram(_))
  private val analysis = analyzer.statusOf(state.signal, environment)
  /** What the program uses without defining it, from the worker's analysis; the last result stays while the next is pending. */
  private val externalClasses = ProgramAnalyzer.latest(analysis, UmlClassDiagram(Nil))(result =>
    JavaUmlDiagram.external(result.libraryDependencies, result.unknownDependency))
  /** Located warnings (unknown dependencies, unreadable statements), only while the analysis describes the current source. */
  private[JavaEditor] val warnings = analysis.combineWith(labels.warnings.all).map {
    case (ProgramAnalyzer.Status.Ready(result), texts) => result.warnings.map(warning =>
      CodeMirrorEditor.mark(warning, texts(warning.kind).replace("{name}", warning.subject)))
    case _ => Nil
  }
  /** Marks of the printed program; the fragment editors show those within their fragment. */
  private lazy val marks = diagnostics.combineWith(warnings).map(_ ++ _)
  private val structureReady = state.signal.map(_.definedClasses.values.forall(source =>
    SourceParsing.parse(source, SourceLanguage.Java).structured.balanced)).distinct

  private val navigation = JavaEditorNavigation(state, config.modeVar)
  private val umlConfig = config.signal.map(_.umlConfig).distinct
  private val addingShown = umlConfig.map(_.showButtonsForAdding).distinct
  private val editorConfig = config.codeMirrorConfigVar
  private val diagram = UmlStructureSelector(classDiagram.combineWith(externalClasses).map(_.including(_)), navigation.selection, navigation.choose,
    classFooter = clazz => div(
      child.maybe <-- navigation.selection.map(_.filter(key => key.className == clazz.name && isFunction(key))).map(_.map { key =>
        button(typ := "button", cls := "java-function-editor__button", child.text <-- labels(Key.javaDelete),
          onClick --> { _ =>
            for code <- state.now().definedClasses.get(clazz.sourceKey); entity <- JavaUmlDiagram(state.now()).entity(key);
              owner <- SourceParsing.parse(code, SourceLanguage.Java).structured.programClasses.headOption;
              method <- owner.functions.find(_.code.trim == entity.fullCode.trim) do {
              state.update(current => ProgrammingStateJavaStructured(current.definedClasses.updated(clazz.sourceKey,
                code.substring(0, method.span.start) + code.substring(method.span.end))))
              navigation.reveal(clazz.sourceKey, None)
            }
          })
      }),
      children <-- addingShown.map(shown => if !shown then Nil else Seq(
        button(typ := "button", cls := "java-function-editor__button", child.text <-- labels(Key.javaAddAttribute),
          disabled <-- structureReady.map(!_), onClick --> (_ => dialog.addField(clazz.sourceKey)))) ++
        Option.when(!clazz.isInterface)(button(typ := "button", cls := "java-function-editor__button", child.text <-- labels(Key.javaAddConstructor),
          disabled <-- structureReady.map(!_), onClick --> (_ => dialog.addConstructor(clazz.sourceKey)))) :+
        button(typ := "button", cls := "java-function-editor__button", child.text <-- labels(Key.javaAddFunction),
          disabled <-- structureReady.map(!_), onClick --> (_ => dialog.addFunction(clazz.sourceKey))))),
    trailing = child.maybe <-- addingShown.map(shown => Option.when(shown)(
      button(typ := "button", cls := "java-function-editor__button uml-add-class", child.text <-- labels(Key.javaAddClass),
        disabled <-- structureReady.map(!_), onClick --> (_ => dialog.addClass())))),
    showPrivateMethods = umlConfig.map(_.shouldShowPrivateMethods),
    labels = labels.uml)
  private val dialog = JavaStructureDialog(state, labels, navigation.reveal)
  private val functionEditor = JavaFunctionEditor(logger, state, loadingLabel, editorConfig, marks)
  private val classEditor = JavaClassEditor(logger, state, loadingLabel, editorConfig, marks)
  private val source = state.bimap(_.toString)(ProgrammingStateJavaStructured(_)).distinct
  /** Where the full source continues after a draft widened into it. */
  private val sourceCaret = Var(Option.empty[Int])
  private lazy val sourceEditor = CodeMirrorEditor(logger, source, language = Java, config = editorConfig,
    diagnostics = marks, loadingLabel = loadingLabel, caret = sourceCaret,
    sameSource = (left, right) => left == right || ProgrammingStateJavaStructured(left) == ProgrammingStateJavaStructured(right))

  private val structure = EvaConfigControls.DiagramDisplay(config.diagramShownVar)
  /** On a small screen the diagram covers the editor; it then closes when an entry is chosen. */
  private val presentation = appearance.getOrElse(new EditorAppearance)

  private val panel: Signal[Panel] =
    navigation.mode.combineWith(navigation.selection, functionEditor.located.combineWith(classEditor.located)).map {
      case (Mode.Program, _, _) => Panel.Source
      case (Mode.Function, Some(key), (true, _)) if isFunction(key) => Panel.Function
      case (Mode.Class, Some(_), (_, true)) => Panel.Class
      case _ => Panel.Empty
    }.distinct

  override def dismissOnOutsideClick: Boolean = false

  /** Points the editors at a diagram selection: its class, and the function if one is selected. */
  private def open(key: UmlEntityKey): Unit = {
    val current = state.now()
    val classes = JavaUmlDiagram(current)
    classes.sourceKey(key).foreach { className =>
      classEditor.select(className)
      key.member.filter(_.kind == UmlEntityKind.Attribute).foreach { member =>
        current.definedClasses.get(className).foreach { code =>
          val owner = SourceParsing.parse(code, SourceLanguage.Java).structured.classes.headOption
          owner.flatMap(_.fields.find(_.name == member.name)).filter(field => owner.get.fields.count(_.span == field.span) == 1)
            .foreach(dialog.editField(className, _))
        }
      }
      if isFunction(key) then
        classes.entity(key).flatMap(entity => JavaFunctionEditor.find(current, className, entity.fullCode))
          .fold(functionEditor.clear())(functionEditor.select)
    }
  }

  /** Shows a draft that outgrew the editor of `mode` in the next wider mode, continuing at the same place. */
  private def widen(from: FragmentCodeEditor[ProgrammingStateJavaStructured, ?], mode: Mode, scope: Scope): Unit = {
    // The next editor receives the cursor before the switch mounts it.
    from.printedCursor.foreach(offset => if mode == Mode.Function && scope == Scope.Owner then classEditor.placeCursor(offset)
      else sourceCaret.set(Some(offset)))
    navigation.widen(mode, scope)
  }

  /** The class diagram's section; its header collapses it like the setting does. */
  private def renderDiagram(): Element =
    navTag(aria.label <-- labels(Key.javaNavigation), cls := "java-function-editor__diagram-section",
      structure.section.header(JavaComponentEditor.sectionTitle(labels(Key.classDiagram), labels(Key.classDiagramHint))),
      structure.section.body(
        // A disabled fieldset disables the diagram's buttons while the source has unfinished brackets or comments.
        fieldSet(cls := "java-component-editor__diagram", disabled <-- structureReady.map(!_),
          diagram.getDomElement()),
        child.maybe <-- classDiagram.map(_.editable.classes.isEmpty).distinct.map(empty => Option.when(empty)(
          div(cls := "java-function-editor__empty-diagram",
            strong(child.text <-- labels(Key.javaNoClasses)), span(child.text <-- labels(Key.javaNoClassesHint)))))))

  private def heading(view: Panel, key: Option[UmlEntityKey], texts: Map[Key, String]): String = view match {
    case Panel.Source => texts(Key.javaSourceHeading)
    case Panel.Function => key.flatMap(selected => selected.member.map(member => s"${selected.className}.${member.name}")).getOrElse("")
    case Panel.Class => key.fold("")(selected => s"class ${selected.className}")
    case Panel.Empty => texts(Key.javaSelectionHeading)
  }

  private def renderWorkspace(): Element =
    div(cls := "java-function-editor__workspace",
      div(cls := "java-function-editor__workspace-heading",
        div(h3(cls := "java-function-editor__section-title",
            child.text <-- panel.combineWith(navigation.selection, labels.all).map(heading)),
          p(cls := "java-function-editor__section-hint", child.text <-- labels(Key.javaEditsKept))),
        span(cls := "java-function-editor__sync sr-only", role := "status", aria.live := "polite",
          child.text <-- labels.select(panel)(_.status))),
      div(cls := "java-function-editor__editor-panel",
        child <-- panel.map {
          case Panel.Source => div(cls := "java-function-editor__source", sourceEditor.getDomElement())
          case Panel.Function => functionEditor.getDomElement()
          case Panel.Class => classEditor.getDomElement()
          case Panel.Empty => div(cls := "java-function-editor__editor-placeholder",
            strong(child.text <-- labels(Key.javaChooseEntry)),
            span(child.text <-- labels(Key.javaChooseEntryHint)))
        },
        span(cls <-- structureReady.map(if _ then "java-function-editor__draft-warning java-function-editor__draft-warning--hidden"
            else "java-function-editor__draft-warning"),
          child.text <-- labels(Key.javaDraftWarning))))


  private def modeIcon(mode: Mode): UiIcon = mode match {
    case Mode.Function => UiIcon.Function
    case Mode.Class => UiIcon.Classes
    case Mode.Program => UiIcon.Source
  }

  private def modeLabel(mode: Mode): Key = mode match {
    case Mode.Function => Key.javaModeFunction
    case Mode.Class => Key.javaModeClass
    case Mode.Program => Key.javaModeFull
  }

  /** The mode tabs. */
  override lazy val toolbarControls: Element = div(cls := "eva-editor__controls",
    EvaToolbarControls.segments(labels(Key.javaModes), "tablist", Mode.values.toSeq.map { choice =>
      button(typ := "button", role := "tab", modeIcon(choice).element, span(child.text <-- labels(modeLabel(choice))),
        aria.selected <-- navigation.mode.map(_ == choice),
        disabled <-- structureReady.map(ready => !ready && choice != Mode.Program),
        onClick --> (_ => navigation.switchTo(choice))) }))

  /** Showing or hiding the class diagram. */
  override def configControls: Element =
    structure.setting(labels(Key.classDiagram), labels(Key.javaShowClasses), labels(Key.javaHideClasses))

  /** The editors follow the selection; the selection follows the function edited in Function Mode, and the mode
    * widens to show a draft that holds several declarations.
    */
  private val binders: Seq[Modifier[HtmlElement]] = Seq(
    onMountCallback(ctx => presentation.watch(ctx.owner)),
    navigation.selection --> (_.foreach(open)),
    functionEditor.targetInAnswer --> (_.foreach((function, program) => navigation.follow(function, program))),
    functionEditor.widened.changes.collect { case Some(scope) => scope } --> (widen(functionEditor, Mode.Function, _)),
    classEditor.widened.changes.collect { case Some(scope) => scope } --> (widen(classEditor, Mode.Class, _)),
  ) ++ structure.binders(navigation.selection.changes)

  override def getDomElement(): Element =
    div(
      cls := "java-function-based-editor java-component-editor editor-appearance" +
        (if reference.isDefined then " java-function-based-editor--with-reference" else ""),
      dataAttr("editor-theme") <-- presentation.theme,
      binders,
      renderDiagram(),
      renderWorkspace(),
      reference.fold[Modifier[HtmlElement]](emptyMod) { renderReference =>
        asideTag(cls := "java-function-editor__reference", aria.label <-- labels(Key.javaTaskReference), renderReference())
      },
      dialog.node)
}

object JavaComponentEditor {
  /** A collapsible section's header text: title and hint, styled like the source's heading. */
  private[code] def sectionTitle(title: Signal[String], hint: Signal[String]): Element =
    span(cls := "java-function-editor__section-heading",
      span(cls := "java-function-editor__section-title", child.text <-- title),
      span(cls := "java-function-editor__section-hint", child.text <-- hint))


  private enum Panel(val status: Key) {
    case Function extends Panel(Key.javaViewFunction)
    case Class extends Panel(Key.javaViewClass)
    case Source extends Panel(Key.javaViewSource)
    case Empty extends Panel(Key.javaViewEmpty)
  }

  val forEvaTab: EvaEditorTab = new EvaEditorTab {
    override val language = Java
    override val css = " eva-editor--java"
    override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
      val context = binding.context
      val structured = ProgrammingStateView(binding.answer, inactive = ProgrammingStateJavaStructured(Map.empty)) {
        case value: ProgrammingStateJavaStructured => value
        case value @ ProgrammingStateRaw(Java, _) => value.toJavaStructured
      }(identity)
      new JavaComponentEditor(context.logger, structured, context.labels.java, context.loading,
        appearance = Some(context.appearance), config = binding.fractionalConfig, diagnostics = context.conversionDiagnostics,
        environment = context.environment.programming)
    }
  }
}
