package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German, Python}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, NumberMode}
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookElement}
import it.evadid.workbook.elements.{ContentView, ProgramSource, WorkbookContent}
import it.evadid.workbook.interactions.ItemFeedback
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentItem}
import it.evadid.workbook.elements.display.ColumnPanel
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.{NumberInteraction, TextInteraction}
import it.evadid.workbook.interactions.basic.TextInteraction.{ContentForLlmInteraction, LlmHelp, TextCheck}
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.vm.types.StringLiteral
import it.evadid.workbook.abstractions.grading.GradingImportance.REQUIRED_TEST
import it.evadid.workbook.interactions.programming.ProgrammingTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, ProgramStructureRequirement, RecreateShapeGrader, ShapeComparison, ShapeTarget}
import it.evadid.workbook.interactions.table.{AnswerTableInteraction, EditableTableCell}
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.display.{ContentDisplay, LabeledWorkbookElement}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{HintLabel, TermLabel}
import it.evadid.workbook.elements.display.CollapsibleInstructionElement

/** The PRIMM worksheets by Maximilian Droste, one workbook per [[PrimmEdition]] and one section per worksheet:
  * [[PrimmPythonCourse]] and [[PrimmPythonExamples]] hold their structure and each edition's language map its texts, all maintained
  * here; see [the migration notes](docs/project/digital-workbook-migration.md).
  *
  * Everything stands in an exercise container, which gives the worksheet its structure: its introduction, its program
  * (in two columns with softer titles of their own, the program text and the explanations of its parts), then its tasks
  * in PRIMM order. Running code happens in the embedded editor, starting
  * from the worksheet's program; programming tasks offer the editor's AI hints. Beside the program, the line shows the
  * turtle drawing on turtle worksheets and the console on the others. Max's staged hints of a text or choice task are
  * its hint cards, shown one after another. Element IDs follow the worksheet stem and the task and subtask positions
  * (`primm-turtleFor-t2-s1`).
  */
