package it.evadid.homepage.webElements.download

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.homepage.webElements.basic.{PageScrollLock, UiIcon}
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaConversionFailure, EvaConversionTexts}
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.conversion.{ProgramImport, TargetConversion}
import it.evadid.vm.conversion.project.RawProgram
import it.evadid.vm.code.defining.BeDependency
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.typedarray.Int8Array
import scala.util.{Failure, Success}

/** Imports a program into the answer ([[ProgramImport]]): a button beside the project download opening a modal dialog
  * (native `<dialog>`: focus stays inside, Escape and Cancel close it) with two areas, a file (chosen or dropped, read
  * in the format its name gives) and pasted code (read in the chosen language or the detected one,
  * [[ProgramImport.detect]]). What the last used area holds is read in a Future and previewed: its language, what reading
  * leaves unsupported, libraries the exercise does not provide, and what converting it to the answer's language does,
  * as a language tab reports it. Import writes the converted program to `answer` as an explicit change and closes the
  * dialog; Cancel leaves the answer as it is. The imported program depends on `libraries` (the exercise's): none are
  * added.
  */
object ProjectImportDialog {
  /** The area the preview reads: a file being read or read, or the pasted code. */
  private enum Source {
    case Nothing
    case File(name: String, read: Option[Either[LanguageMap[HumanLanguage], RawProgram]])
    case Text
  }

  /** What the preview reads: the source with the text, the chosen language, the answer it imports into and the libraries
    * it may depend on.
    */
  private final case class Request(source: Source, text: String, chosen: Option[ProgrammingLanguage], answer: ProgrammingState,
      libraries: Set[BeDependency])

  /** A read import: the file's name, the detected language (detection only) and the plan, or why nothing can be read. */
  private final case class Preview(name: Option[String], detected: Option[ProgrammingLanguage],
      plan: Either[LanguageMap[HumanLanguage], ProgramImport.Plan])

  /** The bytes of a chosen or dropped file. */
  def browserBytes(file: dom.File): Future[Array[Byte]] = file.arrayBuffer().toFuture.map(buffer => new Int8Array(buffer).toArray)

  /** The import button; the dialog exists only while it is open. `libraries` are the ones an import may depend on. */
  def button(answer: Var[ProgrammingState], libraries: Signal[Set[BeDependency]], labels: ProjectImportLabels,
      conversion: Signal[EvaConversionTexts], humanLanguage: Signal[HumanLanguage], readBytes: dom.File => Future[Array[Byte]] = browserBytes): Element = {
    val open = Var(false)
    span(cls := "eva-editor__import",
      L.button(typ := "button", title <-- labels.button, aria.hasPopup := true, UiIcon.Upload.element, span(child.text <-- labels.button),
        onClick --> (_ => open.set(true))),
      child.maybe <-- open.signal.distinct.map(Option.when(_)(dialog(answer, libraries, labels, conversion, humanLanguage, readBytes, () => open.set(false)))))
  }

  private def dialog(answer: Var[ProgrammingState], libraries: Signal[Set[BeDependency]], labels: ProjectImportLabels, conversion: Signal[EvaConversionTexts],
      humanLanguage: Signal[HumanLanguage], readBytes: dom.File => Future[Array[Byte]], close: () => Unit): Element = {
    val source = Var[Source](Source.Nothing)
    val text = Var("")
    val chosen = Var(Option.empty[ProgrammingLanguage])
    val dragging = Var(false)
    val titleId = s"project-import-${scala.util.Random.nextInt(Int.MaxValue)}"

    def choose(file: dom.File): Unit = {
      val reading = Source.File(file.name, None)
      source.set(reading)
      readBytes(file).flatMap(ProgramImport.readFile(file.name, _)).onComplete { outcome =>
        val read = outcome match {
          case Success(result) => result
          case Failure(error) => Left(LanguageMap.universalMap[HumanLanguage](s"${file.name}: ${error.getMessage}"))
        }
        // Only the file still chosen: a later file or pasted code supersedes this reading.
        source.update(current => if current eq reading then Source.File(file.name, Some(read)) else current)
      }
    }

    val requests: Signal[Request] = source.signal.combineWith(text.signal, chosen.signal, answer.signal, libraries).map(Request.apply).distinct
    val status: Signal[Status[Option[Preview]]] = requests.composeChanges(_.debounce(250)).flatMapSwitch { request =>
      Signal.fromFuture(preview(request).map(Status.Ready(_)).recover { case error => Status.Failed(error.getMessage) }, Status.Pending)
        .map(request -> _)
    }.combineWith(requests).map((read, result, current) => if read == current then result else Status.Pending)
    val importable: Signal[Option[ProgrammingState]] = status.map {
      case Status.Ready(Some(Preview(_, _, Right(plan)))) => plan.answer
      case _ => None
    }

    dialogTag(cls := "project-import", aria.labelledBy := titleId,
      new EventProp[dom.Event]("cancel") --> { event =>
        event.preventDefault()
        close()
      },
      onMountCallback(context => context.thisNode.ref.asInstanceOf[dom.html.Dialog].showModal()),
      onUnmountCallback(node => node.ref.asInstanceOf[dom.html.Dialog].close()),
      PageScrollLock.whileMounted,
      h2(idAttr := titleId, cls := "project-import__title", child.text <-- labels.title),
      fieldSet(cls := "project-import__area",
        legend(child.text <-- labels.fileHeading),
        p(cls := "project-import__hint", child.text <-- labels.fileHint),
        div(cls := "project-import__drop", cls("project-import__drop--over") <-- dragging.signal,
          onDragOver --> { event =>
            event.preventDefault()
            dragging.set(true)
          },
          onDragLeave --> (_ => dragging.set(false)),
          onDrop --> { event =>
            event.preventDefault()
            dragging.set(false)
            Option(event.dataTransfer).flatMap(transfer => Option(transfer.files)).filter(_.length > 0).foreach(files => choose(files(0)))
          },
          input(typ := "file", aria.label <-- labels.fileHeading,
            accept := ".java,.jsh,.py,.xml,.evacode,.zip,.evajava,.evapy,.evasnap",
            onChange --> { event =>
              val files = event.target.asInstanceOf[dom.html.Input].files
              if files.length > 0 then choose(files(0))
            }))),
      fieldSet(cls := "project-import__area",
        legend(child.text <-- labels.textHeading),
        div(cls := "project-import__language",
          label(span(child.text <-- labels.readAs), " ",
            select(
              option(value := "", child.text <-- labels.detect),
              ProgramImport.textLanguages.map(language => option(value := language.name, language.name)),
              value <-- chosen.signal.map(_.fold("")(_.name)),
              onChange.mapToValue --> (name => Var.set(chosen -> ProgramImport.textLanguages.find(_.name == name), source -> Source.Text)))),
          span(cls := "project-import__detected", aria.live := "polite",
            child.text <-- status.combineWith(labels.detected).map {
              case (Status.Ready(Some(Preview(_, Some(language), _))), detected) => detected.replace("{language}", language.name)
              case _ => ""
            })),
        textArea(cls := "project-import__code", aria.label <-- labels.textHeading, spellCheck := false,
          controlled(value <-- text.signal, onInput.mapToValue --> (typed => Var.set(text -> typed, source -> Source.Text))))),
      div(cls := "project-import__preview", role := "status", aria.live := "polite",
        children <-- status.combineWith(labels.allTexts, conversion, humanLanguage, answer.signal.map(_.associatedLanguage))
          .map((current, texts, conversionTexts, human, target) => previewOf(current, texts, conversionTexts, human, target))),
      div(cls := "project-import__actions",
        L.button(typ := "button", child.text <-- labels.cancel, onClick --> (_ => close())),
        L.button(typ := "button", cls := "project-import__confirm", child.text <-- labels.confirm,
          disabled <-- importable.map(_.isEmpty),
          onClick.compose(_.sample(importable)) --> { imported =>
            imported.foreach(answer.set)
            close()
          })))
  }

