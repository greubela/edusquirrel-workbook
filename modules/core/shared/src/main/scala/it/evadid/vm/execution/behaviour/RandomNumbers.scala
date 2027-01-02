package it.evadid.vm.execution.behaviour

/** The random numbers of one run, which its seed decides: an immutable generator (SplitMix64), so that runs with the
  * same seed, and previews computed anew, draw the same numbers. Python draws others from the same seed.
  */
final case class RandomNumbers private(state: Long) {
  /** The next number in [0, 1) and the generator after it. */
  def next: (Double, RandomNumbers) = {
    val advanced = state + 0x9E3779B97F4A7C15L
    val first = (advanced ^ (advanced >>> 30)) * 0xBF58476D1CE4E5B9L
    val second = (first ^ (first >>> 27)) * 0x94D049BB133111EBL
    (((second ^ (second >>> 31)) >>> 11) * math.pow(2, -53), RandomNumbers(advanced))
  }
}

object RandomNumbers {
  /** The seed of a run that names none. */
  private val defaultSeed: Int = 1

  def seeded(seed: Option[Int]): RandomNumbers = RandomNumbers(seed.getOrElse(defaultSeed).toLong)
}
