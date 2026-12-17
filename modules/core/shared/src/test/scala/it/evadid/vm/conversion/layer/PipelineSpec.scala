package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import munit.FunSuite

import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.{ExecutionContext, Future}

class PipelineSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def info(id: String) = PipelineStepInfo(PipelineStepId(id), PipelineLayer.Raw, LanguageMap.universalMap(id))

  private def warning(text: String) = PipelineDiagnostic(LanguageMap.universalMap(text))

  private val length = Pipeline.syncFromFunction(info("length"))((text: String) =>
    StepResult.Succeeded(text.length, Vector(warning("counted"))))
  private val half = Pipeline.syncFromFunction(info("half"))((value: Int) =>
    if value % 2 == 0 then StepResult.Succeeded(value / 2) else StepResult.Failed(warning("odd"), Vector(warning("checked"))))

  test("a composition runs its steps in order and keeps each step's warnings") {
    val pipeline = length.andThen(half)
    assertEquals(pipeline.steps.map(_.id.value), Vector("length", "half"))
    assertEquals(pipeline("abcd"), PipelineResult.Succeeded(2, Vector(StepDiagnostics(info("length"), Vector(warning("counted"))))))
  }

  test("a failing step stops the composition and names itself, after earlier warnings") {
    assertEquals(length.andThen(half)("abc"), PipelineResult.Failed(info("half"), warning("odd"), Vector(
      StepDiagnostics(info("length"), Vector(warning("counted"))),
      StepDiagnostics(info("half"), Vector(warning("checked"))))))
  }

  test("an exception becomes a failure of its step") {
    val throwing = Pipeline.syncFromFunction[String, Int](info("throwing"))(_ => throw IllegalStateException("broken"))
    throwing("x") match {
      case PipelineResult.Failed(step, error, _) =>
        assertEquals(step, info("throwing"))
        assertEquals(error.message, LanguageMap.universalMap[HumanLanguage]("broken"))
        assert(error.cause.nonEmpty)
      case other => fail(s"expected a failure, got $other")
    }
  }

  test("a cached step computes each key once, also for its asynchronous form") {
    val calls = AtomicInteger()
    val counted = Pipeline.syncFromFunction(info("counted"))((text: String) => {
        calls.incrementAndGet();
        StepResult.Succeeded(text.length)
      })
      .cachedBy(_.trim, Some(8))
    assertEquals(counted(" ab ").toOption, Some(4))
    assertEquals(counted("ab").toOption, Some(4), "an equal key reuses the result")
    counted.toAsync("ab").map { result =>
      assertEquals(result.toOption, Some(4))
      assertEquals(calls.get(), 1)
    }
  }

  test("synchronous and asynchronous steps compose into an asynchronous pipeline") {
    val doubled = Pipeline.asyncFromFunction(info("doubled"))((value: Int) => Future.successful(StepResult.Succeeded(value * 2)))
    val failing = Pipeline.asyncFromFunction[Int, Int](info("failing"))(_ => Future.failed(IllegalStateException("offline")))
    for {
      composed <- length.andThen(doubled).andThen(half)("abc")
      failed <- length.andThen(failing)("abc")
    } yield {
      assertEquals(composed.toOption, Some(3))
      assertEquals(composed.warnings.map(_.step.id.value), Vector("length"))
      assertEquals(failed.asInstanceOf[PipelineResult.Failed].step, info("failing"))
    }
  }

  test("a cached asynchronous step shares running loads") {
    val calls = AtomicInteger()
    val slow = Pipeline.asyncFromFunction(info("slow"))((value: Int) => Future {
        calls.incrementAndGet();
        StepResult.Succeeded(value + 1)
      })
      .cached(Some(4))
    slow(1).zip(slow(1)).map { (first, second) =>
      assertEquals((first.toOption, second.toOption), (Some(2), Some(2)))
      assertEquals(calls.get(), 1)
    }
  }
}
