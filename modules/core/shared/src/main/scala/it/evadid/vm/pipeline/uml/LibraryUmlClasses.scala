package it.evadid.vm.pipeline.uml

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage}
import it.evadid.core.datastructures.uml.*
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.code.defining.{BeDefineFunction, BeDependency, BeIntrinsic}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.pipeline.intrinsics.{IntrinsicSpellings, SystemIntrinsics}
import it.evadid.vm.pipeline.intrinsics.CoreLibrary
import it.evadid.vm.types.BeDataType

/** Read-only boxes of the libraries a program calls, built from the libraries' own definitions (the turtle class, the
  * core library's functions) and spelled as the language calls them ([[IntrinsicSpellings]]), so no library text is
  * written and read again. A call `Owner.function` is a static function of the box `Owner`; a call through a field
  * (`System.out.println`) is a static field of its owner and a function of the field's class; a call by its plain name
  * is a function of the module that provides it (Python's `builtins` for the language's own functions).
  */
object LibraryUmlClasses {
  def apply(language: ProgrammingLanguage, dependency: BeDependency): Vector[UmlClass] = {
    val functions = KnownDependencies.intrinsicsOf(dependency).toVector.flatMap {
      case BeIntrinsic.Turtle => TurtleCommand.turtleClass.methods.map(method => Seq("turtle", method.functionTypeInfo.displayName.universalInterpretation()) -> method)
      case intrinsic => CoreLibrary.builtinFunctionsByName.toVector.sortBy(_._1).collect {
        case (name, function) if function.intrinsic.contains(intrinsic) => Seq(name) -> function
      }
    }
    val module = if dependency.definition(language).exists(_.contains("\n")) then dependency.structureName.universalInterpretation() else "builtins"
    val calls = functions.flatMap((shared, function) => written(language, shared, function).map(_ -> function)) ++
      arithmeticHelpers(language, dependency)
    boxes(language, calls, module)
  }

  /** How `language` calls the shared function `shared`: its spelling, or Python's own name. Python prints to the error
    * stream with `print(…, file=sys.stderr)`, so `print_to_err` is no Python function.
    */
  private def written(language: ProgrammingLanguage, shared: Seq[String], function: BeDefineFunction): Option[Seq[String]] =
    IntrinsicSpellings.spelling(language, shared, function.inputs.size)
      .orElse(Option.when(language != Java && shared != Seq("print_to_err"))(shared))

  /** Java's arithmetic helper `WorkbookMath` (its calls as Java writes them), whose methods take a value and a divisor. */
  private def arithmeticHelpers(language: ProgrammingLanguage, dependency: BeDependency): Vector[(Seq[String], BeDefineFunction)] =
    if dependency != KnownDependencies.modulo || language != Java then Vector.empty
    else KnownDependencies.arithmeticMethods.keys.toVector.sorted.map { method =>
      val inputs = List("value", "divisor").map(name => it.evadid.vm.code.defining.BeDefineVariable(BeEntityName.fromCodeString(name), BeDataType.Numeric))
      Seq("WorkbookMath", method) -> BeDefineFunction(inputs, Some(it.evadid.vm.code.defining.BeDefineVariable(BeEntityName.fromCodeString("result"),
        BeDataType.Numeric)), it.evadid.vm.code.abstractions.BeExpression.pass, BeDefineFunction.functionInfo(BeEntityName.fromCodeString(method)))
    }

  private def boxes(language: ProgrammingLanguage, calls: Vector[(Seq[String], BeDefineFunction)], module: String): Vector[UmlClass] = {
    def typeText(dataType: BeDataType) = dataType.formatTypeForDisplay.getInLanguage(language)
    def function(owner: String, name: String, definition: BeDefineFunction, static: Boolean) = {
      val parameters = definition.inputs.map(input => s"${input.name.spelling()}: ${typeText(input.variableType)}").mkString(", ")
      // A function without a result shows Java's `void`; Python leaves its `None` out, as its declarations do.
      val result = Some(typeText(definition.outputs.map(_.variableType).getOrElse(BeDataType.Unit))).filterNot(_ == "None").fold("")(": " + _)
      UmlMember(UmlEntityKey(owner, Some(UmlMemberKey(UmlEntityKind.Function, name, 0))), s"${UmlVisibility.Public.symbol}$name($parameters)$result",
        UmlVisibility.Public, static, isAbstract = false, code = "")
    }
    def attribute(owner: String, name: String, typeName: String) =
      UmlMember(UmlEntityKey(owner, Some(UmlMemberKey(UmlEntityKind.Attribute, name, 0))), s"${UmlVisibility.Public.symbol}$name: $typeName",
        UmlVisibility.Public, isStatic = true, isAbstract = false, code = "")
    val members: Vector[(String, Either[UmlMember, UmlMember])] = calls.flatMap { (path, definition) =>
      path match {
        case Seq(name) => Vector(module -> Right(function(module, name, definition, static = true)))
        case Seq(owner, name) => Vector(owner -> Right(function(owner, name, definition, static = true)))
        case Seq(owner, field, name) =>
          val fieldClass = SystemIntrinsics.javaFieldClasses.getOrElse(Seq(owner, field), field.capitalize)
          Vector(owner -> Left(attribute(owner, field, fieldClass)), fieldClass -> Right(function(fieldClass, name, definition, static = false)))
        case _ => Vector.empty
      }
    }
    members.map(_._1).distinct.map { owner =>
      val own = members.collect { case (`owner`, member) => member }
      UmlClass(BeEntityName.fromCodeString(owner), owner, "", isAbstract = false, own.collect { case Left(member) => member }.distinctBy(_.name),
        own.collect { case Right(member) => member }.distinctBy(_.label), UmlClassOrigin.Library)
    }
  }
}