case class CreatePrimmPythonWorkbook(edition: PrimmEdition) extends WorkbookFactory {

  import CreatePrimmPythonWorkbook.*

  override val workbookId: WorkbookId = edition.workbookId

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German), ProgrammingEditorConfig.python.allowedLanguages, Some(Python))

  override def preloadsTurtle: Boolean = edition.preloadsTurtle

  private val key = LanguageMapContentId.inGroup(edition.group)


  /** Texts and hints are named `primm-<key>` after the language-map key of their text, which already names the sheet,
    * task and subtask they belong to. */
  private def text(name: String): WorkbookElement = ContentDisplay.text(ElementId("primm-" + nameFromKey(name)), key(name))

  private def collapsible(title: String, body: String): WorkbookElement =
    CollapsibleInstructionElement(ElementId("primm-" + nameFromKey(body)), key(title), key(body))

  override def createWorkbook: Workbook = workbook(key("workbookTitle"),
    WorkbookSection.titled(ElementId("primm-overview"), key("overviewSection"),
      List(ExerciseContainer(ElementId("primm-overview-box"), key("overviewSection"), List(text("overviewText"))))) +:
      edition.sheets.map(sheetSection), User("Maximilian Droste", UserId("author-primm-python-maximilian-droste"), ""))

  private def sheetSection(sheet: PrimmSheet): WorkbookSection = {
    val stem = sheet.stem
    val introduction = ExerciseContainer(ElementId(s"primm-${nameFromKey(stem)}-introduction-box"), key("introductionTitle"), List(
      text(s"${stem}Description"),
      ContentDisplay.text(ElementId(s"primm-$stem-image"), key(s"${stem}Image"))))
    val p = s"primm-${nameFromKey(stem)}-program"
    val columns = ColumnPanel(ElementId(s"$p-columns"), Seq(
      LabeledWorkbookElement.group(ElementId(s"$p-text-box"), key("programTextTitle"), TermLabel, List(text(s"${stem}Program"))),
      LabeledWorkbookElement.group(ElementId(s"$p-helpers-box"), key("codeHelpersTitle"), HintLabel,
        List.tabulate(sheet.helpers)(index => collapsible(s"${stem}Helper${index}Title", s"${stem}Helper${index}Text")))))
    val program = ExerciseContainer(ElementId(s"$p-box"), key("programTitle"),
      Option.when(sheet.programIntro)(text(s"${stem}ProgramIntro")).toList :+ columns)
    // One instance for all stages of a program, which share its answer.
    val shared = sheet.stages.map((program, stages) => program -> editor(sheet, s"primm-$stem-${program.name}", program.start, None,
      stages.flatMap(_.checks), Nil, program.lines))
    val tasks = sheet.tasks.zipWithIndex.map((task, index) => taskContainer(sheet, shared, task, index))
    WorkbookSection.titled(ElementId(s"primm-$stem"), key(s"${stem}Title"), introduction +: program +: tasks)
  }

  private def taskContainer(sheet: PrimmSheet, shared: Map[PrimmProgram, ProgrammingExercise], task: PrimmTask, taskIndex: Int): WorkbookElement = {
    val t = s"${sheet.stem}T$taskIndex"
    val lead = Option.when(task.description)(text(s"${t}Description")).toList ++
      List.tabulate(task.helpers)(index => collapsible(s"${t}Helper${index}Title", s"${t}Helper${index}Text"))
    ExerciseContainer(ElementId("primm-" + nameFromKey(t)), key(s"${t}Title"), lead ++ task.subtasks.zipWithIndex.flatMap((subtask, index) =>
      subtaskElements(sheet, shared, s"primm-${sheet.stem}-t$taskIndex-s$index", s"${t}S$index", subtask)))
  }

  private def subtaskElements(sheet: PrimmSheet, shared: Map[PrimmProgram, ProgrammingExercise], id: String, s: String, subtask: PrimmSubtask): List[WorkbookElement] = {
    val task = key(s"${s}Task")
    val hints = Option.when(subtask.phrasing)(key(s"${s}Phrasing")).toList ++ List.tabulate(subtask.hints)(index => key(s"${s}Hint$index")) ++
      subtask.sharedHints.map(key)
    // The task's picture, below its text, or above the choice that shows the text as its question.
    val image = Option.when(subtask.image)(text(s"${s}Image")).toList
    val subject: ProgramSource.Fixed = new ProgramSource.Fixed(program(subtask.changed.getOrElse(sheet.program)), ModuleInputs(lines = sheet.lines.toVector))
    // A changed program stands before the text that asks about it; an editor shows it itself.
    val changed = Option.when(subtask.changed.nonEmpty && subtask.answer != PrimmAnswer.Run)(ContentDisplay(ElementId(s"$id-program"),
      WorkbookContent.DerivedContent(WorkbookContent(InteractionEditorLabel.PredictRun("Program")), ContentView.Program(subject)))).toList
    val taskText = changed ++ (text(s"${s}Task") :: image)
    subtask.answer match {
      case PrimmAnswer.Run => taskText :+ editor(sheet, id, subtask.changed.getOrElse(sheet.program), None, Nil, Nil, sheet.lines)
      case PrimmAnswer.PredictedRun(drawings) =>
        val run = ElementId(s"$id-run")
        taskText :+ (if drawings.isEmpty then PredictRunInteraction.withTextPrediction(run, subject.state, ElementId(id), hints)
        else PredictRunInteraction.withDrawingChoice(run, subject.state, ElementId(s"$id-choice"), drawings.map(program), hints))
      case PrimmAnswer.PredictedOutput(options) =>
        val prediction: PredictRunInteraction.Prediction = if options == 0 then TextInteraction(ElementId(id), hintCards = hints)
        else WorkbookContentChoiceInteraction.of(ElementId(id), InteractionEditorLabel.PredictRun("WhichOutput"),
          List.tabulate(options)(index => key(s"${s}Option$index")), hintCards = hints)
        taskText :+ PredictRunInteraction.withOutput(ElementId(s"$id-run"), subject, prediction)
      case PrimmAnswer.Text => taskText :+ TextInteraction(ElementId(id), hintCards = hints)
      case PrimmAnswer.Number(value) =>
        taskText :+ NumberInteraction(ElementId(id), if value.isWhole then NumberMode.Integer else NumberMode.Decimal,
          Some(TextCheck(List(AcceptedAnswer.Number(value)), Some(key(s"${s}Explanation")))), hintCards = hints)
      case PrimmAnswer.Table(expected) =>
        image :+ AnswerTableInteraction(ElementId(id), task, expected.indices.map(row => key(s"${s}Row$row")),
          expected.transpose.indices.map(column => key(s"${s}Column$column")),
          expected.map(_.map(answers => EditableTableCell(Some(answers)))), rowHeader = Some(key(s"${s}RowHeader")), hintCards = hints)
      case PrimmAnswer.Match(expected, categories, explained) =>
        image :+ AssignmentInteraction(ElementId(id), Some(task), expected.indices.map(row => AssignmentItem(WorkbookContent(key(s"${s}Row$row")),
          ItemFeedback(explanation = Option.when(explained)(key(s"${s}Explanation$row"))))),
          List.tabulate(categories)(index => WorkbookContent(key(s"${s}Option$index"))), Some(expected))
      case PrimmAnswer.Short =>
        taskText :+ TextInteraction(ElementId(id), llm = Some(LlmHelp(task, Some(key(s"${s}Explanation")),
          criteria = List(ContentForLlmInteraction(key("shortAnswerCriterion"), Map.empty)))), hintCards = hints)
      case PrimmAnswer.Choice(options, correct, explained) =>
        image :+ WorkbookContentChoiceInteraction.of(ElementId(id), task, List.tabulate(options)(index => key(s"${s}Option$index")), multiple = correct.size > 1,
          expected = Some(correct),
          explanations = explained.map(index => index -> key(s"${s}Explanation$index")).toMap, hintCards = hints)
      case PrimmAnswer.Code(start, checks, lines) => taskText :+ editor(sheet, id, start, Some(task), checks, hints, lines)
      case stage: PrimmAnswer.Stage =>
        val exercise = shared(stage.program)
        val checks = sheet.stagesUntil(stage).flatMap(_.checks)
        taskText :+ ProgrammingExerciseStage(ElementId(id), exercise, task, checks.map(grader(exercise.elementId.text, _).testId), hintCards = hints)
    }
  }

  /** The embedded editor, starting from `start`; a task with an instruction offers the editor's AI hints for it beside
    * the worksheet's hint cards `hints`, and `checks` as its tests; its runs read `lines`. A drawing to recreate is also the task's sample
    * solution for the hints. */
  private def editor(sheet: PrimmSheet, id: String, start: String, task: Option[LanguageMapContentId], checks: Seq[PrimmCheck],
      hints: Seq[LanguageMapContentId], lines: Seq[String]): ProgrammingExercise = {
    val sampleSolution = checks.collectFirst { case PrimmCheck.Draws(solution) => program(solution) }
    val exercise = ProgrammingExercise(ElementId(id), program(start), ProgrammingEditorConfig.python, ProgrammingGraders(checks.map(grader(id, _)), hintTask = task,
      sampleSolution = sampleSolution, hintCards = hints), task, previews = sheet.preview,
      inputs = ModuleInputs(lines = lines.toVector))
    // The line shows the drawing to recreate in its own colours rather than compared with the answer, and no drawing
    // where the start's would give away what is to be predicted; the editor shows what the answer draws.
    if sampleSolution.nonEmpty || sheet.predictsRun && start == sheet.program then
      exercise.copy(previews = ExercisePreviews.Listed(exercise.previewsFromGraders.side, exercise.previewsFromGraders.side))
    else exercise
  }

  /** The test of `check` in the editor `id`; its key names the editor and the check. */
  private def grader(id: String, check: PrimmCheck): ProgrammingTestGrader = check match {
    case PrimmCheck.Draws(solution) =>
      RecreateShapeGrader(ShapeTarget.SampleSolution(program(solution)), REQUIRED_TEST, s"$id-shape", ShapeComparison(colors = true))
    case PrimmCheck.UsesLoop => ProgramStructureGrader(ProgramStructureRequirement.UsesLoop, s"$id-loop", key("checkLoop"))
    case PrimmCheck.Defines(function, parameters*) => ProgramStructureGrader(ProgramStructureRequirement.DefinesFunction(function, parameters),
      s"$id-defines-$function", key(s"checkDefines${function.split('_').map(_.capitalize).mkString}"))
    case PrimmCheck.Passes(name, code) => ProgrammingUnitTestGrader(s"$id-$name", code, publicDescription = Some(key(s"check${name.capitalize}")))
    case PrimmCheck.Reads(name, code) =>
      ProgrammingUnitTestGrader(s"$id-$name", code, publicDescription = Some(key(s"check${name.capitalize}")), sharedProgram = true)
    case PrimmCheck.Prints(name, expected) => ProgrammingUnitTestGrader.printing(s"$id-$name", expected, publicDescription = Some(key(s"check${name.capitalize}")))
  }
}

