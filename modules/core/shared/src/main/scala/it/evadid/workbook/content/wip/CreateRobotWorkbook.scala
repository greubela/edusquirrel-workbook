package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{English, German, SnapLanguage}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.vm.state.ProgrammingStateSnapStructured
import it.evadid.workbook.abstractions.{ElementId, WorkbookId}
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise}
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.WorldTarget
import it.evadid.workbook.session.user.User
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.display.ContentDisplay

/** The robot workbook: a robot lays bricks and marks in a world of fields, in the order of Robot Karol Online's built-in
  * quests ([[RobotQuests]]): sequences, counting loops, conditional loops. Each quest is its task text and one programming exercise whose
  * answer must turn every start world into its target; its texts are the language map `robotWorkbook`'s. Element IDs
  * follow the quest's ID (`robot-q47`).
  */
case class CreateRobotWorkbook() extends WorkbookFactory {
  import CreateRobotWorkbook.group

  override val workbookId: WorkbookId = WorkbookId("RobotWorkbook")

  override val languages: LanguageConfig =
    LanguageConfig(List(German, English), Some(German), ProgrammingEditorConfig.robot.allowedLanguages, Some(SnapLanguage))

  private val key = LanguageMapContentId.inGroup(group)

  override def createWorkbook: Workbook = workbook(key("workbookTitle"),
    WorkbookSection.titled(ElementId("robot-overview"), key("overviewTitle"), List(ExerciseContainer(ElementId("robot-overview-box"), key("overviewTitle"),
      List(ContentDisplay.text(ElementId("robot-overview-text"), key("overviewText")), ContentDisplay.text(ElementId("robot-credits"), key("credits")))))) +:
      RobotQuests.chapters.map(chapter), User.AndreGreubel)

  private def chapter(chapter: RobotChapter): WorkbookSection =
    WorkbookSection.titled(ElementId(s"robot-${chapter.key}"), key(s"${chapter.key}Title"), chapter.quests.map(quest =>
      ExerciseContainer(ElementId(s"robot-q${quest.id}-box"), key(s"q${quest.id}Title"),
        List(ContentDisplay.text(ElementId(s"robot-q${quest.id}-task"), key(s"q${quest.id}Task")), exercise(quest)))))

  private def exercise(quest: RobotQuest): ProgrammingExercise =
    ProgrammingExercise.recreateRobotWorld(ElementId(s"robot-q${quest.id}"), ProgrammingStateSnapStructured.empty,
      quest.worlds.map((start, target) => start -> WorldTarget.Fixed(target)),
      instructionText = Some(key(s"q${quest.id}Task")))
}

object CreateRobotWorkbook {
  val group = "robotWorkbook"
}
