package it.evadid.homepage.webElements.editor.blockchain

import com.raquo.laminar.api.L.*
import it.evadid.workbook.interactions.blockchain.TeachingChain

/** Searches in scheduled chunks until a nonce fits, the nonces run out or the search is cancelled; each chunk checks that
  * its search is still the running one and that the chain is still its snapshot, so cancelled or stale chunks write
  * nothing. */
class BlockchainMiningController(state: Var[TeachingChain], zeros: Int,
    schedule: (() => Unit) => Unit, batchSize: Int = 500) {

  import BlockchainMiningController.Search

  require(batchSize >= 1 && batchSize <= 1000)
  TeachingChain.validateDifficulty(zeros)
  private val search = Var(Search(job = 0, running = false, attempts = 0, message = "miningIdle"))

  /** The search's state for the view. */
  val status: StrictSignal[Search] = search.signal

  def cancel(): Unit = search.update(current => current.copy(job = current.job + 1, running = false,
    message = if current.running then "miningStopped" else current.message))

  def start(index: Int): Unit = {
    require(index >= 0 && index < state.now().blocks.size)
    search.update(current => Search(job = current.job + 1, running = true, attempts = 0, message = "miningRunning"))
    val job = search.now().job

    def stop(message: String): Unit = search.update(_.copy(running = false, message = message))

    def enqueue(snapshot: TeachingChain, startNonce: Int): Unit = schedule(() =>
      if search.now().job == job && search.now().running then {
        if state.now() != snapshot then stop("miningChanged")
        else {
          val result = snapshot.mine(index, zeros, startNonce, batchSize)
          val updated = snapshot.update(index, snapshot.blocks(index).copy(nonce = result.nonce))
          state.set(updated)
          search.update(current => current.copy(attempts = current.attempts + result.attempts))
          if result.found then stop("miningFound")
          else result.nextNonce.fold(stop("miningExhausted"))(enqueue(updated, _))
        }
      })

    enqueue(state.now(), state.now().blocks(index).nonce)
  }
}

object BlockchainMiningController {
  /** A search: `job` counts the searches started or cancelled, so that chunks of an earlier one stop; `message` is a
    * label key of [[messages]]. */
  final case class Search(job: Int, running: Boolean, attempts: Int, message: String)

  /** The label keys `message` takes. */
  val messages: Seq[String] = Seq("miningIdle", "miningStopped", "miningRunning", "miningChanged", "miningFound", "miningExhausted")
}
