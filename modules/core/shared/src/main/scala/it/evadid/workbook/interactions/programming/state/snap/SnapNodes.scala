package it.evadid.workbook.interactions.programming.state.snap

import it.evadid.vm.conversion.snapxml.SnapXmlText
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.{Attribute, Element, Node, SnapElement, Text}

/** Builds Snap documents node by node, as the parser reads them, so writers never read XML text again. */
object SnapNodes {
  /** An element as the parser reads `<tag a="v">children</tag>`: attribute values given unescaped, typed by its tag.
    * Writers build documents with it ([[it.evadid.vm.conversion.snapcode.BeToSnap]]), so no XML text is read again.
    */
  def element(tag: String, attributes: (String, String)*)(children: Node*): SnapElement =
    SnapScalaModel.classify(Element(tag, attributes.map((name, value) => Attribute(name, SnapXmlText.escape(value))).toVector, children.toVector, closing = s"</$tag>"))

  /** An element written `<tag a="v"/>`. */
  def emptyElement(tag: String, attributes: (String, String)*): SnapElement =
    SnapScalaModel.classify(Element(tag, attributes.map((name, value) => Attribute(name, SnapXmlText.escape(value))).toVector, selfClosing = true))

  /** Text content as the parser reads it: escaped, and no node for empty text. */
  def text(value: String): Vector[Node] = if value.isEmpty then Vector.empty else Vector(Text(SnapXmlText.escape(value)))
}
