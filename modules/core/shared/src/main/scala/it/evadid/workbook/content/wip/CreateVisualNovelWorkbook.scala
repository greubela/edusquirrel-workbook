package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German}
import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookId}
import it.evadid.workbook.elements.display.ColumnPanel
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{HintLabel, StoryLabel}
import it.evadid.workbook.elements.structure.{ExerciseGroup, Workbook}
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.table.AnswerTableInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.elements.display.CollapsibleInstructionElement

/** DRAFT, not listed in the catalogue and not reachable as a page: the workbook relies on Scratch and its several
  * sprites, which the workbook's own programming editors (Snap included) deliberately do not offer, so its migration
  * waits ([migration inventory](docs/project/digital-workbook-migration.md)).
  *
  * Alina Verworn's workbook "Programmieren lernen mit einer Visual Novel in Scratch"
  * (`resources/workbookpdfs/20250330ArbeitsheftVisualNovel.pdf`), word for word in the language map
  * `visualNovelWorkbook`. Its chapters are sections, followed by the appendix. Learners build their visual novel in
  * Scratch, outside the workbook; the workbook holds the tasks' steps, questions and help cards. Element IDs name the
  * chapter (`s0` … `s9`). What differs from the original:
  * [visual novel workbook](docs/lookandfeel/workbooks/visual-novel.md).
  */
