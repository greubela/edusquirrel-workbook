package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.pixel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.controls.SideTabControls
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{PixelGuessingInteractionFormat, State}
import it.evadid.workbook.interactions.pixel.*

/** A covered picture whose fields open with a click, beside the pictures it can be: those the open fields rule out are
  * grey, and a click on one of the others names it ([docs/lookandfeel/pixel-guessing.md]).
  */
case object PixelGuessingRenderer extends AnswerView.Factory[PixelGuessingInteractionFormat.type, PixelGuessingInteraction] {
  override def answerView(fullInfo: FullInfo, e: PixelGuessingInteraction, answer: AnswerBinding[State[PixelGuessingInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    val rounds = e.secrets.indices

    def solved(answer: PixelGuessingAnswer, round: Int): Boolean = answer.rounds(round).solves(e.secrets(round))

    val shown = Var(rounds.find(!solved(state.now(), _)).getOrElse(0))

    def text(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

    /** Changes the round shown, where that changes anything. */
    def play(change: GuessingRound => GuessingRound): Unit = {
      val changed = e.play(state.now(), shown.now(), change)
      if changed != state.now() then state.set(changed)
    }

    /** What is derived from the answer and the round shown. */
    def ofRound[T](derived: (PixelGuessingAnswer, Int) => T): Signal[T] = state.signal.combineWith(shown.signal).map(derived(_, _)).distinct

    // Not `disabled`, which would take the keyboard focus from a button that is used.
    val unusable = aria.disabled

    def field(at: PixelPosition): HtmlElement = {
      // Whether the pixel is on, none while the field is covered.
      val pixel = ofRound((answer, round) => Option.when(answer.rounds(round).opened.contains(at))(e.secretImage(round).at(at)))
      button(typ := "button", cls := "pixel-cell", cls("pixel-cell--on") <-- pixel.map(_.contains(true)), cls("pixel-cell--covered") <-- pixel.map(_.isEmpty),
        aria.label <-- fullInfo.signals.textSignal(InteractionEditorLabel.PixelEditor("Coordinate"), Seq((at.row + 1).toString, (at.column + 1).toString))
          .combineWith(pixel, text(InteractionEditorLabel.PixelGuessing("Covered"))).map((place, pixel, covered) => s"$place: ${pixel.fold(covered)(PixelGrid.digit)}"),
        child.text <-- pixel.map(_.fold("?")(PixelGrid.digit)),
        unusable <-- ofRound((answer, round) => solved(answer, round) || answer.rounds(round).opened.contains(at)),
        onClick --> (_ => play(_.open(at))))
    }

    def picture(index: Int): HtmlElement = {
      val found = ofRound((answer, round) => solved(answer, round) && e.secrets(round) == index)
      val wrong = ofRound((answer, round) => answer.rounds(round).guesses.contains(index) && e.secrets(round) != index)
      button(typ := "button", cls := "pixel-guess", cls("pixel-guess--found") <-- found, cls("pixel-guess--wrong") <-- wrong,
        unusable <-- ofRound((answer, round) => solved(answer, round) || !e.possible(answer, round).contains(index)),
        PixelGrid.small(e.pictures(index).image),
        span(child.text <-- text(e.pictures(index).label).combineWith(found, wrong).map((name, found, wrong) =>
          if found then s"✓ $name" else if wrong then s"✗ $name" else name)),
        onClick.filter(_ => e.possible(state.now(), shown.now()).contains(index)) --> (_ => play(_.guess(index))))
    }

    val status = ofRound((answer, round) => (solved(answer, round), answer.rounds(round).fields(e.secrets(round)), e.possible(answer, round)))
      .combineWith(text(InteractionEditorLabel.PixelGuessing("Open")), text(InteractionEditorLabel.PixelGuessing("Solved")), Signal.combineSeq(e.pictures.map(picture => text(picture.label))))
      .map((solved, fields, possible, open, done, names) =>
        if solved then done.filledIn(possible.map(names) :+ fields.toString) else open.filledIn(Seq(fields.toString, possible.size.toString)))

    AnswerView.Inline(div(cls := "workbook-interaction pixel-guessing",
      div(cls := "pixel-guessing__rounds", role := "group", aria.label <-- text(InteractionEditorLabel.PixelGuessing("Rounds")),
        SideTabControls.Choices.named[Int](rounds, round => text(InteractionEditorLabel.PixelGuessing("Round")).combineWith(state.signal.map(solved(_, round)).distinct)
          .map((name, done) => name.filledIn(Seq((round + 1).toString)) + (if done then " ✓" else "")), shown.signal, shown.set).buttons),
      div(cls := "pixel-canvases",
        PixelGrid(e.rows, e.columns, text(InteractionEditorLabel.PixelGuessing("Secret")), field),
        div(cls := "pixel-guesses", role := "group", aria.label <-- text(InteractionEditorLabel.PixelGuessing("Pictures")), e.pictures.indices.map(picture))),
      p(cls := "pixel-feedback", role := "status", child.text <-- status)))
  }
}
