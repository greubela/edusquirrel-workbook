package it.evadid.homepage.webElements.editor.code.uml

/** A measured class box, in the diagram row's content coordinates. */
final case class UmlRelationBox(left: Double, top: Double, width: Double, height: Double) {
  def right: Double = left + width
  def bottom: Double = top + height
  def x: Double = left + width / 2
  def y: Double = top + height / 2
}
