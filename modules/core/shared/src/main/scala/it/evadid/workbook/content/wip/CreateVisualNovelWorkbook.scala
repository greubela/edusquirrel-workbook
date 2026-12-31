package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German}
import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.content.NativeEditionFactory
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookId}
import it.evadid.workbook.elements.display.ColumnPanel
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{HintLabel, StoryLabel}
import it.evadid.workbook.elements.structure.{ExerciseGroup, Workbook}
import it.evadid.workbook.session.user.{User, UserId}

/** DRAFT, not listed in the catalogue and not reachable as a page: the workbook relies on Scratch and its several
  * sprites, which the workbook's own programming editors (Snap included) deliberately do not offer, so its migration
  * waits ([migration inventory](docs/project/digital-workbook-migration.md)).
  *
  * Alina Verworn's workbook "Programmieren lernen mit einer Visual Novel in Scratch"
  * (`resources/workbookpdfs/20250330ArbeitsheftVisualNovel.pdf`), word for word in the language map
  * `visualNovelWorkbook`. Its chapters are sections, followed by the appendix. Learners build their visual novel in
  * Scratch, outside the workbook; the workbook holds the tasks' steps, questions and help cards. The scope of an element
  * ID names the chapter (`s0` … `s9`). What differs from the original:
  * [visual novel workbook](docs/lookandfeel/workbooks/visual-novel.md).
  */
