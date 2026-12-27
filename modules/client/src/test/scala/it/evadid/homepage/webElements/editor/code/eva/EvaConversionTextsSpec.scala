package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.vm.diagnostics.CodeLocation
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.German
import it.evadid.core.datastructures.language.{AppLanguage, MessageText}
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.editor.code.eva.{EvaConversionTexts, EvaEditorLabels}
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.conversion.{ConversionChange, ProgrammingStateConverter, Consequence}
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind, UnsupportedReason}
import it.evadid.vm.conversion.project.ModuleIdPathBased
import it.evadid.vm.conversion.layer.{
  Messages, PipelineLayer, PipelineStepId, StructureDefinition, StructurePath,
  StructureType
}
import it.evadid.vm.conversion.layer.{SourceSpan}
import munit.FunSuite
import it.evadid.homepage.webElements.editor.code.eva
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.homepage.webElements.InteractionEditorTexts

class EvaConversionTextsSpec extends FunSuite {
  private val german = EvaConversionTexts("Nicht lesbar", "Nicht übertragbar", "Zeile _", "Mit Änderungen:", "Wird geprüft …",
    "Der Wechsel ändert:", "Beim Ausführen wird umgewandelt:", InteractionEditorTexts.messagesIn(German),
    "Nicht übertragbar:", "Nach _ gewechselt – Änderungen: _")

  private val whileElse = Messages.notSupported(MessageText.Untranslated("while-else"))

  /** A place on `line` of Main.java. */
  private def onLine(line: Int) = Some(CodeLocation(ModuleIdPathBased("Main.java"), SourceSpan(0, 0, line, line)))

  private val whileElseFailure = Diagnostic.failure(DiagnosticKind.Unsupported(UnsupportedReason.Construct("while-else")), whileElse, onLine(2))

  test("a failure reads as the localized cause, its line and the converter's message in the page language") {
    assertEquals(german.describe(Diagnostic.failure(DiagnosticKind.Unreadable, MessageText.Untranslated("expected ':'"), onLine(3))),
      "Nicht lesbar (Zeile 3): expected ':'")
    assertEquals(german.describe(whileElseFailure), "Nicht übertragbar (Zeile 2): Nicht unterstützt: while-else")
    assertEquals(german.describe(Diagnostic.failure(DiagnosticKind.Notice, MessageText.Untranslated(""))), "Nicht übertragbar")
  }

  test("a language tab is disabled while its conversion is analysed and when it is blocked, warned with its changes") {
    def change(message: String, path: Option[StructurePath]) = ConversionChange(PipelineLayer.Normalized, PipelineStepId("spec"),
      Diagnostic.notice(MessageText.Untranslated(message)), path)

    val draw = StructurePath(Vector(StructureDefinition(StructureType.Class, "Main"), StructureDefinition(StructureType.Function, "draw", Some(Vector("int")))))
    assertEquals(german.availability(Loadable.Pending), Availability.Pending("Wird geprüft …"))
    assertEquals(german.availability(Loadable.Ready(Consequence.Unchanged)), Availability.Available)
    assertEquals(german.availability(Loadable.unavailable("no worker")), Availability.Available, "a switch then reports its own failure")
    // Blocked: the errors, each at its line where it has one, in the one list format (docs/lookandfeel/messages.md#wording).
    val unreadable = Diagnostic.unreadable("x +;", Some(CodeLocation(ModuleIdPathBased("Main.java"), SourceSpan(30, 34, 4, 4))))
    val unplaced = Diagnostic.unsupported("", None, UnsupportedReason.Construct("hide"))
    assertEquals(german.availability(Loadable.Ready(Consequence.Blocked(Vector(unreadable, unplaced)))), Availability.Disabled(
      "Nicht übertragbar:\n• Zeile 4: " + InteractionEditorTexts.messagesIn(German)(unreadable.message) +
        "\n• " + InteractionEditorTexts.messagesIn(German)(unplaced.message)))
    assertEquals(german.switchedTo("Python", 3), "Nach Python gewechselt – Änderungen: 3")
    assertEquals(german.availability(Loadable.Ready(Consequence.Changes(Vector(change("A loop counts", Some(draw)),
      change("A loop counts", Some(draw)), change("Main moves", Some(StructurePath.moduleCode)), change("Lost", None))))),
      Availability.Warned("Der Wechsel ändert:\n• Main.draw(int): A loop counts\n• Main moves\n• Lost"))
    assertEquals(german.running(Seq(change("x += 2 becomes x = x + 2", Some(draw)))),
      Some("Beim Ausführen wird umgewandelt:\n• Main.draw(int): x += 2 becomes x = x + 2"))
    assertEquals(german.running(Nil), None, "Run warns only where running changes code")
    val unlocated = change("An increment i++ becomes i = i + 1", Some(draw))
    val located = unlocated.copy(diagnostic = unlocated.diagnostic.copy(location = Some(CodeLocation(ModuleIdPathBased("Main.java"), SourceSpan(40, 44, 4, 4)))))
    assertEquals(german.running(Seq(located), found => Option.when(found == located)("n++")),
      Some("Beim Ausführen wird umgewandelt:\n• Main.draw(int), Zeile 4: n++ – An increment i++ becomes i = i + 1"),
      "a located change names its line and quotes the code it changes")
  }

  test("a run's changes quote the code of the analysed answer they change") {
    val source = "public class Main {\n  public static void main(String[] args) {\n    int n = 0;\n    n++;\n    int i = 0;\n" +
      "    while (i < 3) {\n      i = i + 1;\n    }\n  }\n}"
    val state = ProgrammingStateTextBased.fromRaw(source,
      AppLanguage.Java)
    val analysed = eva.EvaConversionController.Analysed(state,
      ProgrammingStateConverter.conversionAnalysis(state, Seq(AppLanguage.Python)))
    assertEquals(analysed.running.map(analysed.code), Vector(Some("n++;"), Some("while (i < 3) {")))
    assertEquals(german.running(analysed.running, analysed.code).map(_.linesIterator.drop(1).map(_.takeWhile(_ != '–')).toSeq),
      Some(Seq("• Main.main(String[]), Zeile 4: n++; ", "• Main.main(String[]), Zeile 6: while (i < 3) { ")))
  }

  test("a failed conversion is explained in the page language, for the editors to mark at its place") {
    val owner = ManualOwner()
    val failure = Var(Option.empty[Diagnostic])
    val labels = EvaEditorLabels.fromContent(id => Val(id.entryKey match {
      case "evaeditor-conversionunsupported" => "Nicht übertragbar"
      case "evaeditor-conversionline" => "Zeile _"
      case other => other
    }), Val(InteractionEditorTexts.messagesIn(German)))
    val explained = EvaTestContext(labels, failure.signal, Val(German)).conversionFailure.observe(using owner)
    assertEquals(explained.now(), None)
    failure.set(Some(whileElseFailure))
    assertEquals(explained.now(), Some(whileElseFailure -> "Nicht übertragbar (Zeile 2): Nicht unterstützt: while-else"))
    owner.killSubscriptions()
  }
}
