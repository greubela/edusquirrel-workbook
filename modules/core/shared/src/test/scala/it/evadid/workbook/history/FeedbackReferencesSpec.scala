package it.evadid.workbook.history

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.abstractions.InteractionFormat.{
  EvacuationConstructFloorInteractionFormat, ProgrammingExerciseFormat, SlideshowFormat,
  TextInputWithLlmGradingAndScaffoldingFormat, ThresholdNeuronInteractionFormat
}
import it.evadid.workbook.abstractions.grading.{GradingResult, GradingStatus}
import it.evadid.workbook.interactions.evacuation.EvacuationFloorPlan
import it.evadid.workbook.interactions.gpt.TextInputLlmGrader
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading.ContentForLlmInteraction
import it.evadid.workbook.interactions.neuron.NeuronParameters
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression}
import it.evadid.workbook.interactions.slideshow.SlideshowState
import it.evadid.workbook.serialization.WorkbookElementReference
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite

import java.time.{Instant, LocalDateTime, ZoneOffset}
import scala.collection.immutable.ListMap
import java.util.regex.Pattern

/** Saved feedback refers to its grader and answer instead of copying them. */
class FeedbackReferencesSpec extends FunSuite {
  private val format = TextInputWithLlmGradingAndScaffoldingFormat
  private val time = LocalDateTime.of(2026, 11, 28, 12, 0).toInstant(ZoneOffset.UTC)
  private val criterion = "a long confidential criterion"
  private val grader = TextInputLlmGrader(LanguageMapContentId("spec/task"), None,
    ContentForLlmInteraction(LanguageMapContentId("spec/criterion"), Map.empty))

  test("a saved grading holds the grader's and the answer's references, not their content") {
    val answer = "a long student answer that should be stored once"
    val history = InteractionHistory.empty(format).addState(InteractionState(answer, UpdateImportance.MAJOR, time))
      .addGrading(GradingResult(grader, answer, GradingStatus.Correct, None, None, time))
    val saved = InteractionHistoryJson.fromHistory(format, history).serialized
    assertEquals(saved.split(Pattern.quote(answer), -1).length - 1, 1, "the answer is saved once, in its answer event")
    assert(saved.contains(s"\"GraderReference(${grader.key})\""), saved)
    assert(saved.contains(s"\"StateReference(${history.referenceOf(answer).fingerprint})\""), saved)
    assert(!saved.contains("spec/criterion"), "the grader's definition is not copied")
    val restored = InteractionHistoryJson.deserialize(saved).typedAs(format)
    assertEquals(restored.gradingForState(Seq(grader), answer).graderResultMap(grader).gradingStatus, GradingStatus.Correct)
  }

  test("references are equal for equal answers and differ otherwise; an answer is referenced by its state's JSON") {
    def ref[F <: InteractionFormat](f: F, state: InteractionFormat.State[F]) = InteractionFormat.referenceOf(f, state)

    assertEquals(ref(format, "a"), ref(format, "a"))
    assertNotEquals(ref(format, "a"), ref(format, "b"))
    val program = ProgrammingState.fromRaw("class A {}", Java)
    assertEquals(ref(ProgrammingExerciseFormat, program), ref(ProgrammingExerciseFormat, ProgrammingState.fromRaw("class A {}", Java)))
    assertNotEquals(ref(ProgrammingExerciseFormat, program), ref(ProgrammingExerciseFormat, ProgrammingState.fromRaw("class B {}", Java)))
    assertEquals(ref(ProgrammingExerciseFormat, program).fingerprint,
      ContentIdentity.key(upickle.default.writeJs(program)))
  }

  // Pinned keys, alike on the JVM and in the browser: the SHA-256 of the state's JSON with sorted members, sets in one
  // order and numbers in ECMAScript notation. The events are a set of more than four, in hash order.
  test("an answer's reference is the key of its canonical state JSON, alike on every platform and in every run") {
    val panels = (1 to 6).map(index => WorkbookElementReference(s"panel-$index", Some("ExerciseGroup")))
    val slides = SlideshowState(panels, (0 to 4).map(index => SlideshowState.SlideshowProceededEvent(panels(index), panels(index + 1),
      Instant.parse("2026-11-28T12:00:00Z").plusMillis(1234567L * index))).toSet)
    val floor = EvacuationFloorPlan.sketched("PPP.", ".PPE")
    val neuron = NeuronParameters(Seq(1e-7, 0.1, 12345678.5, -2.5e21, 1.0 / 3), 0.3)
    val program = ProgrammingState.fromRaw("class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}\n",
      Java, Set(KnownDependencies.turtle, KnownDependencies.system, KnownDependencies.fetchText))

    def key[F <: InteractionFormat](f: F, state: InteractionFormat.State[F]) = InteractionFormat.referenceOf(f, state).fingerprint

    assertEquals(key(format, "a"), "sha256:ac8d8342bbb2362d13f0a559a3621bb407011368895164b628a54f7fc33fc43c")
    assertEquals(key(SlideshowFormat, slides), "sha256:dc556108375020daecb4d84c8ac57c7ae7d56a724653ba299ecaf9451f5b265a")
    assertEquals(key(EvacuationConstructFloorInteractionFormat, floor), "sha256:e9faf6d06ce3e2bf7422c6412e5cbff96ca18f82b4e8ab9dc17fe81c256a3832")
    assertEquals(key(ThresholdNeuronInteractionFormat, neuron), "sha256:8e31174670fc32e7fe1946edee9b6aeae470e3ab2951f0f418283af376c43934")
    assertEquals(ContentIdentity.text(upickle.default.writeJs(neuron)),
      """{"threshold":0.3,"weights":[1e-7,0.1,12345678.5,-2.5e+21,0.3333333333333333]}""")
    assertEquals(key(ProgrammingExerciseFormat, program), "sha256:0e2fed948eb25196a6a25c8857131bfe9cffaa800407e40e3d6648c563681fd9")
  }

