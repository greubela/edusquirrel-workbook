package it.evadid.workbook.interactions.programming.programmingExerciseRegular

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.core.datastructures.language.AppLanguage.{English, French, German, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.vm.execution.data.{ListCommand, SudokuGrid}
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ProgramEngine, ProgramEntry, ProgramExecutionRecord, ProgramRun, ProgramRunRequest, ProgramValue, FunctionReference}
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.grading.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgramRunAnnotator, ProgrammingTestGrader}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.ReadWriter

import scala.concurrent.Future
import upickle.implicits.key

/** Operations on the list a test passes, for expectations about which ones a method uses. */
enum ListOperation derives ReadWriter {
  @key("Get") case Get
  @key("Set") case Set
  @key("Length") case Length
}

object ListOperation {
  def of(command: ListCommand): Option[ListOperation] = command match {
    case _: ListCommand.Get => Some(Get)
    case _: ListCommand.Set => Some(Set)
    case _: ListCommand.Length => Some(Length)
    case _: ListCommand.Swap => None
  }
}

/** One checked property of a finished call: the first list it received, as it is afterwards (also as a sudoku of 81
  * cells), the return value or the operations on that list. Swaps are two changes that exchange two values
  * ([[ListCommand.withSwaps]]).
  */
enum DataExpectation derives ReadWriter {
  @key("ListEquals")
  case ListEquals(values: Seq[Int])
  @key("SudokuSolved")
  case SudokuSolved
  @key("SudokuUnchanged")
  case SudokuUnchanged
  @key("Returns")
  case Returns(value: Boolean)
  @key("UsesListOperation")
  case UsesListOperation(operation: ListOperation)
  @key("AvoidsListOperation")
  case AvoidsListOperation(operation: ListOperation)
  /** Every swap exchanges neighbouring positions, as in bubble sort. */
  @key("OnlyAdjacentSwaps")
  case OnlyAdjacentSwaps
  @key("SwapCount")
  case SwapCount(count: Int)
  /** Values only move by swapping two positions. */
  @key("OnlySwapChanges")
  case OnlySwapChanges
}

/**
  * A unit test evaluated in the browser on the shared interpreter: calls `function` with `arguments` (numbers and new
  * lists) and checks `expectations`. Failures explain what differed; hidden tests stay silent.
  */
