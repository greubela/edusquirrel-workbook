package it.evadid.vm.conversion.snapcode

import it.evadid.vm.diagnostics.UnsupportedReason

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.diagnostics.DiagnosticKind

import it.evadid.vm.conversion.snapcode.TurtleStitchProgramModel.*
import it.evadid.vm.conversion.{Pipelines, ProgrammingStateConverter, Consequence}
import it.evadid.vm.conversion.layer.{PatternId, PipelineDiagnostic, PipelineDiagnosticKind, PipelineLayer, PipelineResult}
import it.evadid.vm.conversion.layer.Phase
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured}
import munit.FunSuite
import scala.compiletime.testing.typeCheckErrors
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.errors.ProgrammingConversionKind
import it.evadid.core.datastructures.language.MapTexts.getInLanguage
import it.evadid.core.datastructures.language.MapTexts.english

class SnapPhasesSpec extends FunSuite {
  private def source(block: String) = ProgrammingStateSnapStructured.fromRaw(
    s"""<script><block s="receiveGo"/>$block</script>""", KnownDependencies.libraries)

  test("syntax and normalization retain unsupported native blocks; adjustment owns the rejection") {
    val state = source("<block s=\"hide\"/>")
    val parsed = SnapFrontend.parse((state.model, state.metaInformation)).toOption.get
    val normalized = SnapFrontend.normalize(parsed).toOption.get
    assertEquals(normalized.project, parsed.project)
    assert(parsed.project.allBlocks.exists { case PrimitiveBlock(Some("hide"), _, _, _) => true; case _ => false })
    SnapFrontend.adjust(normalized) match {
      case PipelineResult.Failed(step, error, _) =>
        assertEquals(step.id.value, "snap-adjust-unsupported")
        assert(error.toConversionException.getMessage.contains("hide"))
      case other => fail(s"Expected support failure, got $other")
    }
  }

  test("malformed supported reporters fail during adjustment instead of throwing in lowering") {
    for block <- Seq("<block s=\"reportLetter\"><l>1</l></block>",
      "<block s=\"reportMonadic\"><l>sin</l><l>2</l></block>",
      "<block s=\"reportRandom\"><list><l>1</l><l>2</l></list></block>",
      "<block s=\"reportListAttribute\"><l>rank</l><list/></block>") do {
      Pipelines.snapDocumentToBe((source(block).model, source(block).metaInformation)) match {
        case PipelineResult.Failed(step, _, _) => assertEquals(step.id.value, "snap-adjust-unsupported")
        case other => fail(s"Expected adjustment failure, got $other")
      }
    }
  }

  test("attribute and monadic menu names retain their whitespace-tolerant reading") {
    for block <- Seq("<block s=\"reportMonadic\"><l> sqrt </l><l>4</l></block>",
      "<block s=\"reportTextAttribute\"><l> length </l><l>text</l></block>",
      "<block s=\"reportListAttribute\"><l> length </l><list><l>1</l></list></block>") do {
      val state = source(block)
      val read = SnapFrontend.parse((state.model, state.metaInformation)).toOption.get
      assert(SnapFrontend.normalize.andThen(SnapFrontend.adjust)(read).toOption.nonEmpty)
    }
  }

  test("a command in a value slot is rejected by adjustment") {
    val state = source("<block s=\"forward\"><block s=\"doSetVar\"><l>x</l><l>1</l></block></block>")
    Pipelines.snapDocumentToBe((state.model, state.metaInformation)) match {
      case PipelineResult.Failed(step, _, _) => assertEquals(step.id.value, "snap-adjust-unsupported")
      case other => fail(s"Expected adjustment failure, got $other")
    }
  }

  test("frontend order is checked by the types") {
    assert(typeCheckErrors(
      """it.evadid.vm.conversion.snapcode.SnapFrontend.lower(
      it.evadid.vm.conversion.snapcode.SnapProgram.fromProject(it.evadid.vm.conversion.snapcode.TurtleStitchProgramModel.Project()))""").nonEmpty)
    assert(typeCheckErrors(
      """it.evadid.vm.conversion.snapcode.SnapFrontend.adjust(
      it.evadid.vm.conversion.snapcode.SnapProgram.fromProject(it.evadid.vm.conversion.snapcode.TurtleStitchProgramModel.Project()))""").nonEmpty)
  }

  test("the reading route lists every frontend phase once, each layer's patterns as their own steps") {
    assertEquals(Pipelines.snapDocumentToBe.steps.map(_.id.value).take(8),
      Vector("snap-syntax", "snap-normalize", "snap-variable-getter", "snap-intrinsic-helper-definitions", "snap-timed-speech",
        "snap-comparison-chain", "snap-adjust-unsupported", "snap-lowering"))
  }

  private def read(blocks: String) = {
    val state = source(blocks)
    Pipelines.snapDocumentToBe((state.model, state.metaInformation))
  }

  /** The patterns a reading applied, by id, with their English messages. */
  private def applied(result: PipelineResult[?]): Vector[(String, String)] =
    result.diagnostics.collect { case diagnostic@PipelineDiagnostic(_, None, _, _, PipelineDiagnosticKind.AppliedPattern(id, _)) =>
      id.value -> diagnostic.english
    }

