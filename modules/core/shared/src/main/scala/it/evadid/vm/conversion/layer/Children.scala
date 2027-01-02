package it.evadid.vm.conversion.layer

import it.evadid.vm.conversion.arduinocode.ArduinoAstElement
import it.evadid.vm.conversion.javacode.JavaAstElement
import it.evadid.vm.conversion.pythoncode.PythonAstElement
import it.evadid.vm.conversion.scalacode.ScalaAstElement

/** Typed traversal of one node family. Consumers do not downcast GenericAstElement children. */
private[conversion] trait Children[T] {
  def children(node: T): Seq[T]

  def span(node: T): SourceSpan

  final def subtree(node: T): Iterator[T] = Iterator.single(node) ++ children(node).iterator.flatMap(subtree)
}

private[conversion] object Children {
  def apply[T](using value: Children[T]): Children[T] = value

  given Children[JavaAstElement[Phase.Parsed]] with {
    def children(node: JavaAstElement[Phase.Parsed]): Seq[JavaAstElement[Phase.Parsed]] =
      node.children.collect { case child: JavaAstElement[Phase.Parsed] @unchecked => child }

    def span(node: JavaAstElement[Phase.Parsed]): SourceSpan = node.span
  }

  given Children[PythonAstElement[Phase.Parsed]] with {
    def children(node: PythonAstElement[Phase.Parsed]): Seq[PythonAstElement[Phase.Parsed]] = node.children.collect { case child: PythonAstElement[Phase.Parsed] @unchecked => child }

    def span(node: PythonAstElement[Phase.Parsed]): SourceSpan = node.span
  }

  given Children[ArduinoAstElement[Phase.Parsed]] with {
    def children(node: ArduinoAstElement[Phase.Parsed]): Seq[ArduinoAstElement[Phase.Parsed]] =
      node.children.collect { case child: ArduinoAstElement[Phase.Parsed] @unchecked => child }

    def span(node: ArduinoAstElement[Phase.Parsed]): SourceSpan = node.span
  }

  given Children[ScalaAstElement[Phase.Parsed]] with {
    def children(node: ScalaAstElement[Phase.Parsed]): Seq[ScalaAstElement[Phase.Parsed]] =
      node.children.collect { case child: ScalaAstElement[Phase.Parsed] @unchecked => child }

    def span(node: ScalaAstElement[Phase.Parsed]): SourceSpan = node.span
  }
}