case class ProgramDataTestGrader(
    testId: String,
    publicDescription: LanguageMapContentId,
    function: String,
    arguments: Seq[ProgramValue],
    expectations: Seq[DataExpectation],
    importance: GradingImportance = GradingImportance.REQUIRED_TEST,
    limits: ExecutionLimits = ProgramDataTestGrader.defaultLimits,

    /** Values for the places of the description, in the order of their names, e.g. the list a generated test sorts
      * ([[descriptionValues]]). Saved by name, as saved results hold it.
      */
    publicDescriptionArguments: Map[String, String] = Map.empty
) extends ProgrammingTestGrader derives ReadWriter {
  def persistedName: String = ProgramDataTestGrader.codec.persistedName

  /** The values for the description's places in order. */
  def descriptionValues: Seq[String] = publicDescriptionArguments.toSeq.sortBy(_._1).map(_._2)

  require(testId.nonEmpty && testId == testId.trim, "A data test needs a nonempty ID.")
  require(expectations.nonEmpty, "A data test needs at least one expectation.")
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  /** The call this test makes, run statically as an annotation of the answer ([[ProgramRunAnnotator]]). */
  lazy val run: ProgramRunRequest = ProgramRunRequest(ProgramEntry.Call(FunctionReference(function), arguments), limits,
    engine = ProgramEngine.PyodideOrStatic, observe = true)

  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] = List(ProgramRunAnnotator())

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
  : Future[Assessment[AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], context)

  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      context: ExecutionContextInformation): Future[Assessment[AdditionalProgrammingTestInfo]] =
    ProgramRunAnnotator.read(evidence, run).map { recorded =>
      val (status, message) = evaluate(recorded)
      val shown = message.filter(_ => importance != GradingImportance.HIDDEN_TEST).map(WorkbookContent(_))
      Assessment(status, shown, None)
    }(using context.futureExecutionContext)

  /** Verdict plus an optional explanation of `state`'s run, generated here; exposed for authoring checks. */
  def evaluate(state: ProgrammingState): (Verdict, Option[LanguageMap[HumanLanguage]]) = evaluate(ProgramRun.of(state, run))

  /** Verdict plus an optional explanation of this test's run `recorded`; a run cancelled before it ended has none and
    * fails.
    */
  def evaluate(recorded: ProgramExecutionRecord): (Verdict, Option[LanguageMap[HumanLanguage]]) = {
    import ProgramDataTestGrader.text
    recorded.outcome match {
      case ExecutionOutcome.Unrunnable(problem) =>
        (Verdict.Incorrect, Some(text(s"Das Programm kann so noch nicht ausgeführt werden: $problem",
          s"The program cannot be run yet: $problem", s"Le programme ne peut pas encore être exécuté : $problem")))
      case ExecutionOutcome.Completed =>
        expectations.iterator.flatMap(check(recorded, _)).nextOption() match {
          case Some(problem) => (Verdict.Incorrect, Some(problem))
          case None => (Verdict.Correct, None)
        }
      case ExecutionOutcome.Failed(problem) =>
        (Verdict.Incorrect, Some(text(s"Beim Ausführen trat ein Fehler auf: $problem", s"Running the program failed: $problem", s"L’exécution du programme a échoué : $problem")))
      case ExecutionOutcome.LimitExceeded | ExecutionOutcome.TimedOut(_) =>
        (Verdict.Incorrect, Some(text(
          "Das Programm wurde nach zu vielen Schritten angehalten. Gibt es eine Endlosschleife oder eine Rekursion ohne Abbruch?",
          "The program was stopped after too many steps. Is there an endless loop or a recursion without a base case?", "Le programme a été arrêté après trop d’étapes. Y a-t-il une boucle infinie ou une récursion sans cas de base ?")))
      case ExecutionOutcome.Cancelled => throw SerializedException("The program run was cancelled before it ended.")
    }
  }

  private def check(run: ProgramExecutionRecord, expectation: DataExpectation): Option[LanguageMap[HumanLanguage]] = {
    import DataExpectation.*
    import ProgramDataTestGrader.text
    def list(values: Seq[Int]) = values.mkString("[", ", ", "]")

    val initial = arguments.collectFirst { case ProgramValue.NumberList(values) => values }.getOrElse(Nil)
    val after = run.observations.argumentLists.headOption.getOrElse(Vector.empty).map(value => if value.isWhole then value.toInt else Int.MinValue)
    val commands = ListCommand.withSwaps(initial, run.observations.listCommands)
    val swaps = commands.collect { case swap: ListCommand.Swap => swap }
    val used = run.observations.listCommands.flatMap(ListOperation.of).toSet

    def sudoku(cells: Seq[Int]) = SudokuGrid.of(cells.padTo(81, 0).take(81))

    expectation match {
      case ListEquals(values) => Option.when(after != values.toVector)(text(
        s"Erwartet war die Liste ${list(values)}, am Ende war sie ${list(after)}.",
        s"The list should be ${list(values)}, but ended as ${list(after)}.", s"La liste devrait être ${list(values)}, mais elle est devenue ${list(after)}."))
      case SudokuSolved => Option.when(after.size != 81 || !sudoku(after).solves(sudoku(initial)))(text(
        if sudoku(after).isComplete then "Alle Felder sind gefüllt, aber eine Zeile, Spalte oder ein 3×3-Block enthält eine Zahl doppelt, oder eine vorgegebene Zahl wurde geändert."
        else s"Am Ende sind noch ${after.count(_ == 0)} Felder leer.",
        if sudoku(after).isComplete then "Every cell is filled, but a row, column or 3×3 block repeats a number, or a given number changed."
        else s"${after.count(_ == 0)} cells are still empty at the end.",
        if sudoku(after).isComplete then "Toutes les cases sont remplies, mais une ligne, une colonne ou un bloc 3×3 contient un nombre en double, ou un nombre donné a été modifié."
        else s"Il reste ${after.count(_ == 0)} cases vides à la fin."))
      case SudokuUnchanged => Option.when(after != initial.toVector)(text(
        "Für dieses unlösbare Sudoku müssen am Ende alle eingetragenen Zahlen wieder entfernt sein.",
        "For this unsolvable sudoku, every number you placed must be removed again at the end.", "Pour ce sudoku insoluble, chaque nombre que tu as placé doit être retiré à la fin."))
      case Returns(value) => Option.when(run.observations.returnValue.map(_ != 0.0) != Some(value))(text(
        s"Erwartet war der Rückgabewert $value, erhalten: ${run.observations.returnValue.fold("kein Wert")(v => (v != 0.0).toString)}.",
        s"Expected the return value $value, got ${run.observations.returnValue.fold("no value")(v => (v != 0.0).toString)}.", s"Valeur de retour attendue : $value, obtenue : ${run.observations.returnValue.fold("aucune valeur")(v => (v != 0.0).toString)}."))
      case UsesListOperation(operation) => Option.when(!used(operation))(text(
        s"Nutze hier die Operation ${ProgramDataTestGrader.name(operation)}.", s"Use the operation ${ProgramDataTestGrader.name(operation)} here.", s"Utilise ici l’opération ${ProgramDataTestGrader.name(operation)}."))
      case AvoidsListOperation(operation) => Option.when(used(operation))(text(
        s"Löse diese Aufgabe ohne die Operation ${ProgramDataTestGrader.name(operation)}.",
        s"Solve this task without the operation ${ProgramDataTestGrader.name(operation)}.", s"Résous cette tâche sans l’opération ${ProgramDataTestGrader.name(operation)}."))
      case OnlyAdjacentSwaps => swaps.find(swap => (swap.first - swap.second).abs != 1).map(swap => text(
        s"Bubble Sort vertauscht nur benachbarte Werte, hier wurden die Positionen ${swap.first} und ${swap.second} vertauscht.",
        s"Bubble sort only swaps neighbouring values, but positions ${swap.first} and ${swap.second} were swapped.", s"Le tri à bulles n’échange que des valeurs voisines, mais les positions ${swap.first} et ${swap.second} ont été échangées."))
      case SwapCount(count) => Option.when(swaps.size != count)(text(
        s"Bubble Sort braucht für diese Liste genau $count Vertauschungen, dein Programm hat ${swaps.size} durchgeführt.",
        s"Bubble sort needs exactly $count swaps for this list, your program made ${swaps.size}.", s"Le tri à bulles a besoin d’exactement $count échanges pour cette liste, ton programme en a fait ${swaps.size}."))
      case OnlySwapChanges => commands.collectFirst { case ListCommand.Set(index, value) => (index, value) }.map((index, value) => text(
        s"Werte dürfen hier nur durch Vertauschen wandern; an Position $index wurde $value gesetzt, ohne zu tauschen.",
        s"Values may only move by swapping here, but $value was set at position $index without a swap.", s"Ici, les valeurs ne peuvent se déplacer que par échange, mais $value a été placé à la position $index sans échange."))
    }
  }
}

object ProgramDataTestGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[ProgramDataTestGrader] = WorkbookInteractionGrader.codec("ProgramDataTestGrader")
  /** Room for a naive backtracking solver on the workbook's puzzles. */
  val defaultLimits: ExecutionLimits = ExecutionLimits(maxSteps = 2000000, maxCallDepth = 128, maxDataCommands = 2000000)

  private def text(german: String, english: String, french: String): LanguageMap[HumanLanguage] =
    LanguageMap.mapBasedLanguageMapWithFallback[HumanLanguage](Map(German -> german, English -> english, French -> french), english)

  private def name(operation: ListOperation): String = operation match {
    case ListOperation.Get => "get"
    case ListOperation.Set => "set"
    case ListOperation.Length => "size"
  }

  /** Number of swaps bubble sort performs: the inversions of the list. */
  def inversions(values: Seq[Int]): Int =
    values.indices.map(i => (i + 1 until values.size).count(j => values(i) > values(j))).sum
}