case class CreateVisualNovelWorkbook() extends NativeEditionFactory {
  import CreateVisualNovelWorkbook.*

  override protected def group: String = "visualNovelWorkbook"

  override protected def idPrefix: String = "visualNovel"

  override val workbookId: WorkbookId = WorkbookId("workbookVisualNovel")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  /** A task box: a short title over the task's steps `name`, followed by `elements`. */
  private def task(scope: String, name: String, elements: WorkbookElement*): WorkbookElement =
    box(scope, name, s"${name}Title", (text(scope, name) +: elements)*)

  /** A green note of the original beside or below a task. */
  private def note(scope: String, key: String): WorkbookElement = info(scope, key, "noteTitle", key, HintLabel)

  /** A question ticked in a list of `options`; `expected` names the right ones, where the original has a single
    * clear answer. */
  private def tick(scope: String, key: String, options: Seq[String], expected: Option[Int] = None,
      allowMultiple: Boolean = false): WorkbookElement =
    contentChoice(eid(scope, s"$key-choice"), id(key), options.map(id), allowMultiple, expected.map(List(_)))

  /** To which block category a block belongs. */
  private def category(scope: String, key: String, expected: Int): WorkbookElement =
    tick(scope, key, categories, Some(expected))

  /** The chapter's help cards from the teacher's desk (`<scope>Tip1` …), each a hint opened on demand. They are not
    * the hint cards of an answer ([[answer]]'s `hints`) because their tasks happen in Scratch and have no answer field. */
  private def helpCards(scope: String, count: Int): Seq[WorkbookElement] =
    (1 to count).map(i => instructionCollapsibleHint(eid(scope, s"tip$i-hint"), s"$group/tip${i}Title", s"$group/${scope}Tip$i"))

  override def createWorkbook: Workbook = workbook(group + "/title", List(visualNovel, scratch, drawing, scenes, variables,
    lists, sceneTable, positions, twoCharacters, appendix), User("Alina Verworn", UserId("author-visual-novel-alina-verworn"), ""))

  private def visualNovel = {
    val s = "s0"
    def guide(name: String) = ExerciseGroup(eid(s, s"$name-guide"), List(text(s, s"${name}Image"), text(s, name)))
    section(s,
      text(s, "subtitle"),
      infoOf(s, "guides", "guidesTitle", StoryLabel, ColumnPanel(eid(s, "guides-columns"), List(guide("ada"), guide("margaret"))),
        text(s, "guidesEnd")),
      task(s, "s0Criteria", answer(s, "s0Criteria")))
  }

  private def scratch = {
    val s = "s1"
    section(s,
      task(s, "s1Open", note(s, "s1Language"), text(s, "s1Tutorial"), text(s, "s1TutorialImage")),
      task(s, "s1Explore", (question(s, "s1Categories") ++ List(category(s, "s1Say", 1), category(s, "s1Equals", 6),
        category(s, "s1KeyPressed", 3)) ++ question(s, "s1Motion"))*),
      task(s, "s1Choose", table(s, "s1Choose", None, List("character1", "character2", "character3", "background"),
        List("yourChoice"))))
  }

  private def drawing = {
    val s = "s2"
    section(s, task(s, "s2Draw", (note(s, "s2Paper") +: question(s, "s2Count"))*))
  }

  private def scenes = {
    val s = "s3"
    section(s,
      text(s, "s3Intro"),
      task(s, "s3First", (question(s, "s3Longer") ++ question(s, "s3ThreeScenes"))*),
      task(s, "s3Keys", question(s, "s3Hundred")*))
  }

  private def variables = {
    val s = "s4"
    section(s,
      text(s, "s4Intro"),
      task(s, "s4Scope", question(s, "s4Notice")*),
      task(s, "s4Values", text(s, "s4ValuesScript"),
        tick(s, "s4Contains", List("valueText", "valueNumber", "valueOneAtATime", "valueNeither"), allowMultiple = true)),
      task(s, "s4Change", (text(s, "s4ChangeScript") +: question(s, "s4ChangeBlock"))*),
      task(s, "s4Minus", question(s, "s4MinusDifference")*),
      task(s, "s4Null", question(s, "s4NullNotice")*),
      task(s, "s4Predict", text(s, "s4PredictScript"),
        tick(s, "s4PredictSpace", List("predictSet11", "predictChange1", "predictError", "predictNotRunnable"), Some(1)),
        text(s, "s4Check")))
  }

  private def lists = {
    val s = "s5"
    section(s,
      text(s, "s5Intro"),
      task(s, "s5Create",
        tick(s, "s5Contains", List("listOnlyText", "listOnlyNumbers", "listTextOrNumbers", "listBoth"), Some(3))),
      task(s, "s5Menu", question(s, "s5Options")*),
      task(s, "s5Terms", (question(s, "s5Import") ++ question(s, "s5Export"))*),
      task(s, "s5Item", (text(s, "s5ItemScript") +: text(s, "s5Values") +: question(s, "s5Observe"))*))
  }

  private def sceneTable = {
    val s = "s6"
    section(s,
      text(s, "s6Intro"), text(s, "s6Goal"),
      task(s, "s6Table", text(s, "s6TableExample"), note(s, "s6Csv"), text(s, "s6RowColumnImage"),
        tick(s, "s6Scene", List("column", "row"), Some(1))),
      task(s, "s6Lists", question(s, "s6Marked")*),
      task(s, "s6Script", helpCards(s, 3)*))
  }

  private def positions = {
    val s = "s7"
    section(s,
      text(s, "s7Goal"),
      task(s, "s7Positions", answer(s, "s7Positions")),
      task(s, "s7Columns", question(s, "s7Count")*),
      task(s, "s7Compare", table(s, "s7Compare", None, List("advantages", "disadvantages"), List("onPaper", "inScratch"))),
      task(s, "s7Story", info(s, "tanja", "storyTitle", "s7Tanja", StoryLabel)),
      task(s, "s7Informatics", (term(s, "s7Definition") +: (question(s, "s7Why") ++ question(s, "s7Structuring")))*),
      text(s, "s7Optional"),
      task(s, "s7Complete"))
  }

  private def twoCharacters = {
    val s = "s8"
    section(s,
      text(s, "s8Goal"),
      task(s, "s8Tables", ColumnPanel(eid(s, "s8Tables-examples"), List(text(s, "s8ScenesExample"), text(s, "s8RowsExample")))),
      task(s, "s8Broadcast", (text(s, "s8BroadcastScript") +: question(s, "s8BroadcastUse"))*),
      task(s, "s8Script", helpCards(s, 3)*))
  }

  private def appendix = {
    val s = "s9"
    section(s,
      task(s, "s9Language", (1 to 4).map(i => text(s, s"s9Language$i"))*),
      task(s, "s9Csv", List("s9Csv1", "s9CsvFile", "s9Csv2", "s9CsvSaveAs", "s9Csv3", "s9CsvType", "s9Csv4",
        "s9CsvTypeChosen").map(text(s, _))*))
  }
}

object CreateVisualNovelWorkbook {
  /** Scratch's block categories, in the order of the original's tick boxes. */
  private val categories = List("motion", "looks", "sound", "events", "control", "sensing", "operators", "variables",
    "myBlocks")
}
