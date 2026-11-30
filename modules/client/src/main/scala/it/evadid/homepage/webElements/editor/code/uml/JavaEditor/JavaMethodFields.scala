package it.evadid.homepage.webElements.editor.code.uml.JavaEditor

/** The draft of a method in [[JavaStructureDialog]]. */
private[JavaEditor] final case class JavaMethodFields(name: String = "newFunction", returnType: String = "void",
    parameters: String = "", isStatic: Boolean = true)
