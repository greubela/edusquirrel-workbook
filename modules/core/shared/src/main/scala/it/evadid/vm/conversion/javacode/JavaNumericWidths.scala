package it.evadid.vm.conversion.javacode

/** How wide a Java number may be, as far as the source shows: what decides whether `/` and `%` keep Java's meaning in
  * the shared tree (whole-number division truncates) and which difference of Python's number model, which never
  * overflows, applies ([[JavaNumberModel]]).
  */
private[conversion] enum NumericWidth {
  /** An `int` (`short`, `byte`) as declared or written, in its range. */
  case Int32
  /** `int` arithmetic that Java may overflow (`a + b`, `-n`, a cast to a whole number other than `long`). */
  case Int32Overflowing
  /** A `long`, as declared, cast or written. */
  case Int64
  case Floating, Unknown
}

private[conversion] object NumericWidth {
  /** The overflow a whole division or remainder of operands of `widths` (none decimal or unknown) computes without in
    * the shared tree, beyond that of two `int`s: that of a `long` (`Int64`), else that of `int` arithmetic
    * (`Int32Overflowing`), else none.
    */
  def overflowLeftOut(widths: Seq[NumericWidth]): Option[NumericWidth] =
    if widths.contains(Int64) then Some(Int64) else Option.when(widths.contains(Int32Overflowing))(Int32Overflowing)
}

/** The widths of Java operands in `facts`' program. `locals` are the variables visible at the operand, `owner` the
  * class whose code it is (none in global code).
  */
