package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.Java

/** Conversions between numbers and text: Java's parsing and `String.valueOf`; Python's `int`, `float`, `str` and
  * `bool` are the shared names, Java's casts are read by its lowering.
  */
object ConversionIntrinsics extends IntrinsicTheme {
  import IntrinsicTheme.shared

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("Integer", "parseInt"), None, None, shared("int")),
    IntrinsicSpelling(Java, Seq("Double", "parseDouble"), None, None, shared("float")),
    IntrinsicSpelling(Java, Seq("String", "valueOf"), None, None, shared("str")))
}
