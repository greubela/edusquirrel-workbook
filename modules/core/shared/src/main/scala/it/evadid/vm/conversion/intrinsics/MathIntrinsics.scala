package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralOperator

/** Numeric functions: `abs`, `max`, `min`, `sqrt`, `random`. Python's `abs`, `max` and `min` are the shared names. */
private[vm] object MathIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.{call, shared}

  val integerPreserving: Set[BeIntrinsic] = Set(BeIntrinsic.Absolute, BeIntrinsic.Maximum, BeIntrinsic.Minimum)

  override val definitions = Seq(
    IntrinsicTheme.function("pi", Nil, BeDataType.Numeric, BeIntrinsic.Pi),
    IntrinsicTheme.function("round_half_up", Seq("value" -> BeDataType.Numeric), BeDataType.Int, BeIntrinsic.RoundHalfUp),
    IntrinsicTheme.function("randint", Seq("start" -> BeDataType.Int, "end" -> BeDataType.Int), BeDataType.Int, BeIntrinsic.RandomInteger))

  override val fields: Seq[IntrinsicField] = Seq(
    IntrinsicField(Java, Seq("Math", "PI"), Seq("pi")),
    IntrinsicField(Python, Seq("math", "pi"), Seq("pi")),
    IntrinsicField(Python, Seq("pi"), Seq("pi")))

  /** Python's `round` rounds half to even, unlike the shared `round_half_up`; the rest of its `math` and `random`
    * modules has no shared meaning.
    */
  override val unsupported: Seq[UnsupportedCall] = Seq(
    UnsupportedCall(Python, Seq("round")),
    UnsupportedCall(Python, Seq("math"), wholeModule = true),
    UnsupportedCall(Python, Seq("random"), wholeModule = true))

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("Math", "round"), Some(1), None, shared(BeIntrinsic.RoundHalfUp)),
    IntrinsicSpelling(Java, Seq("WorkbookHelper", "randomBetween"), Some(2), Some("WorkbookHelper"), shared(BeIntrinsic.RandomInteger)),
    IntrinsicSpelling(Python, Seq("random", "randint"), Some(2), None, shared(BeIntrinsic.RandomInteger)),
    IntrinsicSpelling(Python, Seq("randint"), Some(2), None, shared(BeIntrinsic.RandomInteger)),
    IntrinsicSpelling(Python, Seq("math", "floor"), Some(1), None, IntrinsicMeaning(BeIntrinsic.RoundHalfUp) {
      case Seq(E.Binary(NeutralOperator.Plus, value, E.Literal("0.5"))) => Some(call(BeIntrinsic.RoundHalfUp, value))
      case _ => None
    }),
    IntrinsicSpelling(Java, Seq("Math", "abs"), None, None, shared(BeIntrinsic.Absolute)),
    IntrinsicSpelling(Java, Seq("Math", "max"), None, None, shared(BeIntrinsic.Maximum)),
    IntrinsicSpelling(Java, Seq("Math", "min"), None, None, shared(BeIntrinsic.Minimum)),
    IntrinsicSpelling(Java, Seq("Math", "sqrt"), None, None, shared(BeIntrinsic.SquareRoot)),
    IntrinsicSpelling(Java, Seq("Math", "random"), None, None, shared(BeIntrinsic.Random)),
    IntrinsicSpelling(Python, Seq("math", "sqrt"), None, None, shared(BeIntrinsic.SquareRoot)),
    IntrinsicSpelling(Python, Seq("random"), Some(0), None, shared(BeIntrinsic.Random)),
    IntrinsicSpelling(Python, Seq("random", "random"), None, None, shared(BeIntrinsic.Random)),
    IntrinsicSpelling(ArduinoC, Seq("abs"), Some(1), None, shared(BeIntrinsic.Absolute)),
    IntrinsicSpelling(ArduinoC, Seq("max"), Some(2), None, shared(BeIntrinsic.Maximum)),
    IntrinsicSpelling(ArduinoC, Seq("min"), Some(2), None, shared(BeIntrinsic.Minimum)),
    IntrinsicSpelling(ArduinoC, Seq("sqrt"), Some(1), None, shared(BeIntrinsic.SquareRoot)),
    // Snap's `round`, `pick random` (both bounds included) and the menu of `sqrt of`.
    IntrinsicSpelling(SnapLanguage, Seq("reportRound"), Some(1), None, shared(BeIntrinsic.RoundHalfUp)),
    IntrinsicSpelling(SnapLanguage, Seq("reportRandom"), Some(2), None, shared(BeIntrinsic.RandomInteger)),
    IntrinsicSpelling(SnapLanguage, Seq("reportMonadic"), Some(1), None, shared(BeIntrinsic.SquareRoot), options = Seq("sqrt")),
    IntrinsicSpelling(SnapLanguage, Seq("reportMonadic"), Some(1), None, shared(BeIntrinsic.Absolute), options = Seq("abs")),
    // Arduino's `random(a, b)` leaves out its upper bound.
    IntrinsicSpelling(ArduinoC, Seq("random"), Some(2), None, IntrinsicMeaning(BeIntrinsic.RandomInteger) {
      case Seq(start, end) => Some(call(BeIntrinsic.RandomInteger, start, E.offset(end, -1)))
      case _ => None
    }))
}
