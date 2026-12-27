package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, HumanLanguage}
import it.evadid.core.util.text.CodeStringBuilderMutable
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeIntrinsic}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.intrinsics.{OperatorIntrinsics, SystemIntrinsics, TextIntrinsics}
import it.evadid.vm.conversion.javacode.{JavaCountingLoops, JavaWholeDivision}
import it.evadid.vm.conversion.layer.LayoutStyle
import it.evadid.vm.conversion.layer.SourceText.indent
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout}
import it.evadid.vm.conversion.writing.{PartRole, WrittenPart}
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.modules.{ArduinoFunctionality, ListFunctionality, SystemFunctionality}
import it.evadid.vm.naming.{BeEntityName, NamingStyle, SourceNames}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, StringLiteral}

/** The one writer of Arduino C (decision S-A5 of the Arduino C design): a `BeExpression` as a sketch in the normalized
  * form its reading produces (`i = i + 1`, no `++` or `+=`).
  *
  *  - A class of fields whose only method is a constructor setting each field from its parameter, in field order, is a
  *    `struct`; its constructions are initializer lists (`Pflanze p = {2, 300};`), which only a declaration holds.
  *    While structs are not supported ([[ArduinoUnsupported.structsSupported]]), a class has no Arduino C form.
  *  - Lists are arrays: of their items (`int xs[] = {1, 2};`) or of a fixed number of zeros (`int xs[3];`), read and
  *    set by index. Other list operations, sets, dictionaries and classes with methods have no Arduino C form.
  *  - Texts are `String`s (decision C6b); a text literal joined with `+` is made a `String` first, as C would add to
  *    its address.
  *  - Startup's statements, possibly none, are the body of `setup()`, unless the program defines `setup` itself; the calls `setup()`
  *    and `loop()` that end a program read from Arduino C are its start, not written (decision C4).
  *  - Whole and true division follow Java's rules ([[JavaWholeDivision]]), as Arduino C's `int` is Java's (decision C5).
  */
