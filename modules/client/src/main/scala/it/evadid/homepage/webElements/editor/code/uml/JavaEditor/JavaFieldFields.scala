package it.evadid.homepage.webElements.editor.code.uml.JavaEditor

/** The draft of an attribute in [[JavaStructureDialog]]. */
private[JavaEditor] final case class JavaFieldFields(name: String = "value", javaType: String = "int", initializer: String = "",
    visibility: String = "private", isStatic: Boolean = false)
