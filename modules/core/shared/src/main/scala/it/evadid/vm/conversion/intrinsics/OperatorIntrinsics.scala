package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, ProgrammingLanguage, Python, Scala, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.execution.behaviour.{Behaviour, Operands, ProgramError, RuntimeValue}
import it.evadid.vm.naming.{BeEntityName, ErrorKind}
import it.evadid.vm.types.BeDataType
import it.evadid.vm.types.BeDataType.{AnyType, Boolean as Truth, Int as Whole, Numeric, String as Text}

/** The operators, by their Python symbol. A symbol that computes with numbers and with texts is two operations
  * ([[SharedOperations.operator]]). Snap's blocks name them by selector; a block called `reportVariadic…` takes its
  * operands as a list.
  */
private[vm] object OperatorIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.*
  import NeutralOperator.{Divide, FloorDivide, Fmod, Power}
  import SourceForm.operand

  private def signature(symbol: String, operands: (String, BeDataType)*)(result: BeDataType): BeFunctionSignature = {
    def typed(name: String, dataType: BeDataType) = BeDefineVariable(BeEntityName.fromUniversalNameInParts(name), dataType)

    BeFunctionSignature(BeFunctionKind.Operator(BeEntityName.fromLiteral(symbol), operands.size - 1), operands.map(typed).toList, Some(typed("result", result)))
  }

  private def unary(symbol: String, operand: BeDataType, result: BeDataType) = signature(symbol, "value" -> operand)(result)

  private def binary(symbol: String, left: BeDataType, right: BeDataType, result: BeDataType) = signature(symbol, "left" -> left, "right" -> right)(result)

  /** On two whole numbers a whole number, else a number. */
  private def numeric(symbol: String): Seq[BeFunctionSignature] = Seq(Whole, Numeric).map(number => binary(symbol, number, number, number))

  /** As [[numeric]], and the sign or complement of one number. */
  private def signed(symbol: String): Seq[BeFunctionSignature] = numeric(symbol) ++ Seq(Whole, Numeric).map(number => unary(symbol, number, number))

  /** `symbol` in the languages that write operators as symbols; in Java, Scala and Arduino C spelled `cFamily`. */
  private def symbols(symbol: String, cFamily: String): Seq[(ProgrammingLanguage, Notation)] =
    Seq(Java -> operator(cFamily), Scala -> operator(cFamily), ArduinoC -> operator(cFamily), Python -> operator(symbol))

  private def symbols(symbol: String): Seq[(ProgrammingLanguage, Notation)] = symbols(symbol, symbol)

  private def block(selector: String): (ProgrammingLanguage, Notation) = SnapLanguage -> call(selector)

  private def entry(symbol: String, signatures: BeFunctionSignature*)(notations: (ProgrammingLanguage, Notation)*)(behaviour: Behaviour): SharedOperation =
    SharedOperation.operator(symbol, signatures *)(notations *)(behaviour)

  private def ofTwo(result: (Double, Double) => Double): Behaviour = Behaviour.Computed(operands => RuntimeValue.Num(result(operands.number(0), operands.number(1))))

  private def truth(result: Operands => Boolean): Behaviour = Behaviour.Computed(operands => RuntimeValue.truth(result(operands)))

  /** Whether `holds` for every adjacent pair, as in Snap's `a < b < c`. */
  private def chained[A](values: List[A])(holds: (A, A) => Boolean): Boolean =
    values.sliding(2).forall(pair => pair.size < 2 || holds(pair.head, pair(1)))

  /** An order on texts, which Java compares with `compareTo`, and on numbers. */
  private def comparison(operator: NeutralOperator, selector: String)(texts: (String, String) => Boolean, numbers: (Double, Double) => Boolean): Seq[SharedOperation] = {
    val symbol = operator.symbol
    Seq(
      entry(symbol, binary(symbol, Text, Text, Truth))(
        Java -> shape(E.Binary(operator, E.MethodCall(operand(0), "compareTo", Seq(operand(1))), E.Literal("0"))),
        Scala -> IntrinsicTheme.operator(symbol), ArduinoC -> IntrinsicTheme.operator(symbol), Python -> IntrinsicTheme.operator(symbol), block(selector))(
        truth(operands => chained(operands.texts)(texts))),
      entry(symbol, binary(symbol, Numeric, Numeric, Truth))(symbols(symbol) :+ block(selector) *)(truth(operands => chained(operands.numbers)(numbers))))
  }

  /** Equal values: as they are where one is a text or none, else as numbers. */
  private def equal(operands: Operands)(pairs: List[Any] => Boolean): Boolean =
    if operands.values.exists(value => value == RuntimeValue.Nothing || value.isInstanceOf[RuntimeValue.Text]) then pairs(operands.values)
    else pairs(operands.numbers)

  private def differ(values: List[Any]): Boolean = values.size >= 2 && values.head != values(1)

  private def divided(dividend: Double, divisor: Double): Double =
    if divisor == 0 then ProgramError.raise(ErrorKind.Arithmetic, "Division by zero.") else dividend / divisor

  /** Python's floor of the quotient. */
  private def floorDivided(dividend: Double, divisor: Double): Double = {
    if divisor == 0 then ProgramError.raise(ErrorKind.Arithmetic, "Division by zero.")
    val rest = dividend % divisor
    val quotient = (dividend - rest) / divisor - (if rest != 0 && (rest < 0) != (divisor < 0) then 1 else 0)
    val floor = math.floor(quotient)
    if quotient == 0 then math.copySign(0.0, dividend / divisor) else if quotient - floor > 0.5 then floor + 1 else floor
  }

  /** Python's remainder, whose sign follows the divisor. */
  private def remainder(dividend: Double, divisor: Double): Double = {
    if divisor == 0 then ProgramError.raise(ErrorKind.Arithmetic, "Remainder by zero.")
    val rest = dividend % divisor
    if rest == 0.0 then math.copySign(0.0, divisor) else if (rest < 0) == (divisor < 0) then rest else rest + divisor
  }

  private def signedRemainder(dividend: Double, divisor: Double): Double =
    if divisor == 0 then ProgramError.raise(ErrorKind.Arithmetic, "Remainder by zero.") else dividend % divisor

  private val arithmeticOperations: Seq[SharedOperation] = Seq(
    entry("+", signed("+") *)(symbols("+") :+ block("reportVariadicSum") *)(number(_.sum)),
    entry("+", binary("+", Text, Text, Text), binary("+", Text, AnyType, Text), binary("+", AnyType, Text, Text))(
      symbols("+") :+ SnapLanguage -> syntax *)(Behaviour.Computed(operands => RuntimeValue.Text(operands.allShown.mkString))),
    entry("-", signed("-") *)(symbols("-") :+ block("reportDifference") *)(
      number(values => if values.size == 1 then -values.head else values.head - values.tail.sum)),
    entry("*", numeric("*") *)(symbols("*") :+ block("reportVariadicProduct") *)(number(_.product)),
    entry("*", binary("*", Text, Whole, Text), binary("*", Whole, Text, Text))(
      Java -> method("repeat"), Scala -> operator("*"), Python -> operator("*"), block("reportVariadicProduct"))(Behaviour.Computed { operands =>
      val (content, count) = operands.values match {
        case List(RuntimeValue.Text(content), count) => (content, count.number)
        case values => (values(1).text, values.head.number)
      }
      ProgramError.unless(count == math.rint(count))(ErrorKind.General, "Text repetition needs a whole count.")
      require(content.length.toDouble * count.max(0) <= RuntimeValue.maxItems, "The repeated text is too large.")
      RuntimeValue.Text(content * count.toInt.max(0))
    }),
    entry("/", binary("/", Numeric, Numeric, Numeric))(symbols("/") :+ block("reportQuotient") *)(ofTwo(divided)),
    // Java's `floorDiv` takes whole numbers; of decimals it is the floor of the quotient.
    entry("//", numeric("//") *)(Java -> call("Math", "floorDiv").reading(floorOfQuotient("Math")),
      Scala -> scalaMath("floorDiv").reading(scalaMathOwners.map(floorOfQuotient) *), Python -> operator("//"), SnapLanguage -> syntax)(ofTwo(floorDivided)),
    entry("%", numeric("%") *)(Java -> call("Math", "floorMod"), Scala -> scalaMath("floorMod"), Python -> operator("%"), ArduinoC -> syntax, block("reportModulus"))(ofTwo(remainder)),
    entry("fmod", numeric("fmod") *)(Java -> operator("%"), Scala -> operator("%"), ArduinoC -> operator("%"), Python -> call("math", "fmod"), SnapLanguage -> syntax)(ofTwo(signedRemainder)),
    entry("**", binary("**", Numeric, Numeric, Numeric))(Java -> call("Math", "pow"), Scala -> scalaMath("pow"), Python -> operator("**"), block("reportPower"))(ofTwo(math.pow)))

  /** `Math.floor(a / b)`, as Java writes `//` of decimals, and Scala with its `math` as `owner`. */
  def floorOfQuotient(owner: String): SourceForm = SourceForm.Shape(E.Call(Seq(owner, "floor"), Seq(E.Binary(Divide, operand(0), operand(1)))))

  private val comparisons: Seq[SharedOperation] =
    comparison(NeutralOperator.Less, "reportVariadicLessThan")(_ < _, _ < _) ++
      comparison(NeutralOperator.LessEqual, "reportVariadicLessThanOrEquals")(_ <= _, _ <= _) ++
      comparison(NeutralOperator.Greater, "reportVariadicGreaterThan")(_ > _, _ > _) ++
      comparison(NeutralOperator.GreaterEqual, "reportVariadicGreaterThanOrEquals")(_ >= _, _ >= _) ++ Seq(
      entry("==", binary("==", AnyType, AnyType, Truth))(symbols("==") :+ block("reportVariadicEquals") *)(
        truth(operands => equal(operands)(chained(_)(_ == _)))),
      entry("!=", binary("!=", AnyType, AnyType, Truth))(symbols("!=") :+ block("reportVariadicNotEquals") *)(
        truth(operands => equal(operands)(differ))))

  private val bitOperations: Seq[SharedOperation] = Seq[(String, (Long, Long) => Long)](
    "&" -> (_ & _), "|" -> (_ | _), "^" -> (_ ^ _), "<<" -> shiftedLeft, ">>" -> ((value, count) => value >> shift(">>", count)))
    .map((symbol, result) => entry(symbol, numeric(symbol) *)(symbols(symbol) *)(
      number(values => exact(symbol, result(whole(symbol, values.head), whole(symbol, values(1))))))) :+
    entry("~", Seq(Whole, Numeric).map(number => unary("~", number, number)) *)(symbols("~") *)(number(values => exact("~", ~whole("~", values.head))))

  /** Comparing references (`is`) is Java's and Arduino C's `==`, which reading takes for the shared `==`. */
  private val logic: Seq[SharedOperation] = Seq(
    entry("and", binary("and", Truth, Truth, Truth))(symbols("and", "&&") :+ block("reportVariadicAnd") *)(Behaviour.ShortCircuit(decidedBy = false)),
    entry("or", binary("or", Truth, Truth, Truth))(symbols("or", "||") :+ block("reportVariadicOr") *)(Behaviour.ShortCircuit(decidedBy = true)),
    entry("not", unary("not", Truth, Truth))(symbols("not", "!") :+ block("reportNot") *)(truth(operands => !operands.values.headOption.exists(_.truthy))),
    entry("is", binary("is", AnyType, AnyType, Truth))(symbols("is", "==") *)(truth(operands => !differ(operands.values))),
    entry("is not", binary("is not", AnyType, AnyType, Truth))(symbols("is not", "!=") *)(truth(operands => differ(operands.values))))

  override val operations: Seq[SharedOperation] = arithmeticOperations ++ comparisons ++ bitOperations ++ logic

  /** Powers and `math.fmod` return a decimal even of whole numbers, and `Math.floor` of a whole number is that number.
    * Python also writes a power as an operator, which programs use instead of its functions.
    */
  override val patterns: Seq[CallPattern] = {
    def decimal(operator: NeutralOperator): Seq[E] => Option[E] = {
      case Seq(left, right) => Some(E.Binary(operator, call(BeIntrinsic.ToNumber, left), right))
      case _ => None
    }
    val truncating: Seq[E] => Option[E] = {
      case Seq(truncated@E.Call(Seq("int"), Seq(_))) => Some(truncated)
      case _ => None
    }
    ((Java -> "Math") +: scalaMathOwners.map(Scala -> _)).flatMap((language, owner) => Seq(
      CallPattern(language, Seq(owner, "floor"), truncating), CallPattern(language, Seq(owner, "pow"), decimal(Power)))) ++ Seq(
      CallPattern(Python, Seq("pow"), {
        case Seq(left, right) => Some(E.Binary(Power, left, right))
        case _ => None
      }),
      CallPattern(Python, Seq("math", "pow"), decimal(Power)),
      CallPattern(Python, Seq("math", "fmod"), decimal(Fmod)))
  }

  /** The shared operator `language` writes as `symbol` (Java's `&&` is `and`), if it has a shared meaning. */
  def read(language: ProgrammingLanguage, symbol: String): Option[NeutralOperator] =
    operations.iterator.filter(_.forms(language).contains(SourceForm.Operator(symbol))).map(_.function).collect {
      case SharedFunction.Operator(shared) => shared
    }.flatMap(NeutralOperator.bySymbol).nextOption()

  /** The arithmetic operators by how tightly Java and Python bind them, all from left to right. */
  private val arithmetic: Map[String, Int] = Map("+" -> 1, "-" -> 1, "*" -> 2, "/" -> 2, "//" -> 2, "%" -> 2)

  /** Whether the writers write an operation with the binary operator `inner` as argument `index` of the binary
    * operator `outer` without the parentheses they put around an operator call: an arithmetic operation that binds more
    * tightly, or as tightly on the left (`a - b + c`, `a + b * c`, but `a - (b - c)`). Comparisons, logic, powers and
    * unary operators keep theirs. Java's reading reports the parentheses it leaves out by this rule too.
    */
  def bare(outer: String, index: Int, inner: String): Boolean = (arithmetic.get(outer), arithmetic.get(inner)) match {
    case (Some(outside), Some(inside)) => inside > outside || inside == outside && index == 0
    case _ => false
  }

  /** Whether the writers write `operand`, argument `index` of the binary operator `outer`, without parentheses. */
  def bare(outer: String, index: Int, operand: BeExpression): Boolean = operand match {
    case call: BeFunctionCall if call.arguments.size == 2 => call.operatorSymbol.exists(bare(outer, index, _))
    case _ => false
  }

  // The bitwise operators compute on whole numbers, as Python does on its unbounded integers: on two's complement, `>>`
  // shifting with the sign (floor division by a power of two), `<<` multiplying by one. Other numbers, negative shift
  // counts and results beyond what the runtime holds exactly stop the run. Java's `int` agrees within its range and for
  // shift counts below 32 (it wraps and masks counts: an overflow the shared numbers do not keep).

  /** Whole numbers the runtime's `Double`s hold exactly. */
  private val exactWhole = 1L << 53

  private def whole(symbol: String, value: Double): Long =
    if value == math.rint(value) && value.abs <= exactWhole then value.toLong
    else ProgramError.raise(ErrorKind.General, s"The operator $symbol computes with whole numbers, not ${RuntimeValue.Num(value).text}.")

  private def exact(symbol: String, result: Long): Double =
    if result.abs > exactWhole then throw ArithmeticException(s"The result of $symbol is too large for the shared numbers.") else result.toDouble

  private def shift(symbol: String, count: Long): Int =
    if count < 0 then ProgramError.raise(ErrorKind.InvalidArgument, s"The operator $symbol cannot shift by a negative count ($count).") else count.min(63).toInt

  private def shiftedLeft(value: Long, by: Long): Long = {
    val count = shift("<<", by)
    if value != 0 && (count >= 54 || (value << count >> count) != value) then
      throw ArithmeticException(s"$value << $by is too large for the shared numbers.")
    value << count
  }
}
