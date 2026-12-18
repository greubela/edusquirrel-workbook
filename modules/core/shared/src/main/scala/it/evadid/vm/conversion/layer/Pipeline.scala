package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import scala.util.control.NonFatal

/** A chain of steps from `I` to `O`. Atomic steps do the work; every other pipeline composes them, so each
  * transformation has one implementation. Steps never throw: their results carry diagnostics ([[PipelineResult]]).
  * A [[SyncPipeline]] answers on the caller's thread (as editors need while typing); an [[AsyncPipeline]] answers with a
  * `Future`. In Scala.js a `Future` runs later on the same thread: only a worker keeps the UI responsive.
  */
private[conversion] sealed trait Pipeline[I, O] {
  /** The atomic steps, in order. */
  def steps: Vector[PipelineStepInfo]

  /** Names this pipeline's caches in log messages. */
  private[conversion] def logName: String = steps.map(_.id.value).mkString("Pipeline(", " → ", ")")
}

private[conversion] trait SyncPipeline[I, O] extends Pipeline[I, O] {
  self =>
  def apply(input: I): PipelineResult[O]

  def andThen[T](next: SyncPipeline[O, T]): SyncPipeline[I, T] = new SyncPipeline[I, T] {
    override val steps: Vector[PipelineStepInfo] = self.steps ++ next.steps

    override def apply(input: I): PipelineResult[T] = Pipeline.continue(self(input))(next.apply)
  }

  def andThen[T](next: AsyncPipeline[O, T])(using ExecutionContext): AsyncPipeline[I, T] = toAsync.andThen(next)

  /** This pipeline on inputs `adapt` turns into its input, e.g. a text into the one module it is read as; the
    * adaptation is no step of its own.
    */
  def adaptedFrom[J](adapt: J => I): SyncPipeline[J, O] = new SyncPipeline[J, O] {
    override val steps: Vector[PipelineStepInfo] = self.steps

    override def apply(input: J): PipelineResult[O] = self(adapt(input))
  }

  /** This pipeline with its output turned into what `transform` gives, e.g. a read program into the form the API
    * holds; like [[adaptedFrom]], no step of its own.
    */
  def map[T](transform: O => T): SyncPipeline[I, T] = new SyncPipeline[I, T] {
    override val steps: Vector[PipelineStepInfo] = self.steps

    override def apply(input: I): PipelineResult[T] = self(input).map(transform)
  }

  /** This pipeline in a `Future`. A cached pipeline shares its cache with its asynchronous form. */
  def toAsync(using ec: ExecutionContext): AsyncPipeline[I, O] = new AsyncPipeline[I, O] {
    override val steps: Vector[PipelineStepInfo] = self.steps

    override def apply(input: I): Future[PipelineResult[O]] = Future(self(input))
  }

  /** Results kept per input; see [[cachedBy]]. */
  def cached(capacity: Option[Int]): SyncPipeline[I, O] = cachedBy(identity, capacity)

  /** Results kept per `key` of the input, which may be cheaper to hash and compare than the input (a text instead
    * of a tree). Inputs with equal keys share one result. The asynchronous form shares the cache.
    */
  def cachedBy[K](key: I => K, capacity: Option[Int]): SyncPipeline[I, O] = new SyncPipeline[I, O] {
    private val cache = EvaDataCache[Pipeline.Keyed[I, K], PipelineResult[O]](ConsoleLogger(self.logName),
      SyncCacheFunction(keyed => self(keyed.input)), capacity = capacity)
    override val steps: Vector[PipelineStepInfo] = self.steps

    override def apply(input: I): PipelineResult[O] =
      cache.tryLoadingSync(Pipeline.Keyed(input, key(input)))(using ExecutionContext.global).get

    override def toAsync(using ec: ExecutionContext): AsyncPipeline[I, O] = new AsyncPipeline[I, O] {
      override val steps: Vector[PipelineStepInfo] = self.steps

      override def apply(input: I): Future[PipelineResult[O]] = cache.loadAsFuture(Pipeline.Keyed(input, key(input)))
    }
  }
}

