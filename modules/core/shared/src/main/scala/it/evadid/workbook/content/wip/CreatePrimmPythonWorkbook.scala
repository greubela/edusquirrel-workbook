package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German, Python}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.elements.{ContentView, ProgramSource, WorkbookContent}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookElement}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.TodoLabel
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders}
import it.evadid.vm.state.ProgrammingState

/** The PRIMM Python course by Maximilian Droste (Git submodule `resources/programs/20260223MaxDrostePrimm`), one section
  * per worksheet. [[PrimmPythonCourse]] and the language map `primmPythonWorkbook` are generated from the worksheets by
  * `tools/dev/import-primm-worksheets.mjs`; see [the migration notes](docs/project/digital-workbook-migration.md).
  *
  * Everything stands in a box: a worksheet shows its introduction, its program with explanations of its parts, then
  * its tasks in PRIMM order. Running code happens in the embedded editor, starting from the worksheet's program;
  * programming tasks offer the editor's AI hints. Beside the program, the line shows the turtle drawing on turtle
  * worksheets and the console on the others. Max's staged hints of a text or choice task are its hint cards, shown one
  * after another. What the platform does not offer yet (the per-task survey, input) is marked by ToDo elements. Element
  * IDs follow the worksheet stem and the task and subtask positions (`primm-turtleFor-t2-s1`).
  */
case class CreatePrimmPythonWorkbook() extends WorkbookFactory {

  import CreatePrimmPythonWorkbook.*

  override val workbookId: WorkbookId = WorkbookId("PrimmPythonWorkbook")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German), EditorConfig.allowedLanguages, Some(Python))

  private def key(name: String): String = s"$group/$name"

  private def lm(name: String): LanguageMapContentId = LanguageMapContentId(key(name))

  /** Texts and hints are named `primm-<key>` after the language-map key of their text, which already names the sheet,
    * task and subtask they belong to. */
  private def text(name: String): WorkbookElement = contentDisplay(ElementId("primm-" + nameFromKey(name)), key(name))

  private def collapsible(title: String, body: String): WorkbookElement =
    instructionCollapsibleHint(ElementId("primm-" + nameFromKey(body)), key(title), key(body))

  /** A note to the authors; the same note may recur, so it is named after the sheet or subtask `scope` it stands in. */
  private def todo(scope: String, body: String): WorkbookElement =
    labeledInstruction(ElementId(s"primm-${nameFromKey(scope)}-${nameFromKey(body)}"), key("todoTitle"), key(body), TodoLabel)

  override def createWorkbook: Workbook = workbook(key("workbookTitle"),
    section(ElementId("primm-overview"), key("overviewSection"),
      List(container(ElementId("primm-overview-box"), key("overviewSection"), List(text("overviewText"), text("credits"))))) +:
      PrimmPythonCourse.sheets.map(sheetSection), User.Anonymous)

  private def sheetSection(sheet: PrimmSheet): WorkbookSection = {
    val stem = sheet.stem
    val introduction = container(ElementId(s"primm-${nameFromKey(stem)}-introduction-box"), key("introductionTitle"), List(
      text(s"${stem}Description"),
      contentDisplay(ElementId(s"primm-$stem-image"), key(s"${stem}Image")), todo(stem, "todoSurvey")))
    val program = container(ElementId(s"primm-${nameFromKey(stem)}-program-box"), key("programTitle"), text(s"${stem}Program") :: sheet.notes.map(text).toList :::
      List.tabulate(sheet.helpers)(index => collapsible(s"${stem}Helper${index}Title", s"${stem}Helper${index}Text")))
    val tasks = sheet.tasks.zipWithIndex.map((task, index) => taskContainer(sheet, task, index))
    section(ElementId(s"primm-$stem"), key(s"${stem}Title"), introduction +: program +: tasks)
  }

  private def taskContainer(sheet: PrimmSheet, task: PrimmTask, taskIndex: Int): WorkbookElement = {
    val t = s"${sheet.stem}T$taskIndex"
    val lead = Option.when(task.description)(text(s"${t}Description")).toList ++
      List.tabulate(task.helpers)(index => collapsible(s"${t}Helper${index}Title", s"${t}Helper${index}Text"))
    container(ElementId("primm-" + nameFromKey(t)), key(s"${t}Title"), lead ++ task.subtasks.zipWithIndex.flatMap((subtask, index) =>
      subtaskElements(sheet, s"primm-${sheet.stem}-t$taskIndex-s$index", s"${t}S$index", subtask)))
  }

  private def subtaskElements(sheet: PrimmSheet, id: String, s: String, subtask: PrimmSubtask): List[WorkbookElement] = {
    val task = lm(s"${s}Task")
    val hints = Option.when(subtask.phrasing)(lm(s"${s}Phrasing")).toList ++ List.tabulate(subtask.hints)(index => lm(s"${s}Hint$index"))
    // The task's picture, below its text, or above the choice that shows the text as its question.
    val image = Option.when(subtask.image)(text(s"${s}Image")).toList
    val taskText = text(s"${s}Task") :: image
    val answer: List[WorkbookElement] = subtask.answer match {
      case PrimmAnswer.Instruction(runsProgram) => taskText ++ Option.when(runsProgram)(editor(sheet, id, sheet.program, None))
      case PrimmAnswer.Text => taskText :+ TextInteraction(ElementId(id), hintCards = hints)
      case PrimmAnswer.Checked(accepted, explained) =>
        taskText :+ TextInteraction(ElementId(id), Some(TextCheck(AcceptedAnswer.spellings(accepted*), Option.when(explained)(lm(s"${s}Explanation")))),
          hintCards = hints)
      case PrimmAnswer.Choice(options, correct, explained) =>
        image :+ contentChoice(ElementId(id), task, List.tabulate(options)(index => lm(s"${s}Option$index")), expected = Some(correct),
          explanations = explained.map(index => index -> lm(s"${s}Explanation$index")).toMap, hintCards = hints)
      case PrimmAnswer.Code(start) => taskText :+ editor(sheet, id, start, Some(task))
    }
    answer ++ subtask.todos.map(todo(s, _))
  }

  /** The embedded editor, starting from `start`; a task with an instruction offers the editor's AI hints for it, and its
    * checks, where it has any ([[PrimmPythonGraders]]). */
  private def editor(sheet: PrimmSheet, id: String, start: String, task: Option[LanguageMapContentId]): ProgrammingExercise = {
    val checks = PrimmPythonGraders.forTask(id)
    ProgrammingExercise(ElementId(id), program(start), EditorConfig, ProgrammingGraders(checks.fold(Nil)(_.tests), hintTask = task,
      sampleSolution = checks.flatMap(_.sampleSolution)), task, previews = sheet.preview)
  }
}

