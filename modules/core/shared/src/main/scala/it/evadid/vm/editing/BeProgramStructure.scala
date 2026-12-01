package it.evadid.vm.editing

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeVisibility}
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeChildRole.{BodySequence, ExpressionInSequence, MethodInClass}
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

/** The declarations of a program that a block editor shows and extends: classes, functions and methods in the
  * main sequence (free scripts excluded), and the variables a focused body can use. Edits return the program or
  * why they are not possible; new definitions go after the leading definitions of the main sequence, so that the
  * statements after them can call them in every language.
  */
object BeProgramStructure {

  /** One function or method with where it is defined. */
  final case class Definition(path: BeNodePath, owner: Option[BeDefineClass], function: BeDefineFunction) {
    def name: String = owner.filter(_ => function.functionTypeInfo.funcType == Constructor)
      .fold(function.functionTypeInfo.displayName.spelling())(_.name.spelling())
  }

  /** Types offered for new variables, parameters and attributes. */
  val offeredTypes: Seq[BeDataType] = Seq(BeDataType.Int, BeDataType.Numeric, BeDataType.Boolean, BeDataType.String)

  /** A type's initial value: `0`, `0.0`, `False`, `""`, as the parsers read these literals. */
  def defaultValue(dataType: BeDataType): BeExpression = BeUseValue(BeDataValueLiteral(dataType match {
    case BeDataType.Int => "0"
    case BeDataType.Numeric => "0.0"
    case BeDataType.Boolean => "False"
    case BeDataType.String => "\"\""
    case _ => "None"
  }), None)

  /** Language-neutral type names for the class diagram and dialogs. */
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

