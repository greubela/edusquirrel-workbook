package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.execution.behaviour.{Behaviour, RuntimeValue}
import it.evadid.vm.types.BeDataType.{Int as Whole, Numeric}

/** Numeric functions. Python's `abs`, `max` and `min` are the shared names. */
private[vm] object MathIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.*
  import SharedOperation.fixed
  import SourceForm.{Call, Field, Shape, operand}

  /** The functions whose result is whole where their operands are. */
  val integerPreserving: Set[BeIntrinsic] = Set(BeIntrinsic.Absolute, BeIntrinsic.Maximum, BeIntrinsic.Minimum)

  private def number(result: List[Double] => Double): Behaviour = Behaviour.Computed(operands => RuntimeValue.Num(result(operands.numbers)))

  /** A random value is none the runtime can know before the run. */
  private val random: Behaviour = Behaviour.Computed(_ => throw IllegalArgumentException("A random number cannot be computed in advance."))

  override val operations: Seq[SharedOperation] = Seq(
    fixed(namedFunction(BeIntrinsic.Absolute, "abs", "value" -> Numeric)(Numeric))(
      Java -> call("Math", "abs"), Python -> call("abs"), ArduinoC -> call("abs"), SnapLanguage -> menu("reportMonadic", "abs"))(
      number(values => math.abs(values.head))),
    fixed(namedFunction(BeIntrinsic.Maximum, "max", "first" -> Numeric, "second" -> Numeric)(Numeric))(
      Java -> call("Math", "max"), Python -> call("max"), ArduinoC -> call("max"))(number(_.max)),
    fixed(namedFunction(BeIntrinsic.Minimum, "min", "first" -> Numeric, "second" -> Numeric)(Numeric))(
      Java -> call("Math", "min"), Python -> call("min"), ArduinoC -> call("min"))(number(_.min)),
    fixed(namedFunction(BeIntrinsic.SquareRoot, "sqrt", "value" -> Numeric)(Numeric))(
      Java -> call("Math", "sqrt"), Python -> call("sqrt").reading(Call(Seq("math", "sqrt"))), ArduinoC -> call("sqrt"),
      SnapLanguage -> menu("reportMonadic", "sqrt"))(number(values => math.sqrt(values.head))),
    // Python's `math.floor(x + 0.5)`, as its `round` rounds half to even.
    fixed(function(BeIntrinsic.RoundHalfUp, "round_half_up", "value" -> Numeric)(Whole))(
      Java -> call("Math", "round"), SnapLanguage -> call("reportRound"),
      Python -> shape(E.Call(Seq("math", "floor"), Seq(E.Binary(NeutralOperator.Plus, operand(0), E.Literal("0.5"))))))(
      number(values => math.floor(values.head + 0.5))),
    fixed(function(BeIntrinsic.Pi, "pi")(Numeric))(
      Java -> field("Math", "PI"), Python -> field("math", "pi").reading(Field(Seq("pi"))), SnapLanguage -> syntax)(number(_ => math.Pi)),
    fixed(namedFunction(BeIntrinsic.Random, "random")(Numeric))(
      Java -> call("Math", "random"), Python -> call("random").reading(Call(Seq("random", "random"))), SnapLanguage -> syntax)(random),
    // Both bounds included, as in Snap; Arduino's `random(a, b)` leaves its upper bound out.
    fixed(function(BeIntrinsic.RandomInteger, "randint", "start" -> Whole, "end" -> Whole)(Whole))(
      Java -> call("WorkbookHelper", "randomBetween"), Python -> call("randint").reading(Call(Seq("random", "randint"))),
      ArduinoC -> shape(E.Call(Seq("random"), Seq(operand(0), E.Binary(NeutralOperator.Plus, operand(1), E.Literal("1"))))),
      SnapLanguage -> call("reportRandom"))(random))

  override val patterns: Seq[CallPattern] = Seq(
    CallPattern(ArduinoC, Seq("random"), builtIns(BeIntrinsic.RandomInteger), {
      case Seq(start, end) => Some(call(BeIntrinsic.RandomInteger, start, E.offset(end, -1)))
      case _ => None
    }))

  /** The rest of Python's `math` and `random` modules has no shared meaning. */
  override val unsupported: Seq[UnsupportedCall] = Seq(
    UnsupportedCall(Python, Seq("round")),
    UnsupportedCall(Python, Seq("math"), wholeModule = true),
    UnsupportedCall(Python, Seq("random"), wholeModule = true))
}
