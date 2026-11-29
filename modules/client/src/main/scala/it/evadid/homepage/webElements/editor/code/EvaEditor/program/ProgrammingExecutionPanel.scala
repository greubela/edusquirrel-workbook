package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind}
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import java.time.Instant

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.{Failure, Success}

/** Eva's console, shown in its program output side tab: runs the committed program dynamically in Pyodide
  * ([[ProgramRunner]]) and shows its log in one read-only console that is always shown: printed output, the error
  * stream and traced calls in the order they happened, each in its own colour. Whether it can run, and why not, comes from the [[ProgramAnalyzer]]; it depends
  * only on the programming state, not on the editor's language. Each mount owns its runner, whose worker starts on
  * Run. Further `actions` (such as the project download) join Run and Stop in its action bar.
  */
final class ProgrammingExecutionPanel(
    source: Signal[ProgrammingState],
    environment: ProgrammingEnvironment,
    labels: ProgrammingExecutionLabels,
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    createRunner: () => ProgramRunner = () => ProgramRunner(),
    actions: Seq[Element] = Nil
) extends HtmlAppElement {
  import ProgrammingExecutionPanel.{Console, segments}

  override def getDomElement(): Element = {
    val runner = createRunner()
    val console = Var(Console.idle)
    val runs = Var(0)
    val status = analyzer.statusOf(source, environment)
    /** The Python source to run, or why there is none. */
    val python: Signal[Option[Either[String, String]]] = status.map {
      case Status.Ready(analysis) => Some(analysis.python)
      case Status.Failed(reason) => Some(Left(reason))
      case Status.Pending => None
    }

    def run(code: String): Unit = {
      runs.update(_ + 1)
      val current = runs.now()
      console.set(Console.running)
      runner.run(code).onComplete { outcome =>
        if current == runs.now() then console.update(outcome match {
          case Success(log) => _.finished(log)
          case Failure(error) => _.failed(Instant.now(), Option(error.getMessage).getOrElse(error.toString))
        })
      }
    }

    def stop(next: Console): Unit = {
      runs.update(_ + 1)
      runner.cancel()
      console.set(next)
    }
    val isRunning = console.signal.map(_.phase == Console.Phase.Running)

    /** Running, stopped, or why the program cannot run. */
    val state = console.signal.map(_.phase).combineWith(python, labels.running, labels.stopped, labels.unavailable).map {
      case (Console.Phase.Running, _, running, _, _) => running
      case (Console.Phase.Stopped, _, _, stopped, _) => stopped
      case (_, Some(Left(reason)), _, _, unavailable) => s"$unavailable ($reason)"
      case _ => ""
    }

    sectionTag(cls := "programming-execution", aria.label <-- labels.console,
      onUnmountCallback { _ =>
        runs.update(_ + 1)
        runner.close()
      },
      source.changes --> (_ => stop(Console.idle)),
      div(cls := "eva-editor__segments", role := "toolbar", aria.label <-- labels.console,
        button(typ := "button", UiIcon.Run.element, span(child.text <-- labels.run),
          disabled <-- python.combineWith(isRunning).map((code, running) => running || !code.exists(_.isRight)),
          onClick.compose(_.sample(python)) --> (_.flatMap(_.toOption).foreach(code => queue.execute(() => run(code))))),
        button(typ := "button", UiIcon.Stop.element, span(child.text <-- labels.stop),
          disabled <-- isRunning.map(!_),
          onClick --> (_ => stop(Console.stopped))),
        actions),
      p(role := "status", child.text <-- state),
      // Read-only log: output as printed, errors and traced calls in their own colours.
      pre(cls := "program-console", role := "log", aria.live := "polite", aria.label <-- labels.console, tabIndex := 0,
        children <-- console.signal.map(current => segments(current.log).map { (kind, text) =>
          span(cls := ProgrammingExecutionPanel.segmentClass(kind), text)
        })))
  }
}

object ProgrammingExecutionPanel {
  /** What the console shows: the phase of the latest run and its log. Stopping keeps nothing of a run. */
  private final case class Console(phase: Console.Phase, log: Seq[ProgramLogEvent]) {
    def finished(result: Seq[ProgramLogEvent]): Console = Console(Console.Phase.Finished, result)
    /** A failed run keeps its log, followed by the reason as an error entry. */
    def failed(at: Instant, message: String): Console =
      Console(Console.Phase.Failed, log :+ ProgramLogEvent(at, ProgramLogKind.Error, message))
  }

  private object Console {
    enum Phase { case Idle, Running, Stopped, Finished, Failed }
    val idle: Console = Console(Phase.Idle, Nil)
    val running: Console = Console(Phase.Running, Nil)
    val stopped: Console = Console(Phase.Stopped, Nil)
  }

  private[program] def segmentClass(kind: ProgramLogKind): String = kind match {
    case ProgramLogKind.Output => "program-console__output"
    case ProgramLogKind.Error => "program-console__error"
    case ProgramLogKind.Call => "program-console__call"
  }

  /** The console text of `log` as coloured runs: adjacent entries of a kind merge, and each traced call takes a
    * line of its own, so the line printed before it ends there.
    */
  private[program] def segments(log: Seq[ProgramLogEvent]): Vector[(ProgramLogKind, String)] = {
    def endsLine(text: Vector[(ProgramLogKind, String)]) = text.lastOption.forall(_._2.endsWith("\n"))
    log.foldLeft(Vector.empty[(ProgramLogKind, String)]) { (text, event) =>
      val (line, entry) = event.kind match {
        case ProgramLogKind.Call => (if endsLine(text) then "" else "\n", event.message + "\n")
        case _ => ("", event.message)
      }
      val ended = if line.isEmpty then text else text.init :+ (text.last._1 -> (text.last._2 + line))
      ended.lastOption match {
        case Some((kind, previous)) if kind == event.kind => ended.init :+ (kind -> (previous + entry))
        case _ => ended :+ (event.kind -> entry)
      }
    }
  }
}
