package it.evadid.vm.pipeline.views

import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.layer.Origin
import it.evadid.vm.pipeline.parsed.{UnparsableAstElement, UnsupportedAstElement}

/** A syntax tree without positions or origins, so programs compare regardless of layout: two texts whose Normalized trees have the
  * same layout-free program are the same program. Unreadable and unsupported nodes keep their
  * text, so that different broken code does not compare equal.
  */
enum LayoutFreeProgram {
  case Node(kind: String, parts: Vector[LayoutFreeProgram])
  case Leaf(value: String)
}

object LayoutFreeProgram {
  /** `tree`, whose spans refer to `source`, without its spans. */
  def of(tree: Product, source: String): LayoutFreeProgram = {
    def go(value: Any): LayoutFreeProgram = value match {
      case node: (UnparsableAstElement | UnsupportedAstElement) => Node(node.getClass.getSimpleName, Vector(Leaf(node.span.text(source))))
      case _: (Origin | SourceSpan) => Leaf("")
      case product: Product if product.productArity > 0 => Node(product.productPrefix, product.productIterator.map(go).toVector)
      case values: Iterable[?] => Node("", values.iterator.map(go).toVector)
      case other => Leaf(other.toString)
    }
    go(tree)
  }
}
