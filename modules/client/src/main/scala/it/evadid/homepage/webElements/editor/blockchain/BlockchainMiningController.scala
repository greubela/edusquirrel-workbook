package it.evadid.homepage.webElements.editor.blockchain

import com.raquo.laminar.api.L.*
import it.evadid.workbook.interactions.blockchain.TeachingChain

/** Searches in scheduled chunks until a nonce fits, the nonces run out or the search is cancelled; each chunk checks its
  * snapshot, preventing cancelled or stale jobs from writing. */
class BlockchainMiningController(state: Var[TeachingChain], zeros: Int,
    schedule: (() => Unit) => (() => Unit), batchSize: Int = 500) {
  require(batchSize >= 1 && batchSize <= 1000)
  TeachingChain.validateDifficulty(zeros)
  val running = Var(false)
  val attempts = Var(0)
  val message = Var("miningIdle")
  /** Chunks of an earlier job see a newer generation and stop. */
  private val generation = Var(0)
  private val cancelScheduled = Var[() => Unit](() => ())

  def cancel(): Unit = {
    generation.update(_ + 1)
    cancelScheduled.now()()
    cancelScheduled.set(() => ())
    if running.now() then message.set("miningStopped")
    running.set(false)
  }

  def start(index: Int): Unit = {
    require(index >= 0 && index < state.now().blocks.size)
    cancel()
    val job = generation.now()
    attempts.set(0)
    running.set(true)
    message.set("miningRunning")

    def enqueue(snapshot: TeachingChain, startNonce: Int): Unit = {
      cancelScheduled.set(schedule(() => {
        if generation.now() == job && running.now() then {
          if state.now() != snapshot then {
            running.set(false)
            message.set("miningChanged")
          } else {
            val result = snapshot.mine(index, zeros, startNonce, batchSize)
            val updated = snapshot.update(index, snapshot.blocks(index).copy(nonce = result.nonce))
            state.set(updated)
            attempts.update(_ + result.attempts)
            if result.found then {
              running.set(false);
              message.set("miningFound")
            }
            else if result.nextNonce.isEmpty then {
              running.set(false);
              message.set("miningExhausted")
            }
            else enqueue(updated, result.nextNonce.get)
          }
        }
      }))
    }

    enqueue(state.now(), state.now().blocks(index).nonce)
  }
}

object BlockchainMiningController {
  /** The label keys `message` takes. */
  val messages: Seq[String] = Seq("miningIdle", "miningStopped", "miningRunning", "miningChanged", "miningFound", "miningExhausted")
}
