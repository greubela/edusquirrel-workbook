package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python}
import it.evadid.vm.code.defining.BeIntrinsic

/** Conversions between numbers and text: Java's parsing and `String.valueOf`; Python's `int`, `float`, `str` and
  * `bool` are the shared names, Java's casts are read by its lowering.
  */
private[vm] object ConversionIntrinsics extends IntrinsicTheme {
  /** The shared conversion a Java primitive cast means: `(int)` truncates like `int`, `(double)` converts like `float`. */
  def javaCast(javaTypeName: String): Option[String] = javaTypeName match {
    case "int" | "long" | "short" | "byte" => Some("int")
    case "double" | "float" => Some("float")
    case _ => None
  }

  import IntrinsicTheme.shared

  /** The shared conversions, which the binder reads by name in every language ([[IntrinsicSpellings.reservedNames]]). */
  val names: Set[String] = Set("int", "float", "str")

  override val unsupported: Seq[UnsupportedCall] =
    Seq(Seq("isinstance"), Seq("type")).map(UnsupportedCall(Python, _)) ++
      Seq(Seq("Integer", "toString"), Seq("Long", "toString"), Seq("Double", "toString")).map(UnsupportedCall(Java, _))

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("Integer", "parseInt"), None, None, shared(BeIntrinsic.ToInteger)),
    IntrinsicSpelling(Java, Seq("Double", "parseDouble"), None, None, shared(BeIntrinsic.ToNumber)),
    IntrinsicSpelling(Java, Seq("String", "valueOf"), None, None, shared(BeIntrinsic.ToText)),
    IntrinsicSpelling(ArduinoC, Seq("String"), Some(1), None, shared(BeIntrinsic.ToText)))
}