case class CreateVisualNovelWorkbook() extends WorkbookFactory {
  import CreateVisualNovelWorkbook.*

  private val group = "visualNovelWorkbook"

  private val key = LanguageMapContentId.inGroup(group)

  override val workbookId: WorkbookId = WorkbookId("workbookVisualNovel")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  /** The help cards of `chapter` from the teacher's desk (`<chapter>Tip1` …), each a hint opened on demand. They are
    * not the hint cards of an answer field because their tasks happen in Scratch and have no answer field. */
  private def helpCards(chapter: String, count: Int): Seq[WorkbookElement] =
    (1 to count).map(i => CollapsibleInstructionElement(ElementId(s"visualNovel-$chapter-tip$i-hint"), LanguageMapContentId(s"$group/tip${i}Title"), LanguageMapContentId(s"$group/${chapter}Tip$i")))

  override def createWorkbook: Workbook = workbook(key("title"), List(visualNovel, scratch, drawing, scenes, variables,
    lists, sceneTable, positions, twoCharacters, appendix), User("Alina Verworn", UserId("author-visual-novel-alina-verworn"), ""))

  private def visualNovel = {
    def guide(name: String) = ExerciseGroup(ElementId(s"visualNovel-s0-$name-guide"), List(ContentDisplay.text(ElementId(s"visualNovel-s0-$name-image"), key(s"${name}Image")), ContentDisplay.text(ElementId(s"visualNovel-s0-$name"), key(name))))
    WorkbookSection.titled(ElementId("visualNovel-s0"), key("s0Title"), List(
      ContentDisplay.text(ElementId("visualNovel-s0-subtitle"), key("subtitle")),
      LabeledWorkbookElement.group(ElementId("visualNovel-s0-guides-box"), key("guidesTitle"), StoryLabel, List(
        ColumnPanel(ElementId("visualNovel-s0-guides-columns"), List(guide("ada"), guide("margaret"))),
        ContentDisplay.text(ElementId("visualNovel-s0-guides-end"), key("guidesEnd")))),
      ExerciseContainer(ElementId("visualNovel-s0-criteria-box"), key("s0CriteriaTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s0-criteria"), key("s0Criteria")),
        TextInteraction(ElementId("visualNovel-s0-criteria-answer"))))))
  }

  private def scratch = {
    WorkbookSection.titled(ElementId("visualNovel-s1"), key("s1Title"), List(
      ExerciseContainer(ElementId("visualNovel-s1-open-box"), key("s1OpenTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s1-open"), key("s1Open")),
        LabeledWorkbookElement.text(ElementId("visualNovel-s1-language-box"), key("noteTitle"), key("s1Language"), HintLabel),
        ContentDisplay.text(ElementId("visualNovel-s1-tutorial"), key("s1Tutorial")),
        ContentDisplay.text(ElementId("visualNovel-s1-tutorial-image"), key("s1TutorialImage")))),
      ExerciseContainer(ElementId("visualNovel-s1-explore-box"), key("s1ExploreTitle"), List(ContentDisplay.text(ElementId("visualNovel-s1-explore"), key("s1Explore"))) ++ (TextInteraction.question(key("s1Categories"), ElementId("visualNovel-s1-categories-answer")) ++ List(WorkbookContentChoiceInteraction.ticked(ElementId("visualNovel-s1-say-choice"), key("s1Say"), categories.map(key), List(key("looks"))), WorkbookContentChoiceInteraction.ticked(ElementId("visualNovel-s1-equals-choice"), key("s1Equals"), categories.map(key), List(key("operators"))),
        WorkbookContentChoiceInteraction.ticked(ElementId("visualNovel-s1-key-pressed-choice"), key("s1KeyPressed"), categories.map(key), List(key("events")))) ++ TextInteraction.question(key("s1Motion"), ElementId("visualNovel-s1-motion-answer")))),
      ExerciseContainer(ElementId("visualNovel-s1-choose-box"), key("s1ChooseTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s1-choose"), key("s1Choose")),
        AnswerTableInteraction.editable(ElementId("visualNovel-s1-choose-table"), key("s1ChooseTitle"), List(key("character1"), key("character2"), key("character3"), key("background")), List(key("yourChoice")))))))
  }

  private def drawing = {
    WorkbookSection.titled(ElementId("visualNovel-s2"), key("s2Title"), List(
      ExerciseContainer(ElementId("visualNovel-s2-draw-box"), key("s2DrawTitle"), List(ContentDisplay.text(ElementId("visualNovel-s2-draw"), key("s2Draw"))) ++ (LabeledWorkbookElement.text(ElementId("visualNovel-s2-paper-box"), key("noteTitle"), key("s2Paper"), HintLabel) +: TextInteraction.question(key("s2Count"), ElementId("visualNovel-s2-count-answer"))))))
  }

  private def scenes = {
    WorkbookSection.titled(ElementId("visualNovel-s3"), key("s3Title"), List(
      ContentDisplay.text(ElementId("visualNovel-s3-intro"), key("s3Intro")),
      ExerciseContainer(ElementId("visualNovel-s3-first-box"), key("s3FirstTitle"), List(ContentDisplay.text(ElementId("visualNovel-s3-first"), key("s3First"))) ++ (TextInteraction.question(key("s3Longer"), ElementId("visualNovel-s3-longer-answer")) ++ TextInteraction.question(key("s3ThreeScenes"), ElementId("visualNovel-s3-three-scenes-answer")))),
      ExerciseContainer(ElementId("visualNovel-s3-keys-box"), key("s3KeysTitle"), List(ContentDisplay.text(ElementId("visualNovel-s3-keys"), key("s3Keys"))) ++ TextInteraction.question(key("s3Hundred"), ElementId("visualNovel-s3-hundred-answer")))))
  }

  private def variables = {
    WorkbookSection.titled(ElementId("visualNovel-s4"), key("s4Title"), List(
      ContentDisplay.text(ElementId("visualNovel-s4-intro"), key("s4Intro")),
      ExerciseContainer(ElementId("visualNovel-s4-scope-box"), key("s4ScopeTitle"), List(ContentDisplay.text(ElementId("visualNovel-s4-scope"), key("s4Scope"))) ++ TextInteraction.question(key("s4Notice"), ElementId("visualNovel-s4-notice-answer"))),
      ExerciseContainer(ElementId("visualNovel-s4-values-box"), key("s4ValuesTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s4-values"), key("s4Values")),
        ContentDisplay.text(ElementId("visualNovel-s4-values-script"), key("s4ValuesScript")),
        WorkbookContentChoiceInteraction.ticked(ElementId("visualNovel-s4-contains-choice"), key("s4Contains"), List(key("valueText"), key("valueNumber"), key("valueOneAtATime"), key("valueNeither")), List(), allowMultiple = true))),
      ExerciseContainer(ElementId("visualNovel-s4-change-box"), key("s4ChangeTitle"), List(ContentDisplay.text(ElementId("visualNovel-s4-change"), key("s4Change"))) ++ (ContentDisplay.text(ElementId("visualNovel-s4-change-script"), key("s4ChangeScript")) +: TextInteraction.question(key("s4ChangeBlock"), ElementId("visualNovel-s4-change-block-answer")))),
      ExerciseContainer(ElementId("visualNovel-s4-minus-box"), key("s4MinusTitle"), List(ContentDisplay.text(ElementId("visualNovel-s4-minus"), key("s4Minus"))) ++ TextInteraction.question(key("s4MinusDifference"), ElementId("visualNovel-s4-minus-difference-answer"))),
      ExerciseContainer(ElementId("visualNovel-s4-null-box"), key("s4NullTitle"), List(ContentDisplay.text(ElementId("visualNovel-s4-null"), key("s4Null"))) ++ TextInteraction.question(key("s4NullNotice"), ElementId("visualNovel-s4-null-notice-answer"))),
      ExerciseContainer(ElementId("visualNovel-s4-predict-box"), key("s4PredictTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s4-predict"), key("s4Predict")),
        ContentDisplay.text(ElementId("visualNovel-s4-predict-script"), key("s4PredictScript")),
        WorkbookContentChoiceInteraction.ticked(ElementId("visualNovel-s4-predict-space-choice"), key("s4PredictSpace"), List(key("predictSet11"), key("predictChange1"), key("predictError"), key("predictNotRunnable")), List(key("predictChange1"))),
        ContentDisplay.text(ElementId("visualNovel-s4-check"), key("s4Check"))))))
  }

  private def lists = {
    WorkbookSection.titled(ElementId("visualNovel-s5"), key("s5Title"), List(
      ContentDisplay.text(ElementId("visualNovel-s5-intro"), key("s5Intro")),
      ExerciseContainer(ElementId("visualNovel-s5-create-box"), key("s5CreateTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s5-create"), key("s5Create")),
        WorkbookContentChoiceInteraction.ticked(ElementId("visualNovel-s5-contains-choice"), key("s5Contains"), List(key("listOnlyText"), key("listOnlyNumbers"), key("listTextOrNumbers"), key("listBoth")), List(key("listBoth"))))),
      ExerciseContainer(ElementId("visualNovel-s5-menu-box"), key("s5MenuTitle"), List(ContentDisplay.text(ElementId("visualNovel-s5-menu"), key("s5Menu"))) ++ TextInteraction.question(key("s5Options"), ElementId("visualNovel-s5-options-answer"))),
      ExerciseContainer(ElementId("visualNovel-s5-terms-box"), key("s5TermsTitle"), List(ContentDisplay.text(ElementId("visualNovel-s5-terms"), key("s5Terms"))) ++ (TextInteraction.question(key("s5Import"), ElementId("visualNovel-s5-import-answer")) ++ TextInteraction.question(key("s5Export"), ElementId("visualNovel-s5-export-answer")))),
      ExerciseContainer(ElementId("visualNovel-s5-item-box"), key("s5ItemTitle"), List(ContentDisplay.text(ElementId("visualNovel-s5-item"), key("s5Item"))) ++ (ContentDisplay.text(ElementId("visualNovel-s5-item-script"), key("s5ItemScript")) +: ContentDisplay.text(ElementId("visualNovel-s5-values"), key("s5Values")) +: TextInteraction.question(key("s5Observe"), ElementId("visualNovel-s5-observe-answer"))))))
  }

  private def sceneTable = {
    WorkbookSection.titled(ElementId("visualNovel-s6"), key("s6Title"), List(
      ContentDisplay.text(ElementId("visualNovel-s6-intro"), key("s6Intro")),
      ContentDisplay.text(ElementId("visualNovel-s6-goal"), key("s6Goal")),
      ExerciseContainer(ElementId("visualNovel-s6-table-box"), key("s6TableTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s6-table"), key("s6Table")),
        ContentDisplay.text(ElementId("visualNovel-s6-table-example"), key("s6TableExample")),
        LabeledWorkbookElement.text(ElementId("visualNovel-s6-csv-box"), key("noteTitle"), key("s6Csv"), HintLabel),
        ContentDisplay.text(ElementId("visualNovel-s6-row-column-image"), key("s6RowColumnImage")),
        WorkbookContentChoiceInteraction.ticked(ElementId("visualNovel-s6-scene-choice"), key("s6Scene"), List(key("column"), key("row")), List(key("row"))))),
      ExerciseContainer(ElementId("visualNovel-s6-lists-box"), key("s6ListsTitle"), List(ContentDisplay.text(ElementId("visualNovel-s6-lists"), key("s6Lists"))) ++ TextInteraction.question(key("s6Marked"), ElementId("visualNovel-s6-marked-answer"))),
      ExerciseContainer(ElementId("visualNovel-s6-script-box"), key("s6ScriptTitle"), List(ContentDisplay.text(ElementId("visualNovel-s6-script"), key("s6Script"))) ++ helpCards("s6", 3))))
  }

  private def positions = {
    WorkbookSection.titled(ElementId("visualNovel-s7"), key("s7Title"), List(
      ContentDisplay.text(ElementId("visualNovel-s7-goal"), key("s7Goal")),
      ExerciseContainer(ElementId("visualNovel-s7-positions-box"), key("s7PositionsTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s7-positions"), key("s7Positions")),
        TextInteraction(ElementId("visualNovel-s7-positions-answer")))),
      ExerciseContainer(ElementId("visualNovel-s7-columns-box"), key("s7ColumnsTitle"), List(ContentDisplay.text(ElementId("visualNovel-s7-columns"), key("s7Columns"))) ++ TextInteraction.question(key("s7Count"), ElementId("visualNovel-s7-count-answer"))),
      ExerciseContainer(ElementId("visualNovel-s7-compare-box"), key("s7CompareTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s7-compare"), key("s7Compare")),
        AnswerTableInteraction.editable(ElementId("visualNovel-s7-compare-table"), key("s7CompareTitle"), List(key("advantages"), key("disadvantages")), List(key("onPaper"), key("inScratch"))))),
      ExerciseContainer(ElementId("visualNovel-s7-story-box"), key("s7StoryTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s7-story"), key("s7Story")),
        LabeledWorkbookElement.text(ElementId("visualNovel-s7-tanja-box"), key("storyTitle"), key("s7Tanja"), StoryLabel))),
      ExerciseContainer(ElementId("visualNovel-s7-informatics-box"), key("s7InformaticsTitle"), List(ContentDisplay.text(ElementId("visualNovel-s7-informatics"), key("s7Informatics"))) ++ (LabeledWorkbookElement.term(ElementId("visualNovel-s7-definition-box"), key("s7Definition")) +: (TextInteraction.question(key("s7Why"), ElementId("visualNovel-s7-why-answer")) ++ TextInteraction.question(key("s7Structuring"), ElementId("visualNovel-s7-structuring-answer"))))),
      ContentDisplay.text(ElementId("visualNovel-s7-optional"), key("s7Optional")),
      ExerciseContainer(ElementId("visualNovel-s7-complete-box"), key("s7CompleteTitle"), List(ContentDisplay.text(ElementId("visualNovel-s7-complete"), key("s7Complete"))))))
  }

  private def twoCharacters = {
    WorkbookSection.titled(ElementId("visualNovel-s8"), key("s8Title"), List(
      ContentDisplay.text(ElementId("visualNovel-s8-goal"), key("s8Goal")),
      ExerciseContainer(ElementId("visualNovel-s8-tables-box"), key("s8TablesTitle"), List(
        ContentDisplay.text(ElementId("visualNovel-s8-tables"), key("s8Tables")),
        ColumnPanel(ElementId("visualNovel-s8-tables-examples"), List(ContentDisplay.text(ElementId("visualNovel-s8-scenes-example"), key("s8ScenesExample")), ContentDisplay.text(ElementId("visualNovel-s8-rows-example"), key("s8RowsExample")))))),
      ExerciseContainer(ElementId("visualNovel-s8-broadcast-box"), key("s8BroadcastTitle"), List(ContentDisplay.text(ElementId("visualNovel-s8-broadcast"), key("s8Broadcast"))) ++ (ContentDisplay.text(ElementId("visualNovel-s8-broadcast-script"), key("s8BroadcastScript")) +: TextInteraction.question(key("s8BroadcastUse"), ElementId("visualNovel-s8-broadcast-use-answer")))),
      ExerciseContainer(ElementId("visualNovel-s8-script-box"), key("s8ScriptTitle"), List(ContentDisplay.text(ElementId("visualNovel-s8-script"), key("s8Script"))) ++ helpCards("s8", 3))))
  }

  private def appendix = {
    WorkbookSection.titled(ElementId("visualNovel-s9"), key("s9Title"), List(
      ExerciseContainer(ElementId("visualNovel-s9-language-box"), key("s9LanguageTitle"), List(ContentDisplay.text(ElementId("visualNovel-s9-language"), key("s9Language"))) ++ (1 to 4).map(i => ContentDisplay.text(ElementId(s"visualNovel-s9-language$i"), key(s"s9Language$i")))),
      ExerciseContainer(ElementId("visualNovel-s9-csv-box"), key("s9CsvTitle"), List(ContentDisplay.text(ElementId("visualNovel-s9-csv"), key("s9Csv"))) ++ List(ContentDisplay.text(ElementId("visualNovel-s9-csv1"), key("s9Csv1")), ContentDisplay.text(ElementId("visualNovel-s9-csv-file"), key("s9CsvFile")), ContentDisplay.text(ElementId("visualNovel-s9-csv2"), key("s9Csv2")), ContentDisplay.text(ElementId("visualNovel-s9-csv-save-as"), key("s9CsvSaveAs")), ContentDisplay.text(ElementId("visualNovel-s9-csv3"), key("s9Csv3")), ContentDisplay.text(ElementId("visualNovel-s9-csv-type"), key("s9CsvType")), ContentDisplay.text(ElementId("visualNovel-s9-csv4"), key("s9Csv4")), ContentDisplay.text(ElementId("visualNovel-s9-csv-type-chosen"), key("s9CsvTypeChosen"))))))
  }
}

object CreateVisualNovelWorkbook {
  /** Scratch's block categories, in the order of the original's tick boxes. */
  private val categories = List("motion", "looks", "sound", "events", "control", "sensing", "operators", "variables",
    "myBlocks")
}