/** Max's two PRIMM workbooks, independent of each other: the course (his `index.htm`) and the examples
  * (`examples.htm`), each with its own worksheets and its own language map `group`; they share only the worksheet
  * format and this factory.
  */

/** `preloadsTurtle`: the course draws with turtle from its first sheet; the examples do not. */
enum PrimmEdition(val workbookId: WorkbookId, val group: String, val preloadsTurtle: Boolean) {
  case Course extends PrimmEdition(WorkbookId("PrimmPythonWorkbook"), "primmPythonWorkbook", preloadsTurtle = true)
  case Examples extends PrimmEdition(WorkbookId("PrimmPythonExamplesWorkbook"), "primmPythonExamplesWorkbook", preloadsTurtle = false)

  def sheets: Seq[CreatePrimmPythonWorkbook.PrimmSheet] = this match {
    case Course => PrimmPythonCourse.sheets
    case Examples => PrimmPythonExamples.sheets
  }
}

object CreatePrimmPythonWorkbook {
  /** The hints of every comparison of a run with the prediction made before it. */
  val comparePrediction: Seq[String] = Seq("comparePredictionHint0", "comparePredictionHint1")

  /** What a task starts from that writes a program of its own: nothing but where to write it. */
  val emptyProgram: String = "# Schreibe hier dein Programm\n"