private[conversion] trait AsyncPipeline[I, O] extends Pipeline[I, O] {
  self =>
  def apply(input: I): Future[PipelineResult[O]]

  def andThen[T](next: Pipeline[O, T])(using ec: ExecutionContext): AsyncPipeline[I, T] = new AsyncPipeline[I, T] {
    override val steps: Vector[PipelineStepInfo] = self.steps ++ next.steps

    override def apply(input: I): Future[PipelineResult[T]] = self(input).flatMap {
      case PipelineResult.Succeeded(output, warnings) => (next match {
        case sync: SyncPipeline[O, T] => Future.successful(sync(output))
        case async: AsyncPipeline[O, T] => async(output)
      }).map(_.afterWarnings(warnings))
      case failed: PipelineResult.Failed => Future.successful(failed)
    }
  }

  /** Results kept per `key` of the input; inputs with equal keys share one result and running loads are shared. */
  def cachedBy[K](key: I => K, capacity: Option[Int]): AsyncPipeline[I, O] = new AsyncPipeline[I, O] {
    private val cache = EvaDataCache[Pipeline.Keyed[I, K], PipelineResult[O]](ConsoleLogger(self.logName),
      AsyncCacheFunction(keyed => self(keyed.input)), capacity = capacity)
    override val steps: Vector[PipelineStepInfo] = self.steps

    override def apply(input: I): Future[PipelineResult[O]] =
      cache.loadAsFuture(Pipeline.Keyed(input, key(input)))(using ExecutionContext.global)
  }

  def cached(capacity: Option[Int]): AsyncPipeline[I, O] = cachedBy(identity, capacity)
}

private[conversion] object Pipeline {
  /** An atomic step computed on the caller's thread; an exception it throws becomes a failure of the step. */
  def syncFromFunction[I, O](info: PipelineStepInfo)(function: I => StepResult[O]): SyncPipeline[I, O] = new SyncPipeline[I, O] {
    override val steps: Vector[PipelineStepInfo] = Vector(info)

    override def apply(input: I): PipelineResult[O] =
      PipelineResult.of(info, try function(input) catch {
        case NonFatal(error) => StepResult.Failed(PipelineDiagnostic.fromException(error))
      })
  }

  /** An atomic step that answers with a `Future` (a worker request, a fetch); a failed `Future` fails the step. */
  def asyncFromFunction[I, O](info: PipelineStepInfo)(function: I => Future[StepResult[O]])(using ec: ExecutionContext): AsyncPipeline[I, O] =
    new AsyncPipeline[I, O] {
      override val steps: Vector[PipelineStepInfo] = Vector(info)

      override def apply(input: I): Future[PipelineResult[O]] =
        Future.fromTry(Try(function(input))).flatten
          .recover { case NonFatal(error) => StepResult.Failed(PipelineDiagnostic.fromException(error)) }
          .map(PipelineResult.of(info, _))
    }

  /** `pipeline` on each input in order (a program's modules), as one pipeline of its steps: the outputs in input order and
    * each step's diagnostics of all inputs together, in step order, as the step reports them when it reads all inputs at
    * once. The first failing input fails it.
    */
  def each[I, O](pipeline: SyncPipeline[I, O]): SyncPipeline[Vector[I], Vector[O]] = new SyncPipeline[Vector[I], Vector[O]] {
    override val steps: Vector[PipelineStepInfo] = pipeline.steps

    override def apply(inputs: Vector[I]): PipelineResult[Vector[O]] = {
      val results = inputs.map(pipeline.apply)
      results.collectFirst { case failed: PipelineResult.Failed => failed }.getOrElse {
        val diagnostics = results.flatMap(_.warnings)
        val joined = diagnostics.map(_.step).distinct.map(step => StepDiagnostics(step, diagnostics.filter(_.step == step).flatMap(_.diagnostics)))
        PipelineResult.Succeeded(results.flatMap(_.toOption), joined)
      }
    }
  }

  private[conversion] def continue[O, T](result: PipelineResult[O])(next: O => PipelineResult[T]): PipelineResult[T] = result match {
    case PipelineResult.Succeeded(output, warnings) => next(output).afterWarnings(warnings)
    case failed: PipelineResult.Failed => failed
  }

  /** A cache key: equal and hashed by `key` only, carrying the input that computes its result. */
  private[conversion] final class Keyed[I, K](val input: I, val key: K) {
    override def equals(other: Any): Boolean = other match {
      case keyed: Keyed[?, ?] => keyed.key == key
      case _ => false
    }

    override val hashCode: Int = key.##
  }
}
