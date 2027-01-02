package it.evadid.vm.editing.tree

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeFunctionWithBody, BeDefineVariable}
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.editing.text.StructureEdits.Refusal
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.types.BeChildRole.{BodySequence, ConstructorInClass, ExpressionInSequence, MethodInClass}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** Where the editor edits statements: the main program or one function or method body. */
enum BeFocus {
  case Main
  /** The function or method at `path`. */
  case Function(path: BeNodePath)

  /** The sequence holding the focused statements. */
  def body: BeNodePath = this match {
    case Main => BeFreeScripts.main
    case Function(path) => path / BodySequence(0)
  }
}

/** The bodies a block editor can edit (main, functions and methods in the main sequence; free scripts excluded) and
  * the variables a focused body can use. Edits return the program or why they are not possible. Classes, functions
  * and members are added, renamed and deleted through the class diagrams of the parsed languages, not here.
  */
object BeProgramStructure {

  /** One function or method with where it is defined. */
  final case class Definition(path: BeNodePath, owner: Option[BeDefineClass], function: BeFunctionWithBody) {
    def name: String = function.signature.name.spelling()
  }

  /** Types offered for new variables. */
  val offeredTypes: Seq[BeDataType] = Seq(BeDataType.Int, BeDataType.Numeric, BeDataType.Boolean, BeDataType.String)

  /** A type's initial value: `0`, `0.0`, `False`, `""`, as the parsers read these literals. */
  def defaultValue(dataType: BeDataType): BeExpression = BeUseValue(BeDataValueLiteral(dataType match {
    case BeDataType.Int => "0"
    case BeDataType.Numeric => "0.0"
    case BeDataType.Boolean => "False"
    case BeDataType.String => "\"\""
    case _ => "None"
  }), None)

  /** Language-neutral type names for the variable dialog. */
  def typeName(dataType: BeDataType): String = dataType match {
    case BeDataType.Int => "int"
    case BeDataType.Numeric => "decimal"
    case BeDataType.Boolean => "boolean"
    case BeDataType.String => "text"
    case BeDataType.Date => "date"
    case BeDataType.ClassType(name) => name.spelling()
    case _ => "any"
  }

  private def mainBody(program: BeProgram): List[BeExpression] =
    BeProgramEditing.find(program, BeFreeScripts.main).collect { case sequence: BeSequence => sequence.body.toList }.getOrElse(Nil)

  def classes(program: BeProgram): Seq[(BeNodePath, BeDefineClass)] =
    mainBody(program).zipWithIndex.collect { case (definition: BeDefineClass, index) => BeFreeScripts.main / ExpressionInSequence(index) -> definition }

  /** Top-level functions (not free scripts), then each class's methods that have a body. */
  def definitions(program: BeProgram): Seq[Definition] = {
    val functions = mainBody(program).zipWithIndex.collect {
      case (function: BeFunctionWithBody, index) if !BeProgram.isUnusedCode(function) =>
        Definition(BeFreeScripts.main / ExpressionInSequence(index), None, function)
    }
    functions ++ classes(program).flatMap((path, owner) => owner.constructor.map(Definition(path / ConstructorInClass, Some(owner), _)).toSeq ++
      owner.methods.zipWithIndex.collect { case (method: BeFunctionWithBody, index) => Definition(path / MethodInClass(index), Some(owner), method) })
  }

  /** The focus of a function path, if it still names a function. */
  def focusOf(program: BeProgram, path: BeNodePath): Option[BeFocus] =
    definitions(program).find(_.path == path).map(definition => BeFocus.Function(definition.path))

  /** Whether `focus` still exists in `program`; edits elsewhere may have removed it. */
  def exists(program: BeProgram, focus: BeFocus): Boolean = focus match {
    case BeFocus.Main => true
    case BeFocus.Function(path) => definitions(program).exists(_.path == path)
  }

  /** Variables a statement of `focus` can assign: the program's globals, and a function's parameters and locals. */
  def knownVariables(program: BeProgram, focus: BeFocus): Seq[BeDefineVariable] = {
    def assigned(expression: BeExpression): Seq[BeDefineVariable] = expression match {
      case _: BeDefineFunction | _: BeDefineClass => Nil
      case BeAssignVariable(target, value) => target +: assigned(value)
      case variable: BeDefineVariable => Seq(variable)
      case other => BeProgramEditing.children(other).flatMap((_, child) => assigned(child))
    }

    val globals = mainBody(program).flatMap(assigned)
    val local = focus match {
      case BeFocus.Main => Nil
      case BeFocus.Function(path) => BeProgramEditing.find(program, path).toSeq.flatMap {
        case function: BeFunctionWithBody => function.signature.inputs ++ assigned(function.body)
        case _ => Nil
      }
    }
    (local ++ globals).distinctBy(_.name.universalInterpretation())
  }

  /** A name usable in every language ([[SourceNames.isName]]; reserved words are kept apart when written), not yet
    * taken among `taken`; else why not ([[Refusal.InvalidName]], [[Refusal.Exists]]), as the text editors' structure edits
    * name it.
    */
  def validName(name: String, taken: Seq[BeEntityName]): Either[Refusal, BeEntityName] = {
    val trimmed = name.trim
    if !SourceNames.isName(trimmed) then Left(Refusal.InvalidName)
    else {
      val entity = BeEntityName.fromCodeString(trimmed)
      if taken.exists(_.universalInterpretation() == entity.universalInterpretation()) then Left(Refusal.Exists) else Right(entity)
    }
  }

  /** A new variable of `dataType`, initialised with its default value. */
  def newVariable(program: BeProgram, focus: BeFocus, name: String, dataType: BeDataType): Either[Refusal, BeAssignVariable] =
    validName(name, knownVariables(program, focus).map(_.name))
      .map(entity => BeAssignVariable(BeDefineVariable(entity, dataType), defaultValue(dataType)))

  /** Sets an existing `variable` to its type's default value. */
  def assignment(variable: BeDefineVariable): BeAssignVariable = BeAssignVariable(variable, defaultValue(variable.variableType))

  /** Makes the assignment at `path` set `variable`; a value the variable cannot take becomes its default. */
  def retarget(program: BeProgram, path: BeNodePath, variable: BeDefineVariable): Either[String, BeProgram] =
    BeProgramEditing.find(program, path) match {
      case Some(BeAssignVariable(_, value)) =>
        val fits = variable.variableType.canTakeValuesFrom(value.staticInformationExpression.staticType).possibleWithoutSyntaxErrors
        BeProgramEditing.replace(program, path, BeAssignVariable(variable, if fits then value else defaultValue(variable.variableType)))
      case _ => Left(s"No assignment at $path.")
    }
}
