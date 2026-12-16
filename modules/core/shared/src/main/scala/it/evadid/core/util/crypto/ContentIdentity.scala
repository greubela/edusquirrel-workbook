package it.evadid.core.util.crypto

import java.math.MathContext

/** Canonical parameter encoding: maps/sets are unordered; sequences retain their order. Nested products are
  * identified by their constructor name and parameters, not their package.
  */
object ContentIdentity {
  def json(value: Any): ujson.Value = value match {
    case null => ujson.Null
    case value: ujson.Value => value
    case value: String => ujson.Str(value)
    case value: Boolean => ujson.Bool(value)
    case value: Char => ujson.Obj("char" -> value.toString)
    case value: BigDecimal => ujson.Obj("decimal" -> value.bigDecimal.stripTrailingZeros.toPlainString)
    case value: BigInt => ujson.Obj("integer" -> value.toString)
    case value: Long => ujson.Obj("long" -> value.toString)
    case value: java.lang.Number =>
      val number = value.doubleValue()
      if number.isNaN || number.isInfinity then ujson.Obj("number" -> number.toString)
      else ujson.Num(if number == 0 then 0 else number)
    case value: collection.Map[?, ?] =>
      val pairs = value.iterator.map((key, item) => ujson.Arr(json(key), json(item))).toList.sortBy(text)
      ujson.Obj("map" -> ujson.Arr.from(pairs))
    case value: collection.Set[?] => ujson.Obj("set" -> ujson.Arr.from(value.iterator.map(json).toList.sortBy(text)))
    case value: Seq[?] => ujson.Obj("sequence" -> ujson.Arr.from(value.map(json)))
    case value: Product => ujson.Obj("constructor" -> value.productPrefix, "parameters" -> parameters(value))
    case value => throw IllegalArgumentException(s"No canonical identity encoding for ${value.getClass.getName}; provide identityContent explicitly")
  }

  /** A product identified by an explicit stable `name` instead of its constructor. */
  def typed(name: String, value: Product): ujson.Value = ujson.Obj("type" -> name, "parameters" -> parameters(value))

  private def parameters(value: Product): ujson.Value =
    ujson.Obj.from(value.productElementNames.zip(value.productIterator).map((name, item) => name -> json(item)))

  /** The canonical text of `value`, alike on every platform: compact JSON with the members of each object sorted by
    * name, and numbers as ECMAScript prints them ([[number]]); arrays keep their order.
    */
  def text(value: ujson.Value): String = {
    val out = new java.lang.StringBuilder()

    def render(value: ujson.Value): Unit = value match {
      case value: ujson.Obj =>
        out.append('{')
        value.value.toSeq.sortBy(_._1).zipWithIndex.foreach { case ((name, item), index) =>
          if index > 0 then out.append(',')
          out.append(ujson.Str(name).render()).append(':')
          render(item)
        }
        out.append('}')
      case value: ujson.Arr =>
        out.append('[')
        value.value.zipWithIndex.foreach { (item, index) =>
          if index > 0 then out.append(',')
          render(item)
        }
        out.append(']')
      case ujson.Num(value) if !value.isNaN && !value.isInfinite => out.append(number(value))
      case value => out.append(value.render())
    }

    render(value)
    out.toString
  }

  /** `value` as ECMAScript's `Number.prototype.toString` prints it: its shortest round-trip digits, plain from 1e-7
    * up to 1e21 and with an exponent otherwise (`1e-7`, `1.5e+21`), so the JVM's `Double.toString` notation (`1.0E-7`)
    * does not enter a key; a whole number that fits a `Long` prints as one, as ujson writes it.
    */
  private def number(value: Double): String =
    if value == value.toLong then value.toLong.toString
    else {
      val written = new java.math.BigDecimal(java.lang.Double.toString(value.abs)).stripTrailingZeros
      // The JVM writes two digits where one also reads back (4.9E-324); ECMAScript writes the one (5e-324).
      val one = written.round(new MathContext(1))
      val decimal = if written.precision == 2 && one.doubleValue == value.abs then one.stripTrailingZeros else written
      val digits = decimal.unscaledValue.toString
      val size = digits.length
      // The decimal point follows the first `point` digits.
      val point = size - decimal.scale
      val plain =
        if size <= point && point <= 21 then digits + "0" * (point - size)
        else if 0 < point && point <= 21 then digits.take(point) + "." + digits.drop(point)
        else if -6 < point && point <= 0 then "0." + "0" * -point + digits
        else {
          val exponent = point - 1
          (if size == 1 then digits else digits.take(1) + "." + digits.drop(1)) + "e" + (if exponent < 0 then "-" else "+") + exponent.abs
        }
      if value < 0 then "-" + plain else plain
    }

  /** The content key of `value`: the SHA-256 of its canonical [[text]]. */
  def key(value: ujson.Value): String = "sha256:" + Sha256.text(text(value))
}
