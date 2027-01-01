package it.evadid.vm.conversion.dependencies

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.vm.conversion.layer.SourceText.indent
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.defining.BeFunctionSignature
import it.evadid.vm.naming.NamingStyle
import it.evadid.vm.types.BeDataType

/** The Java `Turtle` class (`resources/libraries/java/Turtle.java`) for a program that leaves the workbook. */
private[vm] object JavaTurtleLibrary {
  private def javaType(dataType: BeDataType): String =
    if dataType == BeDataType.String then "String" else if dataType == BeDataType.AnyType then "Object" else "double"

  /** The class with forwarding methods for the turtle spellings `calledNames` the program calls that it does not declare:
    * the workbook accepts `Turtle.right`, `Turtle.fd`, … as aliases.
    */
  def exportSource(calledNames: Set[String]): String = {
    val declared = TurtleOperations.turtleClass.methods.map(definition => TurtleIntrinsics.javaName(TurtleOperations.operationOf(definition.signature))).toSet
    val aliases = calledNames.toSeq.sorted.filterNot(declared).flatMap { alias =>
      TurtleIntrinsics.named(alias).flatMap(_.definition).map { target =>
        val inputs = target.inputs.map(_.name.getNameIn(English, NamingStyle.CamelCase))
        val parameters = target.inputs.zip(inputs).map((input, name) => s"${javaType(input.variableType)} $name").mkString(", ")
        s"    public static void $alias($parameters) {\n        ${TurtleIntrinsics.javaName(TurtleOperations.operationOf(target))}(${inputs.mkString(", ")});\n    }"
      }
    }
    LibraryTexts.Java.Turtle.trim.stripSuffix("}") + aliases.map("\n" + _ + "\n").mkString + "}"
  }
}
