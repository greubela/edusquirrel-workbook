package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*

/** A button of the class diagram. */
final case class UmlAction(label: Signal[String], run: () => Unit)
