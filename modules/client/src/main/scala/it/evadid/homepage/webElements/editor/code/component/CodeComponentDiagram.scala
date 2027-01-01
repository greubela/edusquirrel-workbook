package it.evadid.homepage.webElements.editor.code.component

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.component.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.component.CodeComponentNavigation.isFunction
import it.evadid.workbook.session.user.UmlDisplayConfig
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.editing.commits.CodeComponentEditorState

/** UML Mode's class diagram of a [[CodeComponentEditor]] ([[UmlStructureSelector]]): every module's classes and module
  * code as `state` shows them, drafts included, with the «library» boxes of the answer's own dependencies (also while
  * the program does not read) and of what else it uses, whose unused commands the
  * user opens per library, and the analysis's «unknown» ones; the notes and information of `marking`, the main
  * methods' green flags (`mainFlags`) and the buttons resetting functions to the exercise's template (`resets`). It
  * highlights `highlighted` and reports choices to `choose`.
  *
  * With the configured structure buttons (`umlConfig`), each class offers the `structure` dialogs' buttons, acting on
  * its module once its drafts are committed (`focusOn`), and the selected function's; adding a class is offered with
  * them and always while there is nothing else to start from. While the sources have unfinished brackets or comments
  * (`structureReady`), entries and buttons wait.
  */
final class CodeComponentDiagram(
    state: Signal[CodeComponentEditorState],
    language: ProgrammingLanguage,
    labels: CodeComponentLabels,
    highlighted: Signal[Option[UmlEntityKey]],
    choose: Observer[UmlEntityKey],
    structure: CodeComponentLanguage.Structure,
    focusOn: UmlClass => Unit,
    structureReady: Signal[Boolean],
    umlConfig: Signal[UmlDisplayConfig],

    /** The libraries whose unused commands show too ([[UmlDisplayConfig.showUnusedDetails]]). */
    unusedDetails: Var[Set[BeDependency]],
    marking: UncommittedMarks,
    analysis: CodeComponentAnalysis,
    mainFlags: Option[UmlStructureSelector.MainFlags],
    resets: UmlStructureSelector.Resets,

    /** Functions the exercise locks ([[it.evadid.workbook.interactions.programming.AllowedChanges]]): no action changes them. */
    locked: UmlEntityKey => Boolean = _ => false) {
  private val model = state.map(_.diagram)
  private lazy val allLibraries = ProgrammingStateConverter.libraryUmlDiagram(language, KnownDependencies.all.toSet)

  /** The «library» boxes of the answer's own dependencies and of the other libraries it uses. */
  private val libraryClasses = state.map(_.availableDependencies).distinct.combineWith(analysis.usedFunctions).map(allLibraries.ofProgram(_, _))
  private val structureButtonsShown = umlConfig.map(_.showStructureButtons).distinct

  /** Whether the program has no class or module code to choose, which only adding a class changes. */
  private val noClasses: Signal[Boolean] = model.map(_.editable.classes.isEmpty).distinct

  /** The structure buttons of `umlClass`, acting on its module (its drafts committed first). */
  private def acting(umlClass: UmlClass, actions: Seq[CodeComponentLanguage.Action]): Seq[CodeComponentLanguage.Action] =
    actions.map(action => action.copy(run = () => {
      focusOn(umlClass);
      action.run()
    }))

  /** A class diagram button changing the structure, which waits while the source has unfinished brackets or comments. */
  private def structureButton(action: CodeComponentLanguage.Action, modifiers: Modifier[HtmlElement]*): Element =
    button(typ := "button", cls := "structure-editor__button", child.text <-- action.label, onClick --> (_ => action.run()),
      disabled <-- structureReady.map(!_), modifiers)

  /** The buttons under `umlClass`: its selected function's, then those adding members. */
  private def classFooter(umlClass: UmlClass): Modifier[HtmlElement] = div(
    children <-- highlighted.map(_.filter(key => key.className == umlClass.name && isFunction(key) && !locked(key))).combineWith(structureButtonsShown)
      .map((selected, shown) => if shown then acting(umlClass, selected.toSeq.flatMap(structure.functionActions(umlClass, _))).map(structureButton(_)) else Nil),
    children <-- structureButtonsShown.map(shown => if shown then acting(umlClass, structure.addMembers(umlClass)).map(structureButton(_)) else Nil))

  private val selector = UmlStructureSelector(model.combineWith(libraryClasses).map(_.including(_)), highlighted, choose,
    classFooter = classFooter,
    trailing = child.maybe <-- structureButtonsShown.combineWith(noClasses).map((shown, empty) =>
      structure.addClass.filter(_ => shown || empty).map(structureButton(_, cls := "uml-add-class"))),
    showPrivateMembers = umlConfig.map(_.shouldShowPrivateMembers),
    labels = labels.uml,
    notes = marking.diagramNotes,
    information = marking.diagramInformation,
    unknown = analysis.unknownClasses,
    editable = structureReady,
    mainFlags = mainFlags,
    resets = Some(resets),
    unused = Some(UmlStructureSelector.Unused(analysis.usedFunctions, unusedDetails)))

  /** UML Mode's class diagram, its classes side by side; choosing an entry opens it in Class Mode. */
  def element: Element =
    navTag(aria.label <-- labels.navigation, cls := "class-diagram",
      p(cls := "structure-editor__section-hint", child.text <-- labels(Key.ClassDiagramHint)),
      // While the source has unfinished brackets or comments, the diagram's entries and buttons wait (`editable`); its
      // green flags follow Run (`runState`), whether what running commits first can run.
      fieldSet(cls := "java-component-editor__diagram", selector.getDomElement()),
      child.maybe <-- noClasses.map(empty => Option.when(empty)(
        div(cls := "structure-editor__empty-diagram",
          strong(child.text <-- labels(Key.NoClasses)), span(child.text <-- labels(Key.NoClassesHint))))))
}