  private def preview(request: Request): Future[Option[Preview]] = {
    val allowed = request.libraries
    val target = request.answer.associatedLanguage
    request.source match {
      case Source.Nothing => Future.successful(None)
      case Source.File(name, None) => Future.never
      case Source.File(name, Some(Left(reason))) => Future.successful(Some(Preview(Some(name), None, Left(reason))))
      case Source.File(name, Some(Right(raw))) => Future(Some(Preview(Some(name), None, Right(ProgramImport.plan(raw, allowed, target)))))
      case Source.Text if request.text.trim.isEmpty => Future.successful(None)
      case Source.Text => Future {
        val language = request.chosen.getOrElse(ProgramImport.detect(request.text, target))
        Some(Preview(None, Option.when(request.chosen.isEmpty)(language),
          Right(ProgramImport.plan(ProgramImport.text(request.text, language), allowed, target))))
      }
    }
  }

  private def previewOf(current: Status[Option[Preview]], texts: ProjectImportLabels.Texts, conversion: EvaConversionTexts,
      human: HumanLanguage, target: ProgrammingLanguage): Seq[Element] = current match {
    case Status.Pending => Seq(p(texts.reading))
    case Status.Failed(reason) => Seq(p(cls := "project-import__problem", reason))
    case Status.Ready(None) => Seq(p(texts.empty))
    case Status.Ready(Some(Preview(name, _, Left(reason)))) => Seq(p(cls := "project-import__problem", reason.getInLanguage(human)))
    case Status.Ready(Some(Preview(name, _, Right(plan)))) =>
      val source = p(strong(texts.readFrom.replace("{name}", name.getOrElse("")).replace("{language}", plan.language.name)
        .stripPrefix(": ").capitalize))
      val reading = plan.reading.failure match {
        case Some(failure) => Seq(p(cls := "project-import__problem", failure.message.getInLanguage(human)))
        case None if plan.unsupported.isEmpty => Seq(p(texts.readable))
        case None => Seq(p(texts.unsupported.replace("{count}", plan.unsupported.size.toString)),
          ul(plan.unsupported.map(part => li(s"${part.span.startLine}: ${part.label}"))))
      }
      val libraries = Option.when(plan.notAllowed.nonEmpty)(Seq(p(cls := "project-import__problem", texts.notAllowed),
        ul(plan.notAllowed.toSeq.map(_.structureName.universalInterpretation()).sorted.map(li(_))))).toSeq.flatten
      val changes = Option.when(plan.changes.nonEmpty)(p(cls := "project-import__list", conversion.listed(plan.changes, human))).toSeq
      val converting = plan.conversion match {
        case TargetConversion.Blocked(error, message) => Seq(p(cls := "project-import__problem",
          texts.blocked.replace("{language}", target.name), " ", conversion.describe(EvaConversionFailure(error, message), human)))
        case TargetConversion.WithChanges(found) => Seq(p(cls := "project-import__list", conversion.listed(found, human)))
        case TargetConversion.Lossless => Nil
      }
      val replacing = Option.when(plan.answer.nonEmpty)(p(cls := "project-import__warning", UiIcon.Warning.element, " ", texts.replaces)).toSeq
      (source +: reading) ++ libraries ++ changes ++ converting ++ replacing
  }
}