  test("equal answers built separately are written alike and have equal references") {
    val panels = (1 to 3).map(index => WorkbookElementReference(s"panel-$index", None))
    val slides = SlideshowState(panels, Set.empty).recordTransitionByIndex(0, 1, Instant.EPOCH).recordTransitionByIndex(1, 2, Instant.EPOCH)
    val reordered = SlideshowState(panels, Set.empty).recordTransitionByIndex(1, 2, Instant.EPOCH).recordTransitionByIndex(0, 1, Instant.EPOCH)
    val floor = EvacuationFloorPlan.sketched("PP.", "P.E", "PPP")
    // The same people, numbered and collected the other way round.
    val reorderedFloor = EvacuationFloorPlan.of(floor.spriteMap, floor.floorMap.copy(persons = floor.floorMap.persons.toList
      .sortBy(person => (-person.pos.cPos.y, -person.pos.cPos.x)).zipWithIndex.map((person, id) => person.copy(id = id)).toSet))
    val source = "def f(a: int, b: int, c: int, d: int, e: int):\n    return a + b\n\nprint(f(1, 2, 3, 4, 5))\nforward(10)\n"
    val python = ProgrammingState.fromRaw(source, Python, Set(KnownDependencies.turtle, KnownDependencies.system))
    val blocks = python.toBeExpression
    assert(blocks.expression.subtree.exists { case call: BeFunctionCall => call.parameterValueMap.size == 5; case _ => false })
    // The call's arguments in reverse order, and the libraries listed the other way round.
    val reversedCall = ProgrammingStateBeExpression.of(BeExpression.rewritten(blocks.expression) {
      case call: BeFunctionCall if call.parameterValueMap.size == 5 => call.copy(parameterValueMap = ListMap.from(call.parameterValueMap.toSeq.reverse))
    }, Set(KnownDependencies.system, KnownDependencies.turtle))
    val union = BeDataType.BeUnionAllowedTypes(Set(BeDataType.Int, BeDataType.Numeric))

    def same[F <: InteractionFormat](f: F, one: InteractionFormat.State[F], other: InteractionFormat.State[F]): Unit = {
      assertEquals(one, other)
      val codec = InteractionFormat.codecsFor(f).stateSerializer
      assertEquals(codec.serialize(one), codec.serialize(other))
      assertEquals(InteractionFormat.referenceOf(f, one), InteractionFormat.referenceOf(f, other))
    }

    same(SlideshowFormat, slides, reordered)
    same(EvacuationConstructFloorInteractionFormat, floor, reorderedFloor)
    same(ProgrammingExerciseFormat, python, ProgrammingState.fromRaw(source, Python, Set(KnownDependencies.system, KnownDependencies.turtle)))
    same(ProgrammingExerciseFormat, blocks, reversedCall)
    assertEquals(upickle.default.write[BeDataType](union), upickle.default.write[BeDataType](BeDataType.BeUnionAllowedTypes(Set(BeDataType.Numeric, BeDataType.Int))))
  }

  test("numbers enter a key as ECMAScript writes them") {
    assertEquals(ContentIdentity.text(ujson.Arr(1e-7, 0.1 + 0.2, 1e21, 123456789012.5, 1.5e-7, 1e20, -2.5, 0.000001, 1e300, Double.MinPositiveValue,
      2.0, -0.0, 1e18, 0.25)),
      "[1e-7,0.30000000000000004,1e+21,123456789012.5,1.5e-7,100000000000000000000,-2.5,0.000001,1e+300,5e-324,2,0,1000000000000000000,0.25]")
    assertEquals(ContentIdentity.text(ujson.Obj("b" -> ujson.Arr(ujson.Obj("z" -> 1, "y" -> "é\"")), "a" -> ujson.Null)),
      """{"a":null,"b":[{"y":"é\"","z":1}]}""")
  }

  test("a grading of a grader that is no longer configured is not resolved") {
    val other = grader.copy(exerciseText = LanguageMapContentId("spec/other"))
    val history = InteractionHistory.empty(format).addGrading(GradingResult(other, "a", GradingStatus.Correct, None, None, time))
    assertEquals(history.gradingForState(Seq(grader), "a").graderResultMap(grader).gradingStatus, GradingStatus.NotRequested)
    assertEquals(history.completedGradings(Seq(grader), "a"), Nil)
  }
}
