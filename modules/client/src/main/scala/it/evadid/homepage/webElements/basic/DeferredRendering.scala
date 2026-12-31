package it.evadid.homepage.webElements.basic

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.Loadable
import org.scalajs.dom

import scala.concurrent.duration.*
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import scala.util.{Success, Try}

/** Redraws a costly view only after its source has rested for `delay`, so typing stays fluent.
  *
  * Every change waits `delay` knowing its state; if a newer state arrived meanwhile, that state
  * requested its own drawing and the older one does nothing. `prepare` then starts after the status line
  * has been painted, and may complete later (e.g. in a worker). Results of superseded states are discarded. Views mounted on
  * one instance share its prepared results; each keeps showing its previous drawing meanwhile.
  */
final class DeferredRendering[S, R](source: Signal[S], prepare: S => Future[R], delay: FiniteDuration = DeferredRendering.defaultDelay)(
    using ExecutionContext) {

  import DeferredRendering.*

  private val settled: Signal[S] = source.composeChanges(_.debounce(delay.toMillis.toInt))

  private val prepared: Signal[Option[Prepared[S, R]]] =
    settled.flatMapSwitch(state => EventStream.fromFuture(afterPaint().flatMap(_ => Future.delegate(prepare(state)))
        .transform(result => Success(Prepared(state, result)))))
      .toWeakSignal

  /** Only a new result updates the view; an equal result of a newer state keeps the existing drawing. */
  private val outcomes: Signal[Option[Try[R]]] = prepared.map(_.map(_.result)).distinct

  /** The latest prepared result: pending only until the first one arrives; afterwards each result stays until the next. */
  val result: Signal[Loadable[R]] = outcomes.map(_.fold(Loadable.Pending)(Loadable.of))

  val phase: Signal[Phase] = source.combineWith(settled, prepared).map { (current, started, done) =>
    if done.exists(_.state == current) then Phase.Ready
    else if started == current then Phase.Rendering
    else Phase.Waiting
  }

  /** The status line shown while the visible drawing is outdated or being redrawn, styled as [[LatestResultStatus]]'s. */
  def status(text: LanguageMapContentId => Signal[String]): Element =
    p(cls := "latest-result__status", role := "status", aria.live := "polite",
      cls("latest-result__status--hidden") <-- phase.map(_ == Phase.Ready),
      child.text <-- LabelSelection(phase, Phase.values.flatMap(statusText), text)(statusText))

  /** Status line followed by the drawing, dimmed while it is outdated as [[LatestResultStatus]] dims. `view` is built
    * once, when the first result is ready, and then follows the results, so a view can keep its board instead of being
    * rebuilt.
    */
  def element(text: LanguageMapContentId => Signal[String])(view: Signal[Try[R]] => Element): Element =
    div(cls := "deferred-rendering",
      status(text),
      child.maybe <-- outcomes.map(_.isDefined).distinct.map(ready => Option.when(ready)(
        div(cls("latest-result--outdated") <-- phase.map(_ != Phase.Ready), view(outcomes.map(_.get))))))
}

object DeferredRendering {
  /** Short: answers already change only after a pause in typing ([[it.evadid.homepage.webElements.editor.commits.DraftCommits.commitDelayMillis]]),
    * so waiting longer only delays the drawing (measured: about a second of the 2.5 s from the last keystroke to an
    * updated turtle comparison). The delay still merges changes that follow each other closely into one drawing.
    */
  val defaultDelay: FiniteDuration = 200.millis
  val waitingText: LanguageMapContentId = WorkbookLabel.ContentDisplay("RenderingWaiting")
  val renderingText: LanguageMapContentId = WorkbookLabel.ContentDisplay("RenderingInProgress")

  enum Phase {
    /** The source changed; the drawing is redrawn once the source has rested. */
    case Waiting
    /** The current state is being prepared and drawn. */
    case Rendering
    /** The drawing shows the current state. */
    case Ready
  }

  private final case class Prepared[S, R](state: S, result: Try[R])

  def statusText(phase: Phase): Option[LanguageMapContentId] = phase match {
    case Phase.Waiting => Some(waitingText)
    case Phase.Rendering => Some(renderingText)
    case Phase.Ready => None
  }

  /** Completes after the next paint, so a status set before is visible during the preparation. */
  private def afterPaint(): Future[Unit] = {
    val painted = Promise[Unit]()

    def next(): Unit = js.timers.setTimeout(0)(painted.trySuccess(()))

    if js.typeOf(js.Dynamic.global.requestAnimationFrame) == "function" then dom.window.requestAnimationFrame(_ => next())
    else next()
    painted.future
  }
}
