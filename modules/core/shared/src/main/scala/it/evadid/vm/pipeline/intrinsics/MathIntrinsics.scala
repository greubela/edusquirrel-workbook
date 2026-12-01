package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}

/** Numeric functions: `abs`, `max`, `min`, `sqrt`, `random`. Python's `abs`, `max` and `min` are the shared names. */
object MathIntrinsics extends IntrinsicTheme {
  import IntrinsicTheme.shared

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("Math", "abs"), None, None, shared("abs")),
    IntrinsicSpelling(Java, Seq("Math", "max"), None, None, shared("max")),
    IntrinsicSpelling(Java, Seq("Math", "min"), None, None, shared("min")),
    IntrinsicSpelling(Java, Seq("Math", "sqrt"), None, None, shared("sqrt")),
    IntrinsicSpelling(Java, Seq("Math", "random"), None, None, shared("random")),
    IntrinsicSpelling(Python, Seq("math", "sqrt"), None, None, shared("sqrt")),
    IntrinsicSpelling(Python, Seq("random", "random"), None, None, shared("random")))
}
