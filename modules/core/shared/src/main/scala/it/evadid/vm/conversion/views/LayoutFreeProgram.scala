package it.evadid.vm.conversion.views

import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{SourceSpan, SourceText}
import it.evadid.vm.conversion.layer.Origin
import it.evadid.vm.conversion.layer.{UnparsableAstElement, UnsupportedAstElement}

/** A syntax tree without positions or origins, so programs compare regardless of layout: two texts whose Normalized trees have the
  * same layout-free program are the same program. Unreadable and unsupported nodes keep their
  * text, so that different broken code does not compare equal.
  */
private[conversion] enum LayoutFreeProgram {
  case Node(kind: String, parts: Vector[LayoutFreeProgram])
  case Leaf(value: String)

  /** This program with no whitespace in its texts: equal for texts that differ only between their tokens. */
  def withoutWhitespace: LayoutFreeProgram = this match {
    case Node(kind, parts) => Node(kind, parts.map(_.withoutWhitespace))
    case Leaf(value) => Leaf(SourceText.compact(value))
  }
}

private[conversion] object LayoutFreeProgram {
  /** `tree`, read from the module texts `texts`, without its origins. */
  def of(tree: Product, texts: Map[ModuleId, String]): LayoutFreeProgram = {
    def go(value: Any): LayoutFreeProgram = value match {
      case node: (UnparsableAstElement | UnsupportedAstElement) =>
        Node(node.getClass.getSimpleName, Vector(Leaf(node.span.text(texts(node.origin.module)))))
      case _: (Origin | SourceSpan) => Leaf("")
      case product: Product if product.productArity > 0 => Node(product.productPrefix, product.productIterator.map(go).toVector)
      case values: Iterable[?] => Node("", values.iterator.map(go).toVector)
      case other => Leaf(other.toString)
    }

    go(tree)
  }
}