object CreatePrimmPythonWorkbook {
  val group = "primmPythonWorkbook"

  /** Python only for now; the programs are language states, so further editor languages need no new content. */
  val EditorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig.allLibraries.copy(allowedLanguages = Seq(Python))

  /** `code` as a program of the course's editors, with the libraries they offer. */
  def program(code: String): ProgrammingState =
    ProgrammingState.fromRaw(code, Python).updateDependencies(_ ++ EditorConfig.allowedDependencies.toSet)

  /** `notes` are keys of texts shown below the program (where it differs from the original). */
  case class PrimmSheet(stem: String, program: String, helpers: Int, notes: Seq[String], tasks: Seq[PrimmTask]) {
    /** What the sheet's editors show beside the program: the drawing of a turtle program, else what it prints. */
    def preview: ExercisePreviews = if program.contains("from turtle import") then ExercisePreviews.FromGraders
    else ExercisePreviews.Listed(Seq(DerivedContent(WorkbookContent(InteractionEditorLabel.ProgramExecution("Console")),
      ContentView.Console(ProgramSource.OwnAnswer))), Nil)
  }

  case class PrimmTask(description: Boolean, helpers: Int, subtasks: Seq[PrimmSubtask])

  /** `phrasing` adds Max's sentence starters (`<key>Phrasing`) and `hints` is the number of his staged hints
    * (`<key>Hint<index>`), all shown as hint cards, the sentence starters first; `todos` are keys of what the subtask
    * lacks compared with the original (input); `image` shows the task's picture (`<key>Image`) below its text.
    */
  case class PrimmSubtask(answer: PrimmAnswer, phrasing: Boolean, hints: Int, todos: Seq[String], image: Boolean = false)

  enum PrimmAnswer {
    /** Text only; the editor follows where it asks to run code. */
    case Instruction(runsProgram: Boolean)
    case Text
    /** A short answer checked against the accepted spellings, with the explanation `<key>Explanation` if `explained`. */
    case Checked(accepted: Seq[String], explained: Boolean)
    /** One correct option among `options`; `explained` options have an explanation `<key>Explanation<index>`. */
    case Choice(options: Int, correct: Seq[Int], explained: Set[Int])
    /** A programming task in the editor, starting from `start`. */
    case Code(start: String)
  }
}
