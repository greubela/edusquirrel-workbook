package it.evadid.vm.conversion.views

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.arduinocode.*
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.layer.Phase.Parsed

/** Arduino C's declaration instance: each `struct` is a class of its fields, the sketch's functions (a prototype one
  * without a body) and globals are module code's functions and attributes, all public and static as C knows no
  * other. Types are spelled as written and read as reading lowers them ([[ArduinoTypeLowering]]).
  */
private[conversion] object ArduinoDeclarationQueries extends Declarations[ArduinoAstElement[Parsed]] {
  private val modifiers = DeclarationModifiers(BeVisibility.Public, isStatic = true)

  def apply(source: String, tree: ArduinoAstElement[Parsed]): ProgramDeclarations = {
    def code(node: ArduinoAstElement[Parsed]) = node.span.text(source)

    def attribute(value: ArduinoVariableDeclaration[Parsed], owner: Option[String]) = AttributeDeclaration(value.name, owner,
      if owner.isEmpty then modifiers else modifiers.copy(isStatic = false), Some(value.arduinoType.spelling),
      Some(ArduinoTypeLowering.lowered(value.arduinoType)), value.value.map(code), value.span, code(value).trim)

    def function(value: ArduinoFunctionDef[Parsed]) = FunctionDeclaration(value.name, None, modifiers, Some(value.returnType.spelling),
      ArduinoTypeLowering.result(value.returnType), value.returnType.spelling != "void", value.parameters.map(parameter => ParameterDeclaration(parameter.name,
        Some(parameter.arduinoType.spelling), Some(ArduinoTypeLowering.lowered(parameter.arduinoType)), code(parameter))),
      value.body.nonEmpty, isConstructor = false, value.span, value.span, code(value), value.body.map(_.span))

    val nodes = tree match {
      case sketch: ArduinoSketch[Parsed] => sketch.statements
      case statement: ArduinoStatement[Parsed] => Vector(statement)
      case _ => Vector.empty
    }
    val lines = SourceLines(source)
    val classes = nodes.collect { case struct: ArduinoStructDef[Parsed] =>
      val body = lines.span(source.indexOf('{', struct.span.start).max(struct.span.start) + 1, source.lastIndexOf('}', struct.span.end).max(struct.span.start))
      ClassDeclaration(struct.name, struct.span, body, None, struct.fields.map(attribute(_, Some(struct.name))), DeclarationModifiers(BeVisibility.Public))
    }
    ProgramDeclarations(classes, nodes.collect { case value: ArduinoFunctionDef[Parsed] => function(value) },
      nodes.collect { case value: ArduinoVariableDeclaration[Parsed] => attribute(value, None) },
      preamble = nodes.collect { case include: ArduinoInclude[Parsed] => include.span })
  }
}