private[vm] object BeToArduino {
  /** `program` as one sketch, names spelled in `humanLanguage`. */
  def program(program: BeExpression, humanLanguage: HumanLanguage): WrittenPart = {
    val whole = program match {
      case start: BeStartProgram => start
      case sequence: BeSequence => BeStartProgram(Some(sequence))
      case other => BeStartProgram(Some(BeSequence.optionalBody(List(other))))
    }
    val text = new Writer(whole, humanLanguage).sketch(whole)
    WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString(sketchName), sketchName, text)
  }

  /** One statement or value as Arduino C, e.g. for labels and messages. */
  def fragment(expression: BeExpression, humanLanguage: HumanLanguage): String = expression match {
    case whole: BeStartProgram => program(whole, humanLanguage).text
    case other =>
      val writer = new Writer(other, humanLanguage)
      writer.node(other, Scope(Set.empty, None))
  }

  /** The name of the sketch's part. */
  val sketchName = "sketch"

  private def noForm(what: String): Nothing = throw ProgrammingConversionException.unsupported(UnsupportedReason.NoArduinoForm(what))

  /** The names declared so far and the result type of the function being written. */
  private final case class Scope(declared: Set[String], returnType: Option[BeDataType]) {
    def declaring(name: String): Scope = copy(declared = declared + name)
  }

  private final class Writer(root: BeExpression, humanLanguage: HumanLanguage) {
    private def entityName(name: BeEntityName): String = SourceNames.identifier(name.getNameIn(humanLanguage, NamingStyle.CamelCase), ArduinoC)

    private def variableName(variable: BeDefineVariable): String = entityName(variable.name)

    private def functionName(definition: BeDefineFunction): String = entityName(definition.functionTypeInfo.displayName)

    /** A struct's name as its type is spelled ([[BeDataType.ClassType]]). */
    private def structName(name: BeEntityName): String = BeDataType.ClassType(name).formatTypeForDisplay.getInLanguage(ArduinoC)

    private val structs: Set[String] = root.subtree.collect { case owner: BeDefineClass => structName(owner.name) }.toSet

    // Program

    def sketch(whole: BeStartProgram): String = {
      val (program, entryBody) = EntryFunction.split(whole)
      val layout = ModuleLayout.of(program)
      val ownFunctions = layout.module.collect { case definition: BeDefineFunction => functionName(definition) }.toSet

      // The calls of the program's own `setup` and `loop` that end it (its module code or its entry function's body)
      // are its start.
      def isStart(statement: BeExpression, name: String) = statement match {
        case call: BeFunctionCall => call.target.isInstanceOf[BeCallTarget.Function] && call.arguments.isEmpty && functionName(call.funcDef) == name &&
          ownFunctions(name)
        case _ => false
      }

      val startStatements = ((layout.main.toVector ++ entryBody).filterNot {
        case empty: BeSequence => empty.body.isEmpty
        case _ => false
      }) match {
        case rest :+ setup :+ loop if isStart(setup, ArduinoToNeutral.setupName) && isStart(loop, ArduinoToNeutral.loopName) => rest
        case rest :+ last if isStart(last, ArduinoToNeutral.setupName) || isStart(last, ArduinoToNeutral.loopName) => rest
        case all => all
      }
      // The start's leading assignments of a global declared without a value, of a value that reads no variable and
      // calls only constructors and built-ins, become the global's initializer: Python and Java assign such values at
      // the start, Arduino C declares them with the global.
      val unset = layout.module.collect { case variable: BeDefineVariable if variable.initValue.isEmpty => variableName(variable) }.toSet

      def pure(value: BeExpression) = value.subtree.forall {
        case BeUseValue(BeUseValueReference(_), _) => false
        case call: BeFunctionCall => call.target match {
          case BeCallTarget.Constructor(_) => true
          case _ => call.isOperator || call.funcDef.intrinsic.nonEmpty
        }
        case _ => true
      }

      val initialized = startStatements.takeWhile {
        case BeAssignVariable(target, value) => unset(variableName(target)) && pure(value)
        case _ => false
      }.collect { case BeAssignVariable(target, value) => variableName(target) -> value }.toMap
      val startBody = startStatements.drop(initialized.size)
      if startBody.exists(!_.isInstanceOf[BeSingleLineComment]) && ownFunctions(ArduinoToNeutral.setupName) then
        noForm("statements beside setup()")
      val scope = Scope(layout.module.collect {
        case BeAssignVariable(target, _) => variableName(target)
        case variable: BeDefineVariable => variableName(variable)
      }.toSet, None)
      // Each member and whether it is a global; consecutive globals form one group, other members stand apart.
      val members = layout.module.map {
        case BeAssignVariable(target, value) => true -> s"${declaration(target, Some(value), scope)};"
        case variable: BeDefineVariable => true -> s"${declaration(variable, variable.initValue.orElse(initialized.get(variableName(variable))), scope)};"
        case comment: BeSingleLineComment => true -> statement(comment, scope)
        case other => false -> statement(other, scope)
      }
      // A sketch always has a setup(): the program's own, else its start, which may be empty.
      val setup = Option.when(!ownFunctions(ArduinoToNeutral.setupName))(s"void ${ArduinoToNeutral.setupName}() {${indentBody(statements(startBody, scope.copy(declared = Set.empty)))}\n}")
      val grouped = members.foldLeft(Vector.empty[(Boolean, String)]) {
        case (done, (true, global)) if done.lastOption.exists(_._1) => done.init :+ (true -> (done.last._2 + "\n" + global))
        case (done, member) => done :+ member
      }.map(_._2)
      (grouped ++ setup).filter(_.nonEmpty).mkString("\n\n")
    }

    // Statements

    def node(expression: BeExpression, scope: Scope): String = expression match {
      case BeStartProgram(sequence) => sequence.fold("")(node(_, scope))
      case sequence: BeSequence => statements(sequence.body, scope)
      case BeIfElse(condition, thenBody, elseBody) => ifElse(condition, thenBody, elseBody, scope)
      case BeWhile(condition, body) => block(s"while (${conditionText(condition, scope)}) {", body, scope)
      case BeRepeatNr(amount, body) =>
        val counter = Iterator("i", "j", "k", "m", "n").filterNot(name => scope.declared(name) || usedNames(name)).nextOption()
          .getOrElse(noForm("a repetition nested this deeply"))
        block(s"for (int $counter = 0; $counter < ${value(amount, scope)}; $counter = $counter + 1) {", body, scope.declaring(counter))
      case loop: BeFor => countingLoop(loop, scope)
      case _: BeForEach => noForm("for each")
      case _: BeDependency => ""
      case function: BeDefineFunction => this.function(function, scope)
      case owner: BeDefineClass =>
        if ArduinoUnsupported.structsSupported then struct(owner)
        else throw ProgrammingConversionException.unsupported(UnsupportedReason.ArduinoStructs)
      case variable: BeDefineVariable => declaration(variable, variable.initValue, scope)
      case BeAssignVariable(target, assigned) =>
        if scope.declared(variableName(target)) then s"${variableName(target)} = ${number(assigned, target.variableType, scope)}"
        else declaration(target, Some(assigned), scope)
      case BeReturn(result) => result.fold("return;")(returned => s"return ${scope.returnType.fold(value(returned, scope))(number(returned, _, scope))};")
      case other => value(other, scope)
    }

    private lazy val usedNames: Set[String] = root.subtree.collect { case variable: BeDefineVariable => variableName(variable) }.toSet

    /** A statement of a block, with the semicolon C needs. */
    private def statement(expression: BeExpression, scope: Scope): String = {
      val text = node(expression, scope)
      expression match {
        case _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeReturn | _: BeDefineClass | _: BeDefineFunction |
             _: BeDependency | _: BeSingleLineComment | _: BeExpressionUnparsable | _: BeStartProgram => text
        case _: BeExpressionUnsupported if text.trim.endsWith(";") || text.trim.endsWith("}") => text
        case _ => text + ";"
      }
    }

    /** Statements in order; each declares what it assigns first for the ones after it. */
    private def statements(body: Seq[BeExpression], scope: Scope): String =
      body.foldLeft((Vector.empty[String], scope)) { case ((lines, current), item) =>
        val after = item match {
          case BeAssignVariable(target, _) => current.declaring(variableName(target))
          case variable: BeDefineVariable => current.declaring(variableName(variable))
          case _ => current
        }
        (lines :+ statement(item, current), after)
      }._1.filter(_.nonEmpty).mkString("\n")

    private def block(header: String, body: BeSequence, scope: Scope): String = s"$header${indentBody(node(body, scope))}\n}"

    private def indentBody(text: String): String = {
      val lines = text.split("\n").toIndexedSeq
      val continued = CodeStringBuilderMutable.continuesLiteral(lines)
      if text.isEmpty then ""
      else lines.indices.map(index => "\n" + (if continued(index) || lines(index).isEmpty then lines(index) else " " * LayoutStyle.indentUnit + lines(index))).mkString
    }

    private def ifElse(condition: BeSequence, thenBody: BeSequence, elseBody: BeSequence, scope: Scope): String = {
      def branches(otherwise: BeSequence): String = otherwise.body match {
        case Seq(BeIfElse(nextCondition, nextThen, nextElse)) =>
          s"\n} else if (${conditionText(nextCondition, scope)}) {${indentBody(node(nextThen, scope))}${branches(nextElse)}"
        case Seq() => "\n}"
        case _ => s"\n} else {${indentBody(node(otherwise, scope))}\n}"
      }

      s"if (${conditionText(condition, scope)}) {${indentBody(node(thenBody, scope))}${branches(elseBody)}"
    }

    private def conditionText(condition: BeSequence, scope: Scope): String = condition.body match {
      case Seq(single) => truthValue(single, scope)
      case _ => noForm("a condition of several statements")
    }

    /** A condition: numbers and truth values as they are (C reads a number as Python does), a text by its length. */
    private def truthValue(expression: BeExpression, scope: Scope): String = expression.staticInformationExpression.staticType match {
      case BeDataType.String => s"${operand(expression, scope)}.length() > 0"
      case BeDataType.Int | BeDataType.Numeric | BeDataType.Boolean => value(expression, scope)
      case _ => noForm("a truth value of this type")
    }

    /** A counting loop with its own counter; C keeps a counter declared before the loop one past its last value, so
      * such a loop has no Arduino C form.
      */
    private def countingLoop(loop: BeFor, scope: Scope): String = {
      val name = variableName(loop.variable)
      if scope.declared(name) then noForm(s"a loop counting with $name, declared before it")
      val down = JavaCountingLoops.down(loop)
      val step = if down then -1 else 1
      val counterType = if loop.variable.variableType == BeDataType.Int then "int" else "double"
      val bound = if JavaCountingLoops.writtenExclusive(loop) then s"${if down then ">" else "<"} ${JavaCountingLoops.boundPast(loop.end, step, value(_, scope))}"
      else s"${if down then ">=" else "<="} ${value(loop.end, scope)}"
      block(s"for ($counterType $name = ${value(loop.start, scope)}; $name $bound; $name = $name ${if down then "-" else "+"} 1) {", loop.body, scope.declaring(name))
    }

    // Definitions

    /** A type as Arduino C declares a variable or result of it; lists are arrays, declared by [[declaration]]. */
    private def typeName(dataType: BeDataType): String = dataType match {
      case BeDataType.Int => "int"
      case BeDataType.Numeric => "double"
      case BeDataType.String => "String"
      case BeDataType.Boolean => "bool"
      case BeDataType.Unit => "void"
      case BeDataType.ClassType(name) if structs(structName(name)) => structName(name)
      case other => noForm(s"the type ${other.formatTypeForDisplay.getInLanguage(ArduinoC)}")
    }

    /** `name` declared with `dataType`: an array after its name (`int xs[]`, of `size` where given). */
    private def typed(dataType: BeDataType, name: String, size: Option[String] = None): String = dataType match {
      case BeDataType.ListType(element) => s"${typeName(element)} $name[${size.getOrElse("")}]"
      case other => s"${typeName(other)} $name"
    }

    /** A declaration with its value: a struct's construction or an array's items as an initializer list, an array of
      * zeros by its size.
      */
    private def declaration(variable: BeDefineVariable, initial: Option[BeExpression], scope: Scope): String = {
      val name = variableName(variable)
      (variable.variableType, initial) match {
        case (_, None) => typed(variable.variableType, name)
        case (BeDataType.ListType(element), Some(call: BeFunctionCall)) => call.funcDef.intrinsic match {
          case Some(BeIntrinsic.ListOf) => s"${typed(variable.variableType, name)} = {${call.arguments.map(number(_, element, scope)).mkString(", ")}}"
          case Some(BeIntrinsic.ListFilled) => call.arguments match {
            case Seq(BeUseValue(BeDataValueLiteral(length), _), filler) if length.toIntOption.nonEmpty && isZero(filler) =>
              typed(variable.variableType, name, Some(length))
            case _ => noForm("a list of a computed length or of items other than zero")
          }
          case _ => noForm("a list other than of its items or of zeros")
        }
        case (_: BeDataType.ListType, _) => noForm("a list other than of its items or of zeros")
        case (_, Some(call: BeFunctionCall)) if call.target.isInstanceOf[BeCallTarget.Constructor] =>
          s"${typed(variable.variableType, name)} = {${call.funcDef.inputs.map(input => value(call.parameterValueMap(input), scope)).mkString(", ")}}"
        case (dataType, Some(assigned)) => s"${typed(dataType, name)} = ${number(assigned, dataType, scope)}"
      }
    }

    private def isZero(value: BeExpression): Boolean = value match {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.toDoubleOption.contains(0.0) || raw == "False"
      case _ => false
    }

    private def function(function: BeDefineFunction, scope: Scope): String = {
      val info = function.functionTypeInfo
      if info.isMethodInClass.nonEmpty || info.isNamed.isEmpty then noForm("a method")
      val result = function.outputs.map(_.variableType).getOrElse(BeDataType.Unit)
      if result.isInstanceOf[BeDataType.ListType] then noForm("a function returning a list")
      val parameters = function.inputs.map(input => typed(input.variableType, variableName(input))).mkString(", ")
      val inner = Scope(scope.declared ++ function.inputs.map(variableName), Some(result))
      block(s"${typeName(result)} ${functionName(function)}($parameters) {", function.body, inner)
    }

    /** A class of fields set by its only method, a constructor taking each field, as a struct of its fields in the
      * constructor's order (the order its initializer lists give them).
      */
    private def struct(owner: BeDefineClass): String = {
      val byName = owner.attributes.map(field => variableName(field) -> field).toMap
      val ordered = owner.methods match {
        case Nil => Some(owner.attributes)
        case List(constructor) if constructor.functionTypeInfo.funcType == BeDefineFunction.Constructor =>
          val assigned = constructor.body.body.zip(constructor.inputs).collect {
            case (BeAssignMember(BeCurrentInstance(_), member, BeUseValue(BeUseValueReference(parameter), _)), input)
              if variableName(parameter) == variableName(input) && member.variableType == input.variableType => variableName(member)
          }
          Option.when(assigned.size == constructor.body.body.size && assigned.size == constructor.inputs.size && assigned.toSet == byName.keySet &&
            assigned.distinct.size == assigned.size)(assigned.map(byName))
        case _ => None
      }
      val fields = ordered.filter(_ => owner.staticAttributes.isEmpty && owner.attributes.forall(_.initValue.isEmpty))
        .getOrElse(noForm(s"the class ${structName(owner.name)}"))
      val members = fields.map(field => s"${typed(field.variableType, variableName(field))};")
      s"struct ${structName(owner.name)} {${indentBody(members.mkString("\n"))}\n};"
    }

    // Values

    private def operand(expression: BeExpression, scope: Scope): String = {
      val written = value(expression, scope)
      expression match {
        case call: BeFunctionCall if call.isOperator => s"($written)"
        case _ => written
      }
    }

    private def operandOf(outer: String, index: Int, expression: BeExpression, scope: Scope): String =
      if OperatorIntrinsics.bare(outer, index, expression) then value(expression, scope) else operand(expression, scope)

    private def isText(expression: BeExpression): Boolean = expression.staticInformationExpression.staticType == BeDataType.String

    /** `expression` as a value of `wanted`: a whole number literal as a decimal where a decimal is wanted. */
    private def number(expression: BeExpression, wanted: BeDataType, scope: Scope): String = {
      val written = value(expression, scope)
      if wanted == BeDataType.Numeric && written.matches("-?[0-9]+") then written + ".0" else written
    }

    def value(expression: BeExpression, scope: Scope): String = expression match {
      case source: BeExpressionUnparsable => source.sourceFor(ArduinoC)
      case source: BeExpressionUnsupported => source.sourceFor(ArduinoC)
      case BeSingleLineComment(text) => s"// ${text.getInLanguage(humanLanguage)}"
      case BeMemberAccess(_: BeClassReference | _: BeCurrentInstance, _) => noForm("a class's own member")
      case BeMemberAccess(receiver, member) => s"${operand(receiver, scope)}.${variableName(member)}"
      case BeAssignMember(_: BeClassReference | _: BeCurrentInstance, _, _) => noForm("a class's own member")
      case BeAssignMember(receiver, member, assigned) => s"${operand(receiver, scope)}.${variableName(member)} = ${number(assigned, member.variableType, scope)}"
      case BeUseValue(BeDataValueUnit(), _) => noForm("None")
      case BeUseValue(BeUseValueReference(variable), _) => variableName(variable)
      case BeUseValue(BeDataValueLiteral(raw@("True" | "False")), _) => raw.toLowerCase
      case BeUseValue(BeDataValueLiteral(raw), _) if StringLiteral.isQuoted(raw) => StringLiteral.quote(StringLiteral.content(raw))
      case BeUseValue(BeDataValueLiteral(raw), _) => raw
      case call: BeFunctionCall => this.call(call, scope)
      case _: BeCurrentInstance | _: BeClassReference => noForm("a class's own member")
      case other => node(other, scope)
    }

    private def call(call: BeFunctionCall, scope: Scope): String = call.funcDef.intrinsic match {
      case Some(intrinsic) if SystemFunctionality.intrinsics(intrinsic) => print(call, scope)
      case Some(intrinsic) if TextIntrinsics.intrinsics(intrinsic) => textOperation(call, scope)
      case _ if ListFunctionality.isListOperation(call.funcDef) => listOperation(call, scope)
      case Some(BeIntrinsic.Arduino) =>
        val spelled = ArduinoFunctionality.operation(call.funcDef).get
        if spelled.isConstant then spelled.arduino.mkString(".")
        else s"${spelled.arduino.mkString(".")}(${call.arguments.map(value(_, scope)).mkString(", ")})"
      case Some(BeIntrinsic.RandomInteger) => s"random(${value(call.arguments.head, scope)}, ${operandOf("+", 0, call.arguments(1), scope)} + 1)"
      case Some(intrinsic) if builtins(intrinsic) => builtin(intrinsic, call.arguments, scope)
      case _ if call.isOperator => operator(call, scope)
      case Some(_) => noForm(call.funcDef.universalName)
      case None => call.target match {
        case BeCallTarget.Function(definition) => s"${functionName(definition)}(${call.arguments.map(value(_, scope)).mkString(", ")})"
        case BeCallTarget.Constructor(_) => noForm("a struct constructed outside a declaration")
        case _ => noForm("a method")
      }
    }

    /** `Serial.println`, `Serial.print`; several values joined into one text, as Java joins them. */
    private def print(call: BeFunctionCall, scope: Scope): String = {
      val printer = SystemIntrinsics.sharedName(call.funcDef.intrinsic.get) match {
        case "print" => "Serial.println"
        case "print_inline" => "Serial.print"
        case _ => noForm("printing to the error stream")
      }
      call.arguments match {
        case Seq() => s"$printer()"
        case Seq(single) => s"$printer(${value(single, scope)})"
        case _ =>
          val first = call.arguments.head
          val rest = call.arguments.tail
          val literal = first match {
            case BeUseValue(BeDataValueLiteral(raw), _) => StringLiteral.isQuoted(raw)
            case _ => false
          }
          val start = if isText(first) && !literal then operandOf("+", 0, first, scope) else s"String(${value(first, scope)})"
          s"$printer(${(start +: rest.map(operandOf("+", 1, _, scope))).mkString(" + \" \" + ")})"
      }
    }

    private def textOperation(call: BeFunctionCall, scope: Scope): String = {
      val receiver = operand(call.arguments.head, scope)
      call.funcDef.intrinsic.get match {
        case BeIntrinsic.TextLength => s"$receiver.length()"
        case BeIntrinsic.TextLetter => s"String($receiver.charAt(${value(call.arguments(1), scope)}))"
        // Arduino's String changes itself in place for these.
        case other => noForm(other.toString)
      }
    }

    private def listOperation(call: BeFunctionCall, scope: Scope): String = {
      def list = operand(call.target.receiver.get, scope)

      (call.funcDef.intrinsic.get, call.arguments) match {
        case (BeIntrinsic.ListGet, Seq(position)) => s"$list[${value(position, scope)}]"
        case (BeIntrinsic.ListSet, Seq(position, assigned)) => s"$list[${value(position, scope)}] = ${value(assigned, scope)}"
        case _ => noForm("this list operation")
      }
    }

    private val builtins: Set[BeIntrinsic] = Set(BeIntrinsic.ToInteger, BeIntrinsic.ToNumber, BeIntrinsic.ToText, BeIntrinsic.ToBoolean,
      BeIntrinsic.Absolute, BeIntrinsic.Maximum, BeIntrinsic.Minimum, BeIntrinsic.SquareRoot)

    private def builtin(intrinsic: BeIntrinsic, arguments: Seq[BeExpression], scope: Scope): String = (intrinsic, arguments) match {
      // C's division of two `int`s truncates as `int(a / b)` does.
      case (BeIntrinsic.ToInteger, Seq(quotient: BeFunctionCall)) if quotient.operatorSymbol.contains("/") &&
        quotient.arguments.forall(_.staticInformationExpression.staticType == BeDataType.Int) =>
        quotient.arguments.zipWithIndex.map((operand, index) => operandOf("/", index, operand, scope)).mkString(" / ")
      case (BeIntrinsic.ToInteger, Seq(argument)) if !isText(argument) => s"(int) ${operand(argument, scope)}"
      case (BeIntrinsic.ToNumber, Seq(argument)) if !isText(argument) => s"(double) ${operand(argument, scope)}"
      case (BeIntrinsic.ToText, Seq(argument)) => s"String(${value(argument, scope)})"
      case (BeIntrinsic.ToBoolean, Seq(argument)) if !isText(argument) => s"(bool) ${operand(argument, scope)}"
      case (BeIntrinsic.Absolute, Seq(argument)) => s"abs(${value(argument, scope)})"
      case (BeIntrinsic.SquareRoot, Seq(argument)) => s"sqrt(${value(argument, scope)})"
      case (BeIntrinsic.Maximum, Seq(first, second)) => s"max(${value(first, scope)}, ${value(second, scope)})"
      case (BeIntrinsic.Minimum, Seq(first, second)) => s"min(${value(first, scope)}, ${value(second, scope)})"
      case _ => noForm(intrinsic.toString)
    }

    private def operator(call: BeFunctionCall, scope: Scope): String = {
      val symbol = call.funcDef.universalName
      val values = call.arguments

      // C binds `!` tighter than comparisons and `&&` tighter than `||`.
      def logical(expression: BeExpression) = {
        val written = truthValue(expression, scope)
        val inner = expression match {
          case call: BeFunctionCall => call.operatorSymbol
          case _ => None
        }
        val grouped = symbol == "not" && (inner.nonEmpty || written.contains(" ")) || symbol == "and" && inner.contains("or")
        if grouped then s"($written)" else written
      }

      val arguments = if Set("and", "or", "not")(symbol) then values.map(logical)
      else values.zipWithIndex.map((expression, index) => if values.size == 2 then operandOf(symbol, index, expression, scope) else operand(expression, scope))
      val whole = call.staticInformationExpression.staticType == BeDataType.Int
      (symbol, values) match {
        case ("==" | "!=" | "is" | "is not", _) if values.exists {
          case BeUseValue(BeDataValueUnit(), _) => true
          case _ => false
        } => noForm("None")
        case ("//", _) => noForm("//")
        case ("%", Seq(_, _)) if whole => s"((${arguments.head} % ${arguments(1)}) + ${arguments(1)}) % ${arguments(1)}"
        case ("%" | "fmod", _) if !whole => noForm("the remainder of decimals")
        case ("fmod", Seq(_, _)) => s"${arguments.head} % ${arguments(1)}"
        case ("/", Seq(_, _)) if values.exists(_.staticInformationExpression.staticType == BeDataType.Numeric) => arguments.mkString(" / ")
        case ("/", Seq(dividend, divisor)) =>
          def spelled(spelling: JavaWholeDivision.Spelling, expression: BeExpression, written: String) = spelling match {
            case JavaWholeDivision.Spelling.Plain => written
            case JavaWholeDivision.Spelling.Cast => s"(double) ${operand(expression, scope)}"
            case JavaWholeDivision.Spelling.Decimal => s"$written.0"
          }

          val (first, second) = JavaWholeDivision.written(JavaWholeDivision.wholeLiteral(dividend), JavaWholeDivision.wholeLiteral(divisor))
          s"${spelled(first, dividend, arguments.head)} / ${spelled(second, divisor, arguments(1))}"
        case ("**", Seq(_, _)) => noForm("**")
        case ("*", _) if values.exists(isText) => noForm("a repeated text")
        // C would add a number to a text literal's address: the literal is made a String first.
        case ("+", Seq(left, right)) if isText(left) || isText(right) => (left, right) match {
          case (BeUseValue(BeDataValueLiteral(raw), _), _) if StringLiteral.isQuoted(raw) => s"String(${arguments.head}) + ${arguments(1)}"
          case _ => arguments.mkString(" + ")
        }
        case _ =>
          val written = OperatorIntrinsics.javaOperator(symbol)
          if arguments.size == 1 then s"$written${arguments.head}" else arguments.mkString(s" $written ")
      }
    }
  }
}
