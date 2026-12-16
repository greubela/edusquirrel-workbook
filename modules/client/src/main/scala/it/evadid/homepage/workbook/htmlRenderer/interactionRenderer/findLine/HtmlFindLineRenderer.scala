package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.findLine

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.StatementPicking
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.homepage.webElements.editor.code.SnapEditor.{BlockPicking, SnapCodeEditorConfig}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{TurtleDrawingGrading, TurtleJsxGraphRenderer}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.findLine.{ChosenStatement, FindLineAnswer, FindLineProgrammingExercise, SnapBlockMarks, WrittenStatements}
import it.evadid.workbook.sync.UpdateImportance

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** The drawing with its highlighted line beside the read-only program ([[CodeView]], with Eva's language tabs) whose
  * statements are chosen by clicking their lines, or in Snap their blocks: the statement under the pointer is marked, a
  * click saves it as the answer, and the check button grades it
  * ([[it.evadid.workbook.interactions.programming.findLine.FindLineGrader]]).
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

    def chosenIn(language: ProgrammingLanguage): Signal[Option[Int]] = answer.signal.map(_.chosen.filter(_.language == language).map(_.place))

    def choose(language: ProgrammingLanguage)(place: Int): Unit = answer.set(FindLineAnswer(Some(ChosenStatement(language, place))))

    def picking(language: ProgrammingLanguage): Option[StatementPicking] = Some(StatementPicking(
      written.map(found => (line: Int) => found.collect { case source: WrittenStatements.Source if source.language == language => source }
        .flatMap(_.statementOn(line))),
      chosenIn(language), choose(language), locked.signal))

    val blockPicking = BlockPicking(SnapBlockMarks.numberIn, SnapBlockMarks.withoutMark, chosenIn(SnapLanguage), choose(SnapLanguage), locked.signal)

    val shown = written.map(_.map {
      case source: WrittenStatements.Source => CodeView.Shown.Source(source.language, source.text)
      case blocks: WrittenStatements.Blocks => CodeView.Shown.Blocks(blocks.project)
    })
    val program = div(cls := "find-line-program",
      p(cls := "find-line-hint", text <-- label(InteractionEditorLabel.FindLineEditor("Hint"))),
      CodeView(shown, Val(e.languages), choice, fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage,
        SnapCodeEditorConfig(), picking, Some(blockPicking)),
      p(cls := "find-line-choice", aria.live := "polite",
        text <-- answer.signal.map(_.chosen).combineWith(label(InteractionEditorLabel.FindLineEditor("Chosen")),
          label(InteractionEditorLabel.FindLineEditor("ChosenBlock")), label(InteractionEditorLabel.FindLineEditor("NoChoice"))).map {
          case (Some(chosen), _, block, _) if chosen.language == SnapLanguage => block.replace("{language}", chosen.language.name)
          case (Some(chosen), line, _, _) => line.replace("{line}", chosen.place.toString).replace("{language}", chosen.language.name)
          case (None, _, _, none) => none
        }))

    val scene = Signal.fromFuture(Future(Try(TurtleDrawingGrading.highlightedLineScene(e.drawing, e.lineIndex)).toOption)).map(_.flatten)
    val drawing = div(cls := "find-line-drawing",
      child.maybe <-- scene.combineWith(label(InteractionEditorLabel.FindLineEditor("Drawing"))).map((found, title) => found.map(TurtleJsxGraphRenderer.render(_, title))))

    AtomarLineRendering.cardLine(fullInfo, e, Seq(
      ElementCard(fullInfo, InteractionEditorLabel.FindLineEditor("Drawing"), drawing),
      ElementCard(fullInfo, InteractionEditorLabel.FindLineEditor("Program"), program)))
  }
}
