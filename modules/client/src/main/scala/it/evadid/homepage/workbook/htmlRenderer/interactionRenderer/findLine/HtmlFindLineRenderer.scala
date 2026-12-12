package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.findLine

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.StatementPicking
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{TurtleDrawingGrading, TurtleJsxGraphRenderer}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.findLine.{ChosenStatement, FindLineAnswer, FindLineProgrammingExercise, WrittenStatements}
import it.evadid.workbook.sync.UpdateImportance

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** The drawing with its highlighted line beside the read-only program ([[CodeView]], with Eva's language tabs) whose
  * statements are chosen by clicking their lines: the statement under the pointer is marked, a click saves it as the
  * answer, and the check button grades it ([[it.evadid.workbook.interactions.programming.findLine.FindLineGrader]]).
  * The program shows in the workbook's language where the exercise offers it; written statements come from
  * [[WrittenStatements]], the same that grading reads.
  */
object HtmlFindLineRenderer extends LineBasedRenderingFactory[FindLineProgrammingExercise] {

  override protected def createRendering(fullInfo: FullInfo, e: FindLineProgrammingExercise): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)
    val locked = e.isDisabledState.toAirstreamVar
    val choice = fullInfo.homepage.programmingLanguage
    def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

    // Written off the rendering path, once per shown language; the previous language stays until the next is ready.
    val written: Signal[Option[WrittenStatements]] = choice.signal
      .map(language => if e.languages.contains(language) then language else e.languages.head).distinct
      .flatMapSwitch(language => EventStream.fromFuture(Future(WrittenStatements.of(e.program, language).toOption)))
      .toSignal(None)

    def picking(language: ProgrammingLanguage): Option[StatementPicking] = Some(StatementPicking(
      written.map(found => (line: Int) => found.filter(_.language == language).flatMap(_.statementOn(line))),
      answer.signal.map(_.chosen.filter(_.language == language).map(_.line)),
      line => answer.set(FindLineAnswer(Some(ChosenStatement(language, line)))),
      locked.signal))

    val program = div(cls := "find-line-program",
      p(cls := "find-line-hint", text <-- label(InteractionEditorLabel.FindLineEditor("Hint"))),
      CodeView(written.map(_.map(found => CodeView.Shown.Source(found.language, found.text))), Val(e.languages), choice,
        fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage, SnapCodeEditorConfig(), picking),
      p(cls := "find-line-choice", aria.live := "polite",
        text <-- answer.signal.map(_.chosen).combineWith(label(InteractionEditorLabel.FindLineEditor("Chosen")), label(InteractionEditorLabel.FindLineEditor("NoChoice"))).map {
          case (Some(chosen), template, _) => template.replace("{line}", chosen.line.toString).replace("{language}", chosen.language.name)
          case (None, _, none) => none
        }))

    val scene = Signal.fromFuture(Future(Try(TurtleDrawingGrading.highlightedLineScene(e.drawing, e.lineIndex)).toOption)).map(_.flatten)
    val drawing = div(cls := "find-line-drawing",
      child.maybe <-- scene.combineWith(label(InteractionEditorLabel.FindLineEditor("Drawing"))).map((found, title) => found.map(TurtleJsxGraphRenderer.render(_, title))))

    AtomarLineRendering.cardLine(fullInfo, e, Seq(
      ElementCard(fullInfo, InteractionEditorLabel.FindLineEditor("Drawing"), drawing),
      ElementCard(fullInfo, InteractionEditorLabel.FindLineEditor("Program"), program)))
  }
}
