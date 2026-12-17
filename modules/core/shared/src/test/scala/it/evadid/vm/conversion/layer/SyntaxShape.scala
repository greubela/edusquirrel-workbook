package it.evadid.vm.conversion.layer

/** A syntax tree written out without its positions, for specs comparing what a grammar or pattern builds:
  * `Name(child child)`, lists as `[a b]`, pairs as `(a b)`. */
object SyntaxShape {
  def of(value: Any): String = value match {
    case product: Product if product.productArity == 0 => product.productPrefix
    case Some(inner) => s"Some(${of(inner)})"
    case values: Seq[?] => values.map(of).mkString("[", " ", "]")
    case (left, right) => s"(${of(left)} ${of(right)})"
    case product: Product =>
      product.productIterator.filterNot(value => value.isInstanceOf[SourceSpan] || value.isInstanceOf[Origin]).map(of)
        .mkString(s"${product.productPrefix}(", " ", ")")
    case other => other.toString
  }
}