  /** Top-level functions (not free scripts), then each class's methods. */
  def definitions(program: BeProgram): Seq[Definition] = {
    val functions = mainBody(program).zipWithIndex.collect {
      case (function: BeDefineFunction, index) if !BeProgram.isUnusedCode(function) =>
        Definition(BeFreeScripts.main / ExpressionInSequence(index), None, function)
    }
    functions ++ classes(program).flatMap((path, owner) => owner.methods.zipWithIndex.map((method, index) =>
      Definition(path / MethodInClass(index), Some(owner), method)))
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
        case function: BeDefineFunction => function.inputs ++ assigned(function.body)
        case _ => Nil
      }
    }
    (local ++ globals).distinctBy(_.name.universalInterpretation())
  }

  private val identifier = "[A-Za-z_][A-Za-z0-9_]*".r

  /** A name usable in every language, not yet taken among `taken`. */
  def validName(name: String, taken: Seq[BeEntityName]): Either[String, BeEntityName] = {
    val trimmed = name.trim
    if !identifier.matches(trimmed) then Left("invalid")
    else {
      val entity = BeEntityName.fromCodeString(trimmed)
      if taken.exists(_.universalInterpretation() == entity.universalInterpretation()) then Left("taken") else Right(entity)
    }
  }

  def addClass(program: BeProgram, name: String): Either[String, BeProgram] =
    validName(name, classes(program).map(_._2.name)).flatMap(entity => addDefinition(program, BeDefineClass(entity, Nil, Nil)))

  /** Adds a function to the program, or a method to the class at `owner`; returns the program and its focus. */
  def addFunction(program: BeProgram, owner: Option[BeNodePath], name: String, parameters: List[BeDefineVariable],
                  result: Option[BeDataType], visibility: BeVisibility = BeVisibility.Public): Either[String, (BeProgram, BeFocus)] = {
    val output = result.map(BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), _))
    owner match {
      case None =>
        for {
          entity <- validName(name, definitions(program).filter(_.owner.isEmpty).map(_.function.functionTypeInfo.displayName))
          function = BeDefineFunction(parameters, output, BeExpression.pass, BeDefineFunction.functionInfo(entity))
          edited <- addDefinition(program, function)
          path <- definitions(edited).find(_.function == function).map(_.path).toRight("missing")
        } yield edited -> BeFocus.Function(path)
      case Some(classPath) =>
        for {
          definition <- classes(program).find(_._1 == classPath).map(_._2).toRight("No class there.")
          entity <- validName(name, definition.methods.flatMap(_.functionTypeInfo.isNamed))
          method = BeDefineFunction(parameters, output, BeExpression.pass,
            BeFunctionTypeInfo(Some(definition.copy(methods = Nil)), Some(entity), Method), visibility = visibility)
          edited <- BeProgramEditing.replace(program, classPath, definition.copy(methods = definition.methods :+ method))
        } yield edited -> BeFocus.Function(classPath / MethodInClass(definition.methods.size))
    }
  }

  def addAttribute(program: BeProgram, classPath: BeNodePath, name: String, dataType: BeDataType,
                   visibility: BeVisibility = BeVisibility.Public): Either[String, BeProgram] =
    for {
      definition <- classes(program).find(_._1 == classPath).map(_._2).toRight("No class there.")
      entity <- validName(name, definition.attributes.map(_.name))
      attribute = BeDefineVariable(entity, dataType, Some(defaultValue(dataType)), visibility)
      edited <- BeProgramEditing.replace(program, classPath, definition.copy(attributes = definition.attributes :+ attribute))
    } yield edited

  /** A new variable of `dataType`, initialised with its default value. */
  def newVariable(program: BeProgram, focus: BeFocus, name: String, dataType: BeDataType): Either[String, BeAssignVariable] =
    validName(name, knownVariables(program, focus).map(_.name))
      .map(entity => BeAssignVariable(BeDefineVariable(entity, dataType), defaultValue(dataType)))

  /** Renames the class at `classPath` wherever the program names that class: its definition (also as the owner of its
    * methods and constructor), class types and `this`. Only class positions change, so a variable, parameter or
    * method that happens to have the class's name keeps it.
    */
  def renameClass(program: BeProgram, classPath: BeNodePath, name: String): Either[String, BeProgram] =
    for {
      definition <- classes(program).find(_._1 == classPath).map(_._2).toRight("No class there.")
      entity <- validName(name, classes(program).map(_._2.name).filterNot(_ == definition.name))
    } yield {
      val (from, to) = (upickle.default.writeJs(definition.name), upickle.default.writeJs(entity))
      // Class names are the `name` of a class definition (the object with attributes and methods) and the
      // `className` of a class type or of `this`; no other node has these fields.
      def isClass(fields: collection.Map[String, ujson.Value]) = fields.contains("attributes") && fields.contains("methods")
      def replaced(json: ujson.Value): ujson.Value = json match {
        case ujson.Obj(fields) => ujson.Obj.from(fields.map {
          case ("className", value) if value == from => "className" -> to
          case ("name", value) if value == from && isClass(fields) => "name" -> to
          case (key, value) => key -> replaced(value)
        })
        case ujson.Arr(values) => ujson.Arr.from(values.map(replaced))
        case other => other
      }
      BeProgram(upickle.default.read[BeExpression](replaced(upickle.default.writeJs(program.fullProgram))))
    }

  /** Removes the class at `classPath`; uses of it elsewhere stay, as when a class is deleted from source code. */
  def deleteClass(program: BeProgram, classPath: BeNodePath): Either[String, BeProgram] =
    classes(program).find(_._1 == classPath).toRight("No class there.").flatMap(_ => BeProgramEditing.remove(program, classPath))

  /** Removes the function or method at `path`; calls of it elsewhere stay, as when it is deleted from source code. */
  def deleteFunction(program: BeProgram, path: BeNodePath): Either[String, BeProgram] =
    definitions(program).find(_.path == path).toRight("No function there.").flatMap { definition =>
      (path.parent, path.lastRole, definition.owner) match {
        case (Some(classPath), Some(MethodInClass(index)), Some(owner)) =>
          BeProgramEditing.replace(program, classPath, owner.copy(methods = owner.methods.patch(index, Nil, 1)))
        case _ => BeProgramEditing.remove(program, path)
      }
    }

  /** The key of a class member in meta information: class and member name, independent of a language's spelling. */
  def memberKey(owner: BeEntityName, member: BeEntityName): String = s"${owner.universalInterpretation()}.${member.universalInterpretation()}"

  /** Every class member's visibility by [[memberKey]]: attributes, static attributes and named methods. */
  /** The key of a class's visibility in meta information. */
  def classKey(owner: BeEntityName): String = owner.universalInterpretation()

  def classVisibilities(expression: BeExpression): Map[String, BeVisibility] =
    expression.subtree.collect { case owner: BeDefineClass => classKey(owner.name) -> owner.visibility }.toMap

  def memberVisibilities(expression: BeExpression): Map[String, it.evadid.vm.code.defining.BeVisibility] =
    expression.subtree.collect { case owner: BeDefineClass => owner }.toSeq.flatMap { owner =>
      (owner.attributes ++ owner.staticAttributes).map(attribute => memberKey(owner.name, attribute.name) -> attribute.visibility) ++
        owner.methods.flatMap(method => method.functionTypeInfo.isNamed.map(found => memberKey(owner.name, found) -> method.visibility)) ++
        // A constructor is keyed by its class's name, as Java spells it.
        owner.methods.filter(_.functionTypeInfo.funcType == BeDefineFunction.Constructor).map(memberKey(owner.name, owner.name) -> _.visibility)
    }.toMap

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

  private def addDefinition(program: BeProgram, definition: BeExpression): Either[String, BeProgram] = {
    val body = mainBody(program)
    val leading = body.takeWhile {
      case function: BeDefineFunction => !BeProgram.isUnusedCode(function)
      case _: BeDefineClass => true
      case _ => false
    }.size
    val sequence = BeProgramEditing.find(program, BeFreeScripts.main).collect { case sequence: BeSequence => sequence }
      .getOrElse(BeExpression.pass)
    BeFreeScripts.withMain(program, sequence.copy(body = body.patch(leading, Seq(definition), 0)))
  }
}
