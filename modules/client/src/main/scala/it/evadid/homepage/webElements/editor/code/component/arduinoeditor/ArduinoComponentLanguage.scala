package it.evadid.homepage.webElements.editor.code.component.arduinoeditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ArduinoC
import it.evadid.homepage.webElements.editor.code.component.{CodeComponentEvaTab, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation, OwnerSources}
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorTab
import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.uml.{UmlClass, UmlEntityKey}
import it.evadid.workbook.session.user.FractionalEditorMode as Mode

/** Arduino C in a [[it.evadid.homepage.webElements.editor.code.component.CodeComponentEditor]]: the sketch as module
  * code, its structs and functions in the class diagram, without structure dialogs (decision S-E1): functions and
  * structs are added as text.
  */
final class ArduinoComponentLanguage(componentLabels: CodeComponentLabels) extends CodeComponentLanguage {

  import ArduinoComponentLanguage.sketch

  override def sources: OwnerSources = OwnerSources.arduino

  override def labels: CodeComponentLabels = componentLabels

  override def css: String = "arduino-component-editor"

  override def heading(key: UmlEntityKey, moduleCode: Boolean): String = if moduleCode then "sketch" else s"struct ${key.className}"

  /** The sketch at its `setup()`, which a run starts with; the whole sketch without one. */
  override def entryPoint(shown: CodeComponentEditorState): CodeComponentNavigation.Position =
    shown.diagram.classes.find(_.key == sketch).flatMap(_.functions.find(_.name == "setup"))
      .fold(CodeComponentNavigation.Position(Mode.Class, Some(sketch)))(found => CodeComponentNavigation.Position(Mode.Class, Some(found.key)))

  override def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean], addModule: (String, String) => Boolean): CodeComponentLanguage.Structure =
    new CodeComponentLanguage.Structure {
      override def dialog: Modifier[HtmlElement] = emptyMod

      override def addClass: Option[CodeComponentLanguage.Action] = None

      override def addMembers(umlClass: UmlClass): Seq[CodeComponentLanguage.Action] = Nil
    }
}

object ArduinoComponentLanguage {
  /** The sketch's diagram entry, its module code. */
  private val sketch = UmlEntityKey(PythonMethodEditing.module.spelling(), None)

  val forEvaTab: EvaEditorTab = CodeComponentEvaTab(ArduinoC, "", context => ArduinoComponentLanguage(context.labels.arduino))
}
