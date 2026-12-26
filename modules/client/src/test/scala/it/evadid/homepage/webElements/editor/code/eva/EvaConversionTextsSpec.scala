package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.vm.diagnostics.CodeLocation
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.German
import it.evadid.core.datastructures.language.{AppLanguage, MessageText}
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.editor.code.eva.{EvaConversionFailure, EvaConversionTexts, EvaEditorLabels}
import it.evadid.homepage.control.analysis.ProgramAnalyzer.Status
import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.{ConversionChange, ProgrammingStateConverter, Consequence}
import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.vm.conversion.project.ModuleIdPathBased
import it.evadid.vm.conversion.layer.{
  Messages, PipelineDiagnosticKind, PipelineLayer, PipelineStepId, StructureDefinition, StructurePath,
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

  test("a failure reads as the localized cause, its line and the converter's message in the page language") {
    assertEquals(german.describe(EvaConversionFailure(ProgrammingConversionError(ProgrammingConversionKind.Unparsable, Some(3)),
      MessageText.Untranslated("expected ':'"))), "Nicht lesbar (Zeile 3): expected ':'")
    assertEquals(german.describe(EvaConversionFailure(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct, Some(2)), whileElse)),
      "Nicht übertragbar (Zeile 2): Nicht unterstützt: while-else")
    assertEquals(german.describe(EvaConversionFailure(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct),
      MessageText.Untranslated(""))), "Nicht übertragbar")
  }

  test("a language tab is disabled while its conversion is analysed and when it is blocked, warned with its changes") {
    def change(message: String, path: Option[StructurePath]) = ConversionChange(PipelineLayer.Normalized, PipelineStepId("spec"),
      PipelineDiagnosticKind.Message, MessageText.Untranslated(message), path)

    val draw = StructurePath(Vector(StructureDefinition(StructureType.Class, "Main"), StructureDefinition(StructureType.Function, "draw", Some(Vector("int")))))
    assertEquals(german.availability(Status.Pending), Availability.Pending("Wird geprüft …"))
    assertEquals(german.availability(Status.Ready(Consequence.Unchanged)), Availability.Available)
    assertEquals(german.availability(Status.Failed("no worker")), Availability.Available, "a switch then reports its own failure")
    // Blocked: the errors, each at its line where it has one, in the one list format (docs/lookandfeel/messages.md#wording).
    val unreadable = Diagnostic.unreadable("x +;", Some(CodeLocation(ModuleIdPathBased("Main.java"), SourceSpan(30, 34, 4, 4))))
    val unplaced = Diagnostic.unsupported("", None, MessageText.Untranslated("hide"))
    assertEquals(german.availability(Status.Ready(Consequence.Blocked(Vector(unreadable, unplaced)))), Availability.Disabled(
      "Nicht übertragbar:\n• Zeile 4: " + InteractionEditorTexts.messagesIn(German)(unreadable.message) +
        "\n• " + InteractionEditorTexts.messagesIn(German)(unplaced.message)))
    assertEquals(german.switchedTo("Python", 3), "Nach Python gewechselt – Änderungen: 3")
    assertEquals(german.availability(Status.Ready(Consequence.Changes(Vector(change("A loop counts", Some(draw)),
      change("A loop counts", Some(draw)), change("Main moves", Some(StructurePath.moduleCode)), change("Lost", None))))),
      Availability.Warned("Der Wechsel ändert:\n• Main.draw(int): A loop counts\n• Main moves\n• Lost"))
    assertEquals(german.running(Seq(change("x += 2 becomes x = x + 2", Some(draw)))),
      Some("Beim Ausführen wird umgewandelt:\n• Main.draw(int): x += 2 becomes x = x + 2"))
    assertEquals(german.running(Nil), None, "Run warns only where running changes code")
    val located = change("An increment i++ becomes i = i + 1", Some(draw))
      .copy(location = Some(CodeLocation(ModuleIdPathBased("Main.java"), SourceSpan(40, 44, 4, 4))))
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

  test("editors mark a failed conversion's position with its explanation in the page language") {
    val owner = ManualOwner()
    val failure = Var(Option.empty[EvaConversionFailure])
    val labels = EvaEditorLabels.fromContent(id => Val(id.entryKey match {
      case "evaeditor-conversionunsupported" => "Nicht übertragbar"
      case "evaeditor-conversionline" => "Zeile _"
      case other => other
    }), Val(InteractionEditorTexts.messagesIn(German)))
    val diagnostics = EvaTestContext(labels, failure.signal, Val(German)).conversionDiagnostics.observe(using owner)
    assertEquals(diagnostics.now(), Nil)
    failure.set(Some(EvaConversionFailure(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct, Some(2), Some(5)), whileElse)))
    assertEquals(diagnostics.now().map(d => (d.line, d.fromCh, d.toCh, d.severity, d.message)),
      Seq((2, Some(4), Some(5), "error", "Nicht übertragbar (Zeile 2): Nicht unterstützt: while-else")))
    owner.killSubscriptions()
  }
}
