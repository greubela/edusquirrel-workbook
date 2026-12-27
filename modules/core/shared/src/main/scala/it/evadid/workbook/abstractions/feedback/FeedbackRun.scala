package it.evadid.workbook.abstractions.feedback

import scala.concurrent.Future

/** A started generation of feedback: its complete result, and how to stop it. Once stopped, `result` may never
  * complete. A result that fails with [[FeedbackRun.Ended]] completes the feedback with the parts that arrived and the
  * last part it holds; any other failure fails it. Graders and scaffolders run without parts and cannot be stopped;
  * annotators stream parts ([[it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator]]).
  */
final case class FeedbackRun[A](result: Future[A], cancel: () => Unit)

object FeedbackRun {
  /** Ends a generation whose parts so far are its result, followed by `part`: a program run that stopped at an error or
    * its time limit, whose output until then is the answer's result.
    */
  final case class Ended[A](part: A) extends RuntimeException("The feedback ended with the parts that arrived", null, false, false)

  /** A generation that ends at once with `part` ([[Ended]]). */
  def ended[A](part: A): FeedbackRun[A] = FeedbackRun(Future.failed(Ended(part)), () => ())

  /** A generation without parts that cannot be stopped. */
  def of[A](result: Future[A]): FeedbackRun[A] = FeedbackRun(result, () => ())
}
