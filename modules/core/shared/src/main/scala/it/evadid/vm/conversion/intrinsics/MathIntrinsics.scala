package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralOperator

/** Numeric functions: `abs`, `max`, `min`, `sqrt`, `random`. Python's `abs`, `max` and `min` are the shared names. */
private[vm] object MathIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.shared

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
    IntrinsicSpelling(Java, Seq("Math", "round"), Some(1), None, shared("round_half_up")),
    IntrinsicSpelling(Java, Seq("WorkbookRandom", "between"), Some(2), Some("WorkbookRandom"), shared("randint")),
    IntrinsicSpelling(Python, Seq("random", "randint"), Some(2), Some("random"), shared("randint")),
    IntrinsicSpelling(Python, Seq("randint"), Some(2), Some("randint"), shared("randint")),
    IntrinsicSpelling(Python, Seq("math", "floor"), Some(1), Some("math"), {
      case Seq(E.Binary(NeutralOperator.Plus, value, E.Literal("0.5"))) => Some(E.Call(Seq("round_half_up"), Seq(value)))
      case _ => None
    }),
    IntrinsicSpelling(Java, Seq("Math", "abs"), None, None, shared("abs")),
    IntrinsicSpelling(Java, Seq("Math", "max"), None, None, shared("max")),
    IntrinsicSpelling(Java, Seq("Math", "min"), None, None, shared("min")),
    IntrinsicSpelling(Java, Seq("Math", "sqrt"), None, None, shared("sqrt")),
    IntrinsicSpelling(Java, Seq("Math", "random"), None, None, shared("random")),
    IntrinsicSpelling(Python, Seq("math", "sqrt"), None, None, shared("sqrt")),
    IntrinsicSpelling(Python, Seq("random"), Some(0), Some("random"), shared("random")),
    IntrinsicSpelling(Python, Seq("random", "random"), None, None, shared("random")),
    IntrinsicSpelling(ArduinoC, Seq("abs"), Some(1), None, shared("abs")),
    IntrinsicSpelling(ArduinoC, Seq("max"), Some(2), None, shared("max")),
    IntrinsicSpelling(ArduinoC, Seq("min"), Some(2), None, shared("min")),
    IntrinsicSpelling(ArduinoC, Seq("sqrt"), Some(1), None, shared("sqrt")),
    // Snap's `round`, `pick random` (both bounds included) and the menu of `sqrt of`.
    IntrinsicSpelling(SnapLanguage, Seq("reportRound"), Some(1), None, shared("round_half_up")),
    IntrinsicSpelling(SnapLanguage, Seq("reportRandom"), Some(2), None, shared("randint")),
    IntrinsicSpelling(SnapLanguage, Seq("reportMonadic"), Some(1), None, shared("sqrt"), options = Seq("sqrt")),
    IntrinsicSpelling(SnapLanguage, Seq("reportMonadic"), Some(1), None, shared("abs"), options = Seq("abs")),
    // Arduino's `random(a, b)` leaves out its upper bound.
    IntrinsicSpelling(ArduinoC, Seq("random"), Some(2), Some("random"), {
      case Seq(start, end) => Some(E.Call(Seq("randint"), Seq(start, E.offset(end, -1))))
      case _ => None
    }))
}
