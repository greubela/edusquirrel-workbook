package it.evadid.vm.live

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.vm.state.ProgrammingStateTextBased

import scala.util.{Failure, Success, Try}

/** Where an open live mode is: its `program`, the last program that `ended` with its run, which is what the learner sees
  * until the next one ended, the click being tried, the last one `refused`, and the names of the objects `inspected`, in
  * the order they were opened. A click joins the script once its run completed ([[clicked]], [[ran]]).
  */
final case class LiveProgress(program: LiveProgram = LiveProgram(LiveProgram.emptyScript),
    ended: Option[(LiveProgram, Try[ProgramRunRecord])] = None, trying: Option[LiveProgress.Attempt] = None,
    refused: Option[LiveProgress.Stopped] = None, inspected: Vector[String] = Vector.empty) {
  /** Whether what is shown is not yet the program's state. */
  def busy: Boolean = trying.nonEmpty || !ended.exists(_._1 == program)

  def record: Option[ProgramRunRecord] = ended.flatMap(_._2.toOption)

  lazy val state: LiveState = record.fold(LiveState.empty)(LiveState.of)

  /** Why the program shown did not run to its end, so that no further line would run either; with the line of the script
    * that stopped it, if one did.
    */
  def broken: Option[LiveProgress.Stopped] = ended.flatMap((program, result) => LiveProgress.reason(result)
    .map(LiveProgress.Stopped(result.toOption.flatMap(program.failedLine), _)))

  /** Whether a click can be tried. */
  def ready: Boolean = !busy && broken.isEmpty

  /** The same script after `answer`, which the learner may have changed meanwhile; a click tried on another is dropped. An
    * unchanged program runs again where its last run failed for reasons of its own, such as a stopped worker.
    */
  def showing(answer: ProgrammingStateTextBased): LiveProgress =
    if answer == program.answer then copy(ended = ended.filter(_._2.toOption.exists(!_.outcome.mayChange)))
    else copy(program = program.copy(answer = answer), trying = None, refused = None)

  /** Tries `line`, while nothing else runs. */
  def clicked(line: String): LiveProgress =
    if ready then copy(trying = Some(LiveProgress.Attempt(line, program.adding(line))), refused = None) else this

  /** `ran` ended with `result`: the tried line is kept if it completed; a program no longer asked for changes nothing. */
  def ran(ran: LiveProgram, result: Try[ProgramRunRecord]): LiveProgress = trying.filter(_.program == ran) match {
    case Some(attempt) => LiveProgress.reason(result).fold(copy(program = ran, trying = None).showingEnd(ran, result))(reason =>
      copy(trying = None, refused = Some(LiveProgress.Stopped(Some(attempt.line), reason))))
    case None => if ran == program then showingEnd(ran, result) else this
  }

  /** Objects gone from the bench are not inspected any more, so that a new one of the same name starts closed. */
  private def showingEnd(ran: LiveProgram, result: Try[ProgramRunRecord]): LiveProgress = {
    val next = copy(ended = Some(ran -> result))
    next.copy(inspected = inspected.filter(next.state.objectNamed(_).isDefined))
  }

  /** Without the last line. */
  def undone: LiveProgress = copy(program = program.copy(script = LiveProgram.undone(program.script)), refused = None)

  /** Without any line. */
  def restarted: LiveProgress = copy(program = program.copy(script = LiveProgram.emptyScript), refused = None)

  def inspecting(name: String): LiveProgress = if inspected.contains(name) then this else copy(inspected = inspected :+ name)

  def closing(name: String): LiveProgress = copy(inspected = inspected.filterNot(_ == name))
}

object LiveProgress {
  /** The clicked `line` and the `program` with it, whose run decides whether it is kept. */
  final case class Attempt(line: String, program: LiveProgram)

  /** Why a run did not reach its end, and the `line` of the script it stopped at. */
  final case class Stopped(line: Option[String], reason: MessageText)

  /** Why `result` is not a completed run. */
  private def reason(result: Try[ProgramRunRecord]): Option[MessageText] = result match {
    case Success(run) => run.failure
    case Failure(failure) => Some(MessageText.Untranslated(Option(failure.getMessage).getOrElse(failure.toString)))
  }
}
