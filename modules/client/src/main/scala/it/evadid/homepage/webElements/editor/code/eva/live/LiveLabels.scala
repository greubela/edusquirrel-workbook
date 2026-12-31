package it.evadid.homepage.webElements.editor.code.eva.live

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the live mode ([[LiveBench]]); `text` also names what it shares with the class diagram and drawings. */
final case class LiveLabels(text: LanguageMapContentId => Signal[String]) {
  /** The tab beside an editor's modes that shows the live mode. */
  val tab: Signal[String] = text(InteractionEditorLabel.LiveMode("Tab"))
  val classes: Signal[String] = text(InteractionEditorLabel.LiveMode("Classes"))

  /** How to create the first object. */
  val hint: Signal[String] = text(InteractionEditorLabel.LiveMode("Hint"))
  val objects: Signal[String] = text(InteractionEditorLabel.LiveMode("Objects"))
  val noObjects: Signal[String] = text(InteractionEditorLabel.LiveMode("NoObjects"))
  val values: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Variables"))
  val noAttributes: Signal[String] = text(InteractionEditorLabel.LiveMode("NoAttributes"))

  /** The menus' own entries: a new object's caption, showing an object's attributes, removing it, and the heading of
    * methods inherited from a class, whose name fills it in.
    */
  val create: Signal[String] = text(InteractionEditorLabel.LiveMode("Create"))
  val inspect: Signal[String] = text(InteractionEditorLabel.LiveMode("Inspect"))
  val remove: Signal[String] = text(InteractionEditorLabel.LiveMode("Remove"))
  val inherited: Signal[String] = text(InteractionEditorLabel.LiveMode("Inherited"))
  val nothingToCall: Signal[String] = text(InteractionEditorLabel.LiveMode("NothingToCall"))

  /** The dialog's fields: a new object's name and the name a returned value gets, if any. */
  val objectName: Signal[String] = text(InteractionEditorLabel.LiveMode("ObjectName"))
  val resultName: Signal[String] = text(InteractionEditorLabel.LiveMode("ResultName"))
  val line: Signal[String] = text(InteractionEditorLabel.LiveMode("Line"))
  val ok: Signal[String] = text(InteractionEditorLabel.LiveMode("Ok"))
  val cancel: Signal[String] = text(InteractionEditorLabel.Editor("Cancel"))
  val invalidName: Signal[String] = text(InteractionEditorLabel.LiveMode("InvalidName"))

  /** Before the parameters still without a value, whose names fill it in. */
  val missing: Signal[String] = text(InteractionEditorLabel.LiveMode("Missing"))

  val script: Signal[String] = text(InteractionEditorLabel.LiveMode("Script"))
  val emptyScript: Signal[String] = text(InteractionEditorLabel.LiveMode("EmptyScript"))
  val undo: Signal[String] = text(InteractionEditorLabel.LiveMode("Undo"))
  val restart: Signal[String] = text(InteractionEditorLabel.LiveMode("Restart"))
  val running: Signal[String] = text(InteractionEditorLabel.ProgramExecution("Running"))

  /** Before a line that raised an error and is not kept, and its error. */
  val refused: Signal[String] = text(InteractionEditorLabel.LiveMode("Refused"))

  /** Before a line of the script that no longer runs after the answer changed, and its error. */
  val outdated: Signal[String] = text(InteractionEditorLabel.LiveMode("Outdated"))
  val unavailable: Signal[String] = text(InteractionEditorLabel.LiveMode("Unavailable"))
  val close: Signal[String] = text(InteractionEditorLabel.Editor("CloseEnlarged"))
  val output: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Output"))
  val drawing: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Drawing"))
}