  test("timed speech says and thinks without its duration, reported once per block on the Adjusted layer") {
    val result = read("<block s=\"doSayFor\"><l>hi</l><l>2</l></block><block s=\"doThinkFor\"><l>hm</l><l>1</l></block>")
    assertEquals(applied(result).filter(_._1 == "snap-timed-speech"), Vector(
      "snap-timed-speech" -> "'say … for … secs' becomes 'say …'; its duration is dropped.",
      "snap-timed-speech" -> "'think … for … secs' becomes 'think …'; its duration is dropped."))
    assertEquals(result.byLayer.find(_._1 == PipelineLayer.Adjusted).toVector.flatMap(_._2.map(_.step.id.value)), Vector("snap-timed-speech"))
    assertEquals(result.failure, None)
  }

  test("a variable reporter naming its variable is read as the variable block") {
    val result = read("<block s=\"forward\"><block s=\"reportGetVar\"><l>steps</l></block></block>")
    assertEquals(applied(result), Vector("snap-variable-getter" -> "reportGetVar steps becomes the variable block steps."))
    assertEquals(result.failure, None)
  }

  test("the writer's helper definitions are dropped while reading, each reported by its block") {
    val python = ProgrammingState.fromRaw("print(\" a \".strip())\n",
      AppLanguage.Python, KnownDependencies.libraries)
    val state = ProgrammingStateSnapStructured.fromRaw(python.toSnapXml, KnownDependencies.libraries)
    val result = Pipelines.snapDocumentToBe((state.model, state.metaInformation))
    assertEquals(applied(result).filter(_._1 == "snap-intrinsic-helper-definitions"), Vector("snap-intrinsic-helper-definitions" ->
      "The definition of the helper block 'text trim %'text'' is dropped; its calls are the operation."))
    assertEquals(result.failure, None)
  }

  test("every unsupported block is reported with its reason, and the failure names them all in each language") {
    read("<block s=\"reportMonadic\"><l>sin</l><l>2</l></block><block s=\"reportRandom\"><list><l>1</l><l>2</l></list></block>") match {
      case failed@PipelineResult.Failed(step, error, warnings) =>
        assertEquals(step.id.value, "snap-adjust-unsupported")
        val reasons = Vector("Snap's function reporter needs a chosen function; only 'abs of', 'id of', 'neg of', 'sqrt of' and 'floor of' a quotient have a translation.", "Snap random needs two bounds.")
        assertEquals(applied(failed), reasons.map(reason => "snap-unsupported-block" -> s"Not supported: $reason"))
        assertEquals(error.english, s"Not supported: ${reasons.mkString(" ")}")
        assertEquals(error.message.getInLanguage(AppLanguage.German), "Nicht unterstützt: Snaps Funktionsblock braucht eine gewählte Funktion; " +
          "nur 'abs of', 'id of', 'neg of', 'sqrt of' und „floor of“ eines Quotienten haben eine Übersetzung. Snaps Zufallsblock braucht zwei Grenzen.")
        assertEquals(error.conversion.map(_.kind), Some(ProgrammingConversionKind.UnsupportedConstruct))
      case other => fail(s"Expected adjustment failure, got $other")
    }
  }

  test("converting a Snap project carries its reading's changes; an unsupported one is blocked with its reason in each language") {
    val timed = ProgrammingStateSnapStructured.fromRaw(
      "<script><block s=\"receiveGo\"/><block s=\"doSayFor\"><l>hi</l><l>2</l></block></script>", KnownDependencies.libraries)
    ProgrammingStateConverter.conversionAnalysis(timed, Seq(AppLanguage.Python))
      .targets.values.head match {
      case Consequence.Changes(changes) =>
        assert(changes.exists(change => change.kind == PipelineDiagnosticKind.AppliedPattern(PatternId("snap-timed-speech"), relevant = true) &&
          change.layer == PipelineLayer.Adjusted && change.location.isEmpty), changes)
      case other => fail(s"timed speech converts with its change: $other")
    }
    val hidden = ProgrammingStateSnapStructured.fromRaw("<script><block s=\"receiveGo\"/><block s=\"hide\"/></script>", KnownDependencies.libraries)
    ProgrammingStateConverter.conversionAnalysis(hidden, Seq(AppLanguage.Python))
      .targets.values.head match {
      case Consequence.Blocked(Vector(error)) =>
        // Snap has no text: the failure is the one error, without a place.
        assertEquals((error.kind, error.location.isDefined), (DiagnosticKind.Unsupported, false))
        assertEquals(error.message.getInLanguage(AppLanguage.German), "Nicht unterstützte Snap-Blöcke: hide")
      case other => fail(s"hide blocks the conversion: $other")
    }
  }

  test("an assignment breaking a type constraint is an unsupported part with its reason, once lowering has inferred types") {
    val java = ProgrammingState.fromRaw(
      "class Main { static void main(String[] args) { draw(); } static void draw() { int remaining = 2; Turtle.forward(remaining); } }",
      AppLanguage.Java, KnownDependencies.libraries)
    val edited = java.toSnapXml.replace("<l>remaining</l><l>2</l>", "<l>remaining</l><l>1.5</l>")
    val state = ProgrammingStateSnapStructured.fromRaw(edited, KnownDependencies.libraries)
    ProgrammingStateConverter.conversionAnalysis(state, Seq(AppLanguage.Python)).targets.values.head match {
      case Consequence.Blocked(errors) =>
        assert(errors.exists(error => error.kind == DiagnosticKind.Unsupported &&
          error.message.getInLanguage(AppLanguage.German).startsWith(UnsupportedReason.WholeNumberVariable.text.getInLanguage(AppLanguage.German))),
          errors.map(_.message.getInLanguage(AppLanguage.German)))
      case other => fail(s"the broken constraint blocks the conversion: $other")
    }
  }

}