private[javacode] final class JavaNumericWidths(facts: JavaProgramFacts) {

  import NumericWidth.*

  def of(value: JavaExpression[?], locals: Map[String, JavaVariableDeclaration[?]], owner: Option[String]): NumericWidth = value match {
    case JavaLiteral(_, JavaLiteralKind.Integer, raw) => if raw.toIntOption.isDefined then Int32 else Int64
    case JavaLiteral(_, JavaLiteralKind.Decimal, _) => Floating
    case JavaCast(_, javaType, _) if JavaNumericWidths.isFractional(javaType) => Floating
    case JavaCast(_, JavaType.Primitive.Long, _) => Int64
    case JavaCast(_, javaType, _) if JavaNumericWidths.isIntegral(javaType) => Int32Overflowing
    case JavaParenthesized(_, inner) => of(inner, locals, owner)
    case JavaUnary(_, operator@(JavaUnaryOperator.Plus | JavaUnaryOperator.Negate), inner) =>
      val kind = of(inner, locals, owner)
      if kind == Int32 && operator == JavaUnaryOperator.Negate && !inner.isInstanceOf[JavaLiteral[?]] then Int32Overflowing else kind
    case _: JavaName[?] | _: JavaFieldAccess[?] | _: JavaThis[?] => JavaNumericWidths.path(value).fold(Unknown) { path =>
      val receiver = path.dropRight(1) match {
        case Seq() | Seq("this") => owner
        case Seq(name) => Some(locals.get(name).fold(name)(_.javaType.spelling))
        case _ => None
      }
      val local = if path.size == 1 then locals.get(path.head).map(declaration => width(declaration.javaType)) else None
      val global = if path.size == 1 then facts.globalFields.get(path.head).map(width) else None
      local.orElse(receiver.flatMap(cls => facts.classFields.get(cls -> path.last)).map(width)).orElse(global).getOrElse(Unknown)
    }
    case JavaMethodCall(_, None, name, values, _, _) => returned(Seq(name), values, locals, owner)
    case JavaMethodCall(_, Some(receiver), name, values, _, _) =>
      JavaNumericWidths.path(receiver).map(path => returned(path :+ name, values, locals, owner)).getOrElse(Unknown)
    case JavaBinary(_, left, JavaBinaryOperator.Divide, right) if Seq(of(left, locals, owner), of(right, locals, owner)).forall(_ == Int32) => Int32
    case JavaBinary(_, left, JavaBinaryOperator.Plus | JavaBinaryOperator.Minus | JavaBinaryOperator.Times | JavaBinaryOperator.Divide |
                             JavaBinaryOperator.Remainder, right) => promoted(Seq(of(left, locals, owner), of(right, locals, owner)))
    case _ => Unknown
  }

  def promoted(kinds: Seq[NumericWidth]): NumericWidth =
    if kinds.contains(Floating) then Floating
    else if kinds.isEmpty || kinds.contains(Unknown) then Unknown
    else if kinds.contains(Int64) then Int64
    else Int32Overflowing

  private def width(javaType: JavaType): NumericWidth = javaType match {
    case JavaType.Primitive.Byte | JavaType.Primitive.Short | JavaType.Primitive.Int => Int32
    case JavaType.Primitive.Long => Int64
    case JavaType.Primitive.Double | JavaType.Primitive.Float => Floating
    case _ => Unknown
  }

  /** The width `Math.round(value)` returns: `round(double)` gives a `long`, `round(float)` an `int`; a whole number
    * takes `round(float)`, Java's most specific overload (a `long` loses precision there, which Python does not).
    */
  private def rounded(value: JavaExpression[?], locals: Map[String, JavaVariableDeclaration[?]], owner: Option[String]): NumericWidth =
    of(value, locals, owner) match {
      case Floating => if isFloat(value, locals) then Int32 else Int64
      case Int32 => Int32
      case Int32Overflowing | Int64 => Int32Overflowing
      case Unknown => Unknown
    }

  /** Whether `value` is a `float` as the source shows it: an `f` literal, a cast to `float` or a local declared `float`;
    * other decimals are `double`s.
    */
  private def isFloat(value: JavaExpression[?], locals: Map[String, JavaVariableDeclaration[?]]): Boolean = value match {
    case JavaLiteral(_, JavaLiteralKind.Decimal, raw) => raw.endsWith("f") || raw.endsWith("F")
    case JavaCast(_, javaType, _) => javaType == JavaType.Primitive.Float
    case JavaParenthesized(_, inner) => isFloat(inner, locals)
    case JavaUnary(_, _, inner) => isFloat(inner, locals)
    case JavaName(_, name) => locals.get(name).exists(_.javaType == JavaType.Primitive.Float)
    case _ => false
  }

  /** The width a call returns: the program's methods by name and arity, or known `java.lang` methods. */
  private def returned(path: Seq[String], values: Seq[JavaExpression[?]], locals: Map[String, JavaVariableDeclaration[?]], owner: Option[String]): NumericWidth = {
    val receiverClass = path.dropRight(1) match {
      case Seq() | Seq("this") => owner
      case Seq(receiver) => Some(locals.get(receiver).fold(receiver)(_.javaType.spelling))
      case _ => None
    }
    val returns = facts.methods.filter((cls, name, arity, _) => name == path.last && arity == values.size &&
      (receiverClass.contains(cls) || (path.size == 1 && cls.isEmpty))).flatMap(_._4).map(width).distinct
    if returns.nonEmpty then returns match {
      case Seq(only) => only
      case _ => Unknown
    } else path.mkString(".").stripPrefix("java.lang.") match {
      case "Math.sqrt" | "Math.pow" | "Math.floor" | "Math.random" | "Double.parseDouble" => Floating
      case "Integer.parseInt" => Int32
      case "Math.abs" | "Math.max" | "Math.min" => promoted(values.map(of(_, locals, owner)))
      case "Math.floorDiv" | "Math.floorMod" => promoted(values.map(of(_, locals, owner))) match {
        case Int32Overflowing => Int32
        case other => other
      }
      case "Math.round" => values match {
        case Seq(value) => rounded(value, locals, owner)
        case _ => Unknown
      }
      case _ => Unknown
    }
  }
}

private[javacode] object JavaNumericWidths {
  def isIntegral(javaType: JavaType): Boolean = javaType match {
    case JavaType.Primitive.Byte | JavaType.Primitive.Short | JavaType.Primitive.Int | JavaType.Primitive.Long => true
    case _ => false
  }

  def isFractional(javaType: JavaType): Boolean = javaType == JavaType.Primitive.Double || javaType == JavaType.Primitive.Float

  /** The dotted path of a name, `this` or a member of them, e.g. `this.pen.color`. */
  def path(value: JavaExpression[?]): Option[Seq[String]] = value match {
    case JavaName(_, name) => Some(Seq(name))
    case JavaThis(_) => Some(Seq("this"))
    case JavaFieldAccess(_, receiver, name) => path(receiver).map(_ :+ name)
    case _ => None
  }
}
