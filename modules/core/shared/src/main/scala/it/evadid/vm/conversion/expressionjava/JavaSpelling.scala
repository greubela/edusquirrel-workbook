package it.evadid.vm.conversion.expressionjava

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.types.BeDataType

/** How Java spells the shared operators and built-ins (Python's `int`, `float`, `str`, `bool`, `abs`, `max`, `min`).
  *
  * The printer chooses a spelling from the argument's static type: numbers are cast, text is
  * parsed. The Java adapter reads each spelling back as the built-in, so one table serves both
  * directions. `bool` has no Java conversion of its own; numbers compare with zero, which reads
  * back as that comparison.
  */
object JavaSpelling {
  /** Java operators that differ from the shared symbols, read by the Java adapter. */
  val operators: Map[String, String] = Map("&&" -> "and", "||" -> "or", "!" -> "not")

  /** The Java operator for a shared symbol; identity comparison (`is`) is `==` on Java references. */
  def javaOperator(symbol: String): String = toJava.getOrElse(symbol, symbol)
  private val toJava = operators.map(_.swap) ++ Map("is" -> "==", "is not" -> "!=")

  /** Static calls the printer emits, by qualified Java name, with the built-in they mean. */
  val calls: Map[Seq[String], String] = Map(
    Seq("Integer", "parseInt") -> "int",
    Seq("Double", "parseDouble") -> "float",
    Seq("String", "valueOf") -> "str",
    Seq("Math", "abs") -> "abs",
    Seq("Math", "max") -> "max",
    Seq("Math", "min") -> "min",
    Seq("Math", "sqrt") -> "sqrt",
    Seq("Math", "random") -> "random",
    Seq("Math", "round") -> "round_half_up")

  /** Classes of Java's standard library, and the package paths into it. */
  def isLibraryClass(name: String): Boolean = libraryClasses(name) || name == "java" || name == "javax"
  private val libraryClasses = Set("System", "String", "Integer", "Double", "Long", "Float", "Short", "Byte", "Boolean", "Character",
    "Math", "StrictMath", "Collections", "Arrays", "Objects", "List", "Map", "Set", "Thread", "StringBuilder", "Scanner", "Random",
    "Optional", "Stream", "IntStream", "Runtime")
  /** `System`'s own methods and its streams' other methods; other paths into `System` (`System.out2`) are unknown
    * dependencies, as for any class the program does not define.
    */
  private val systemMethods = Set("currentTimeMillis", "nanoTime", "exit", "getProperty", "getenv", "arraycopy", "lineSeparator", "identityHashCode", "gc")
  private val printStreamMethods = Set("print", "printf", "format", "write", "flush", "append", "close", "checkError")

  /** Why a call of `path` into Java's standard library has no shared form; `None` for the calls [[calls]] and the
    * libraries name, and for paths that are no library method. Asked after those calls were mapped.
    */
  def unsharedLibraryCall(path: Seq[String]): Option[String] = path match {
    case owner +: name +: rest if isLibraryClass(owner) && (owner != "System" || systemMethods(name) || rest.headOption.exists(printStreamMethods)) &&
        it.evadid.vm.naming.KnownBeEntityNames.resolveCanonicalNames(path.mkString(".")).isEmpty =>
      Some(s"$owner.$name has no shared form.")
    case _ => None
  }

  /** Methods every Java object has, which printing, `==` and collections call: overriding them changes what they mean. */
  val objectMethods: Set[String] = Set("toString", "equals", "hashCode", "compareTo", "clone", "finalize")

  /** The built-in a primitive cast means: `(int)` truncates like `int`, `(double)` converts like `float`. */
  def cast(javaTypeName: String): Option[String] = javaTypeName match {
    case "int" | "long" | "short" | "byte" => Some("int")
    case "double" | "float" => Some("float")
    case _ => None
  }

  def isText(value: BeExpression): Boolean = value.staticInformationExpression.staticType == BeDataType.String

  /** Java conditions and logical operands must be booleans: numbers compare with zero and text with
    * the empty string, as Python and Snap treat them as truth values. `printed` is the operand form.
    */
  def truthValue(value: BeExpression, printed: String): String = value.staticInformationExpression.staticType match {
    case BeDataType.Numeric | BeDataType.Int => s"$printed != 0"
    case BeDataType.String => s"!$printed.isEmpty()"
    case _ => printed
  }

  def handles(intrinsic: BeIntrinsic): Boolean = intrinsic match {
    case BeIntrinsic.ToInteger | BeIntrinsic.ToNumber | BeIntrinsic.ToText | BeIntrinsic.ToBoolean | BeIntrinsic.Absolute |
        BeIntrinsic.Maximum | BeIntrinsic.Minimum | BeIntrinsic.SquareRoot | BeIntrinsic.Random | BeIntrinsic.RoundHalfUp | BeIntrinsic.Pi => true
    case _ => false
  }

  /** The Java expression for a built-in call. Each argument comes with its printed value and, for
    * casts and operators, its parenthesised operand form.
    */
  final case class Argument(value: BeExpression, printed: String, operand: String)

  def spell(intrinsic: BeIntrinsic, arguments: Seq[Argument]): String = (intrinsic, arguments) match {
    case (BeIntrinsic.Maximum, Seq(first, second)) => s"Math.max(${first.printed}, ${second.printed})"
    case (BeIntrinsic.Minimum, Seq(first, second)) => s"Math.min(${first.printed}, ${second.printed})"
    case (BeIntrinsic.Random, Seq()) => "Math.random()"
    case (BeIntrinsic.Pi, Seq()) => "Math.PI"
    case (_, Seq(Argument(value, argument, operand))) =>
      val valueType = value.staticInformationExpression.staticType
      val isText = valueType == BeDataType.String
      intrinsic match {
        case BeIntrinsic.ToInteger => if isText then s"Integer.parseInt($argument)" else s"(int) $operand"
        case BeIntrinsic.ToNumber => if isText then s"Double.parseDouble($argument)" else s"(double) $operand"
        case BeIntrinsic.ToText => s"String.valueOf($argument)"
        case BeIntrinsic.Absolute => s"Math.abs($argument)"
        case BeIntrinsic.SquareRoot => s"Math.sqrt($argument)"
        // Java rounds to a long; the shared rounding gives an int.
        case BeIntrinsic.RoundHalfUp => s"(int) Math.round($argument)"
        case BeIntrinsic.ToBoolean if valueType == BeDataType.Boolean => argument
        case BeIntrinsic.ToBoolean if valueType == BeDataType.Numeric || valueType == BeDataType.Int => s"($operand != 0)"
        case BeIntrinsic.ToBoolean => throw ProgrammingConversionException.unsupported(
          "Java has no truth value for this bool(...) argument. Compare it explicitly, for example with != 0.")
        case other => throw IllegalArgumentException(s"$other is not a Java built-in.")
      }
    case _ => throw ProgrammingConversionException.unsupported(s"$intrinsic takes a different number of values in Java.")
  }
}
