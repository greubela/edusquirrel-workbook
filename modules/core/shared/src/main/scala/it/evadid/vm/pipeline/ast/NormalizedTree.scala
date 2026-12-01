package it.evadid.vm.pipeline.ast

import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.parsed.{UnparsableAstElement, UnsupportedAstElement}

/** A syntax tree without positions, so programs compare regardless of layout: two texts whose trees (after the reading
  * patterns) have the same normalized tree are the same normalized program. Unreadable and unsupported nodes keep their
  * text, so that different broken code does not compare equal.
  */
enum NormalizedTree {
  case Node(kind: String, parts: Vector[NormalizedTree])
  case Leaf(value: String)
}

object NormalizedTree {
  /** `tree`, whose spans refer to `source`, without its spans. */
  def of(tree: Product, source: String): NormalizedTree = {
    def go(value: Any): NormalizedTree = value match {
      case node: (UnparsableAstElement | UnsupportedAstElement) => Node(node.getClass.getSimpleName, Vector(Leaf(node.span.text(source))))
      case _: SourceSpan => Leaf("")
      case product: Product if product.productArity > 0 => Node(product.productPrefix, product.productIterator.map(go).toVector)
      case values: Iterable[?] => Node("", values.iterator.map(go).toVector)
      case other => Leaf(other.toString)
    }
    go(tree)
  }
}
