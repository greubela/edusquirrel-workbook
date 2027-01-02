package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, ProgrammingLanguage, Python, Scala, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.execution.behaviour.{Behaviour, ProgramError, RuntimeValue}
import it.evadid.vm.naming.ErrorKind
import it.evadid.vm.types.BeDataType.{Int as Whole, Numeric}

/** Numeric functions. Python's `abs`, `max` and `min` are the shared names. */
private[vm] object MathIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.*
  import SharedOperation.fixed
  import SourceForm.{Call, Field, operand}

  /** The functions whose result is whole where their operands are. */
  val integerPreserving: Set[BeIntrinsic] = Set(BeIntrinsic.Absolute, BeIntrinsic.Maximum, BeIntrinsic.Minimum)

  override val operations: Seq[SharedOperation] = Seq(
    fixed(namedFunction(BeIntrinsic.Absolute, "abs", "value" -> Numeric)(Numeric))(
      Java -> call("Math", "abs"), Scala -> scalaMath("abs"), Python -> call("abs"), ArduinoC -> call("abs"), SnapLanguage -> menu("reportMonadic", "abs"))(
      number(values => math.abs(values.head))),
    fixed(namedFunction(BeIntrinsic.Maximum, "max", "first" -> Numeric, "second" -> Numeric)(Numeric))(
      Java -> call("Math", "max"), Scala -> scalaMath("max"), Python -> call("max"), ArduinoC -> call("max"))(number(_.max)),
    fixed(namedFunction(BeIntrinsic.Minimum, "min", "first" -> Numeric, "second" -> Numeric)(Numeric))(
      Java -> call("Math", "min"), Scala -> scalaMath("min"), Python -> call("min"), ArduinoC -> call("min"))(number(_.min)),
    fixed(namedFunction(BeIntrinsic.SquareRoot, "sqrt", "value" -> Numeric)(Numeric))(
      Java -> call("Math", "sqrt"), Scala -> scalaMath("sqrt"), Python -> call("sqrt").reading(Call(Seq("math", "sqrt"))), ArduinoC -> call("sqrt"),
      SnapLanguage -> menu("reportMonadic", "sqrt"))(number(values => math.sqrt(values.head))),
    // Python's `math.floor(x + 0.5)`, as its `round` rounds half to even.
    fixed(function(BeIntrinsic.RoundHalfUp, "round_half_up", "value" -> Numeric)(Whole))(
      Java -> call("Math", "round"), Scala -> scalaMath("round"), SnapLanguage -> call("reportRound"),
      Python -> shape(E.Call(Seq("math", "floor"), Seq(E.Binary(NeutralOperator.Plus, operand(0), E.Literal("0.5"))))))(
      number(values => math.floor(values.head + 0.5))),
    fixed(function(BeIntrinsic.Pi, "pi")(Numeric))(
      Java -> field("Math", "PI"), Scala -> field("math", "Pi").reading(Field(Seq("math", "PI")), Field(Seq("Math", "PI"))), Python -> field("math", "pi").reading(Field(Seq("pi"))), SnapLanguage -> syntax)(number(_ => math.Pi)),
    fixed(namedFunction(BeIntrinsic.Random, "random")(Numeric))(
      Java -> call("Math", "random"), Scala -> scalaMath("random"), Python -> call("random").reading(Call(Seq("random", "random"))), SnapLanguage -> syntax)(
      Behaviour.Drawn((_, drawn) => RuntimeValue.Num(drawn))),
    // Both bounds included, as in Snap; Arduino's `random(a, b)` leaves its upper bound out.
    fixed(function(BeIntrinsic.RandomInteger, "randint", "start" -> Whole, "end" -> Whole)(Whole))(
      Java -> call("WorkbookHelper", "randomBetween"),
      Scala -> shape(E.Call(Seq("scala", "util", "Random", "between"), Seq(operand(0), E.Binary(NeutralOperator.Plus, operand(1), E.Literal("1"))))), Python -> call("randint").reading(Call(Seq("random", "randint"))),
      ArduinoC -> shape(E.Call(Seq("random"), Seq(operand(0), E.Binary(NeutralOperator.Plus, operand(1), E.Literal("1"))))),
      SnapLanguage -> call("reportRandom"))(
      Behaviour.Drawn { (operands, drawn) =>
        val (start, end) = (operands.number(0), operands.number(1))
        ProgramError.unless(start == math.rint(start) && end == math.rint(end))(ErrorKind.General, "A random whole number needs whole bounds.")
        ProgramError.unless(start <= end)(ErrorKind.InvalidArgument, "A random number needs a start that is not above its end.")
        RuntimeValue.Num(start + math.floor(drawn * (end - start + 1)))
      }))

  /** Arduino C's `random(a, b)` and Scala's `Random.between(a, b)` leave their upper bound out. */
  private def below(language: ProgrammingLanguage, path: String*): CallPattern = CallPattern(language, path, {
    case Seq(start, end) => Some(call(BeIntrinsic.RandomInteger, start, E.offset(end, -1)))
    case _ => None
  })

  /** Scala's `Random.nextInt(6)`, a whole number from 0 below 6. */
  private def belowFromZero(path: String*): CallPattern = CallPattern(Scala, path, {
    case Seq(end) => Some(call(BeIntrinsic.RandomInteger, E.Literal("0"), E.offset(end, -1)))
    case _ => None
  })

  override val patterns: Seq[CallPattern] = below(ArduinoC, "random") +: Seq(Seq("Random"), Seq("scala", "util", "Random")).flatMap(owner =>
    Seq(below(Scala, owner :+ "between" *), belowFromZero(owner :+ "nextInt" *)))

  /** The rest of Python's `math` and `random` modules has no shared meaning. */
  override val unsupported: Seq[UnsupportedCall] = Seq(
    UnsupportedCall(Python, Seq("round")),
    UnsupportedCall(Python, Seq("math"), wholeModule = true),
    UnsupportedCall(Python, Seq("random"), wholeModule = true))
}
