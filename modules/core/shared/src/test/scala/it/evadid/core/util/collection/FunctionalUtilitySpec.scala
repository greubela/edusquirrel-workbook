package it.evadid.core.util.collection

import it.evadid.core.datastructures.state.State
import munit.FunSuite

class FunctionalUtilitySpec extends FunSuite {
  test("dependency results are calculated once even when shared by several callers") {
    val calls = State(Map.empty[Int, Int].withDefaultValue(0))
    val fibonacci = FunctionalUtility.withCacheAndResolvedDependencies[Int, Int] { (n, resolve) =>
      calls.update(counts => counts.updated(n, counts(n) + 1))
      if (n < 2) n else resolve(n - 1) + resolve(n - 2)
    }
    assertEquals(fibonacci(8), 21)
    assertEquals(fibonacci(7), 13)
    assertEquals(calls.now().values.toList.distinct, List(1))
  }

  test("a failed dependency calculation can be retried") {
    val fail = State(true)
    val expected = new IllegalArgumentException("temporary")
    val resolve = FunctionalUtility.withCacheAndResolvedDependencies[Int, Int] { (n, dependency) =>
      if (n == 0 && fail.now()) throw expected
      if (n == 0) 10 else dependency(n - 1) + 1
    }
    assert(intercept[IllegalArgumentException](resolve(2)) eq expected)
    fail.set(false)
    assertEquals(resolve(2), 12)
  }

  test("cycles are diagnosed without poisoning later calculations") {
    val resolve = FunctionalUtility.withCacheAndResolvedDependencies[Int, Int] { (n, dependency) =>
      if (n < 2) dependency(1 - n) else n
    }
    val error = intercept[IllegalStateException](resolve(0))
    assert(error.getMessage.contains("Cyclic dependency"))
    assertEquals(resolve(3), 3)
    assert(intercept[IllegalStateException](resolve(1)).getMessage.contains("Cyclic dependency"))
  }
}
