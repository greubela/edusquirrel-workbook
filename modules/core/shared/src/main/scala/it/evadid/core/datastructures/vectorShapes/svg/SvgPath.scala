package it.evadid.core.datastructures.vectorShapes.svg

import it.evadid.core.datastructures.geometry.Bounds

sealed trait SvgPath {
  def svgPathDString: String
}

object SvgPath {


  case class BuilderBasedSvgPath[T](bounds: Bounds[T], pathBuilder: SvgPathBuilder[T]) extends SvgPath {
    override def svgPathDString: String = pathBuilder.toSvgPathD
  }

}

