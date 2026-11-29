package it.evadid.homepage.webElements.editor.code.program

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaActionIcons
import it.evadid.homepage.webElements.editor.code.program.ProgramAnalyzer.Status
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.{Failure, Success}

/** Eva's console, shown in its program output side tab: runs the committed program dynamically in Pyodide
  * ([[ProgramRunner]]) and writes what it printed, standard output and then the error stream, into one read-only
  * console that is always shown. Whether it can run, and why not, comes from the [[ProgramAnalyzer]]; it depends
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
  import ProgrammingExecutionPanel.Console

  override def getDomElement(): Element = {
    val runner = createRunner()
    val console = Var[Console](Console.Idle)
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
      console.set(Console.Running)
      runner.run(code).onComplete { outcome =>
        if current == runs.now() then console.set(outcome match {
          case Success(output) => Console.Finished(output)
          case Failure(error) => Console.Failed(Option(error.getMessage).getOrElse(error.toString))
        })
      }
    }

    def stop(next: Console): Unit = {
      runs.update(_ + 1)
      runner.cancel()
      console.set(next)
    }

    /** Running, stopped, or why the program cannot run. */
    val state = console.signal.combineWith(python, labels.running, labels.stopped, labels.unavailable).map {
      case (Console.Running, _, running, _, _) => running
      case (Console.Stopped, _, _, stopped, _) => stopped
      case (_, Some(Left(reason)), _, _, unavailable) => s"$unavailable ($reason)"
      case _ => ""
    }

    sectionTag(cls := "programming-execution", aria.label <-- labels.console,
      onUnmountCallback { _ =>
        runs.update(_ + 1)
        runner.close()
      },
      source.changes --> (_ => stop(Console.Idle)),
      div(cls := "eva-editor__segments", role := "toolbar", aria.label <-- labels.console,
        button(typ := "button", EvaActionIcons.run, span(child.text <-- labels.run),
          disabled <-- python.combineWith(console.signal).map((code, state) => state == Console.Running || !code.exists(_.isRight)),
          onClick.compose(_.sample(python)) --> (_.flatMap(_.toOption).foreach(code => queue.execute(() => run(code))))),
        button(typ := "button", EvaActionIcons.stop, span(child.text <-- labels.stop),
          disabled <-- console.signal.map(_ != Console.Running),
          onClick --> (_ => stop(Console.Stopped))),
        actions),
      p(role := "status", child.text <-- state),
      // Read-only output: standard output as printed, then the error stream.
      pre(cls := "program-console", role := "log", aria.live := "polite", aria.label <-- labels.console, tabIndex := 0,
        child.text <-- console.signal.map(_.output),
        child.maybe <-- console.signal.map(current => Option.when(current.errors.nonEmpty)(
          span(cls := "program-console__error", current.errors)))))
  }
}

object ProgrammingExecutionPanel {
  private enum Console {
    case Idle, Running, Stopped
    case Finished(result: ProgramRunner.Output)
    case Failed(message: String)

    /** What a finished run printed. */
    def output: String = this match {
      case Finished(result) => result.stdout
      case _ => ""
    }

    /** The error stream of a finished run, or the reason the run failed. */
    def errors: String = this match {
      case Finished(result) => result.stderr
      case Failed(message) => message
      case _ => ""
    }
  }
}