  /** `code` as a program of the course's editors (Python only for now; the programs are language states, so further
    * editor languages need no new content), with the libraries they offer. The code is taken as written: nothing is
    * read while the workbook is built.
    */
  def program(code: String): ProgrammingState =
    ProgrammingStateTextBased.written(Python, code, ProgrammingEditorConfig.python.allowedDependencies.toSet)

  /** A worksheet: its `program` stands beside the explanations of its parts (`helpers` of them), after the text
    * `<stem>ProgramIntro` where `programIntro` says so, and reads `lines` where a task runs it as it is. */
  case class PrimmSheet(stem: String, program: String, helpers: Int, tasks: Seq[PrimmTask], programIntro: Boolean = false,
      lines: Seq[String] = Nil) {
    /** Whether the sheet covers what its program does until it is predicted. */
    def predictsRun: Boolean = tasks.exists(_.subtasks.exists(subtask => subtask.changed.isEmpty && (subtask.answer match {
      case PrimmAnswer.PredictedRun(_) => true
      case _ => false
    })))

    /** The programs several subtasks write on, each with its stages in the order of the tasks. */
    def stages: Map[PrimmProgram, Seq[PrimmAnswer.Stage]] =
      tasks.flatMap(_.subtasks).map(_.answer).collect { case stage: PrimmAnswer.Stage => stage }.groupBy(_.program)

    /** `stage` and the stages of its program before it. */
    def stagesUntil(stage: PrimmAnswer.Stage): Seq[PrimmAnswer.Stage] = {
      val all = stages(stage.program)
      all.take(all.indexOf(stage) + 1)
    }

    /** What the sheet's editors show beside the program: the drawing of a turtle program, else what it prints. */
    def preview: ExercisePreviews = if program.contains("import turtle") then ExercisePreviews.FromGraders
    else ExercisePreviews.Listed(Seq(ExercisePreviews.console), Nil)
  }

  /** A program several subtasks write on, one after another, starting from `start`; its runs read `lines`. `name` tells
    * the programs of a sheet apart. */
  case class PrimmProgram(name: String, start: String, lines: Seq[String] = Nil)

  case class PrimmTask(description: Boolean, helpers: Int, subtasks: Seq[PrimmSubtask])

  /** `phrasing` adds Max's sentence starters (`<key>Phrasing`) and `hints` is the number of his staged hints
    * (`<key>Hint<index>`), all shown as hint cards, the sentence starters first, then the hints several subtasks share
    * (`sharedHints`, keys of their own); `image` shows the task's picture (`<key>Image`) below its text. `changed` is the
    * version of the sheet's program the subtask is about, shown before its text.
    */
  case class PrimmSubtask(answer: PrimmAnswer, phrasing: Boolean, hints: Int, image: Boolean = false,
      sharedHints: Seq[String] = Nil, changed: Option[String] = None)

