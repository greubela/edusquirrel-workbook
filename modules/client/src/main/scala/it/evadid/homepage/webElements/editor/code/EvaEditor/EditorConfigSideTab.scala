package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.user.ProgramRunner
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.HtmlAppElement

/** Eva's settings beside the editor: how programs run (`runner`, where the exercise offers several ways), then those
  * of the selected language editor ([[EvaConfigControls]]), such as the class diagram's private members, as radio
  * buttons. The Snap editor has none of its own: it shows what editing the program needs.
  */
final class EditorConfigSideTab(selectedEditor: Signal[Option[HtmlAppElement]], labels: EvaEditorLabels,
    runner: Option[Var[ProgramRunner]] = None) extends EvaSideTab {
  override val tabKey: String = EditorConfigSideTab.key

  override def caption(context: Any): Signal[String] = labels.configTab

  override def icon: UiIcon = UiIcon.Settings

  private def runnerChoice(value: Var[ProgramRunner]): Element = EvaConfigControls.choice("runner", labels.execution.runner,
    value.signal, Seq(ProgramRunner.Static -> labels.execution.runnerStatic, ProgramRunner.Pyodide -> labels.execution.runnerPyodide), value.set)

  /** The form groups each setting's radio buttons by their name, apart from those of other forms on the page. */
  override protected def body: Modifier[HtmlElement] = form(cls := "eva-settings", onSubmit.preventDefault --> (_ => ()),
    runner.map(runnerChoice),
    child <-- selectedEditor.map {
      case Some(editor: EvaConfigControls) => editor.configControls
      case _ => if runner.isDefined then emptyNode else p(child.text <-- labels.noSettings)
    })
}

object EditorConfigSideTab {
  val key: String = "eva-config"
}