  enum PrimmAnswer {
    /** Runs the subtask's program in the editor. */
    case Run
    /** Predicts what the subtask's turtle program draws, in words or, with `drawings`, by picking among what these
      * programs (its own among them) draw, then runs it ([[PredictRunInteraction]]). */
    case PredictedRun(drawings: Seq[String] = Nil)
    /** Predicts what the subtask's program prints, in words or, with `options`, by picking one of them, then runs it
      * ([[PredictRunInteraction]]), reading the sheet's `lines`. */
    case PredictedOutput(options: Int = 0)
    case Text
    /** A number field ([[NumberInteraction]]), whole unless `value` is not, explained by `<key>Explanation`
      * once it is right. */
    case Number(value: BigDecimal)
    /** A table to fill in ([[AnswerTableInteraction]]) with the accepted answers `expected` of each cell, row by row;
      * the task's text is its caption, the labels are `<key>RowHeader`, `<key>Row<index>` and `<key>Column<index>`. */
    case Table(expected: Seq[Seq[Seq[AcceptedAnswer]]])
    /** Items (`<key>Row<index>`) to connect with `categories` options (`<key>Option<index>`), `expected` the option of each
      * item ([[AssignmentInteraction]]); where `explained`, each item has an explanation `<key>Explanation<index>`. */
    case Match(expected: Seq[Int], categories: Int, explained: Boolean = true)
    /** A term or short phrase; an LLM grades it against the solution `<key>Explanation` by the worksheets' one criterion
      * `shortAnswerCriterion`: the meaning counts, not the wording, spelling or language. */
    case Short
    /** The `correct` options among `options`, to be picked together where there are several; `explained` options have an
      * explanation `<key>Explanation<index>`.
      */
    case Choice(options: Int, correct: Seq[Int], explained: Set[Int])
    /** A programming task in the editor, starting from `start`, checked by `checks`; a task whose result is free (a
      * "similar pattern", random dots) has none. Running the answer reads `lines`, which the task's text names. */
    case Code(start: String, checks: Seq[PrimmCheck] = Nil, lines: Seq[String] = Nil)
    /** A programming task that continues `program` ([[ProgrammingExerciseStage]]): solved once its `checks` and those of
      * the program's earlier stages pass, so these must hold of the program in every later stage as well. */
    case Stage(program: PrimmProgram, checks: Seq[PrimmCheck])
  }

  object PrimmAnswer {
    /** A table of numbers, given row by row. */
    def numberTable(rows: Seq[BigDecimal]*): Table = Table(rows.map(_.map(value => List(AcceptedAnswer.Number(value)))))
  }

  /** What a programming task checks. A drawing follows the start the worksheet's program uses (right turns, starting at
    * the origin), which the editor shows as the target.
    */
  enum PrimmCheck {
    /** The program draws what `solution` draws, in the colours `solution` sets. */
    case Draws(solution: String)
    /** The program uses a loop (`checkLoop`). */
    case UsesLoop
    /** The program defines `function` with `parameters` (`checkDefines<Function>`, the name in camel case). */
    case Defines(function: String, parameters: String*)
    /** The Python test `code` passes in the program's namespace (`check<Name>`). */
    case Passes(name: String, code: String)
    /** The Python test `code` passes, which runs the program with input lines (`run_program(lines=[…])`, `check<Name>`). */
    case Reads(name: String, code: String)
    /** The program prints `expected` ([[ProgrammingUnitTestGrader.printing]], `check<Name>`). */
    case Prints(name: String, expected: String)
  }

  object PrimmCheck {
    /** A polygon of `colors.size` sides of `side` pixels, turning right, each side in its colour. */
    def polygon(side: Int, colors: Seq[String]): Draws =
      Draws("import turtle\n\n" + colors.map(color => s"turtle.pencolor(\"$color\")\nturtle.forward($side)\nturtle.right(${360 / colors.size})\n").mkString)

    /** The program prints only `result`, a Python expression of one of its lists `values` of at least five whole
      * numbers and of Python's `builtins` (`check<Name>`). Its expected output depends on the learner's list, so it is
      * a test of its own rather than [[ProgrammingUnitTestGrader.printing]], whose output check (trailing line breaks
      * aside) it repeats.
      */
    def printsOfList(name: String, result: String): Passes = {
      val wholeNumbers = "builtins.len(values) >= 5 and builtins.all(builtins.type(value) is builtins.int for value in values)"
      Passes(name,
        s"""assert ${programLists("values", wholeNumbers)}
           |assert run_program()["output"].rstrip("\\n") in ${programLists(s"builtins.str($result)", wholeNumbers)}""".stripMargin)
    }

    /** The program prints the list of `stops`, alone or after other words, whatever else it prints (`check<Name>`). */
    def printsStops(name: String, stops: Seq[String]): Passes =
      Passes(name, s"assert str(${stops.map(StringLiteral.quote).mkString("[", ", ", "]")}) in run_program()[\"output\"]")

    /** A Python list of `element` for each list `values` among the program's globals that meets `condition`; both
      * reach Python's built-in functions as `builtins`, which the learner's names (`sum = 0`, `list = [...]`) may hide.
      */
    private def programLists(element: String, condition: String): String =
      s"""[$element for builtins in [__import__("builtins")] for values in builtins.list(builtins.globals().values())
         |    if builtins.type(values) is builtins.list and $condition]""".stripMargin
  }
}
