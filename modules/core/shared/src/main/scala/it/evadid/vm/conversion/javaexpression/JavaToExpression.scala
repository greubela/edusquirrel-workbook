package it.evadid.vm.conversion.javaexpression

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.tree.BeExpressionReference
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment}
import it.evadid.vm.conversion.expressionjava.JavaSpelling
import it.evadid.vm.conversion.parsed.{ParsedExpression, ParsedFunctionKind, ParsedParameter, ParsedProgram, ParsedProgramBuilder, ParsedStatement, ParsedType}
import it.evadid.vm.conversion.parsed.ParsedExpression as E
import it.evadid.vm.conversion.parsed.ParsedStatement as S
import it.evadid.vm.parsing.java.clean.model.JavaAST
import it.evadid.vm.parsing.java.clean.JavaSourceMap
import it.evadid.vm.parsing.source.JavaSyntax
import it.evadid.vm.parsing.java.clean.model.JavaAST.*
import it.evadid.vm.parsing.java.clean.model.JavaType
import it.evadid.vm.parsing.java.clean.model.JavaType.*
import it.evadid.vm.types.{BeChildInfo, BeChildRole, BeScope}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Java front end: fastparse syntax tree → [[ParsedProgram]] → shared expression tree.
  *
  * The class declaring a static `main` (the entry class) is read by the state's `mainIsModule`
  * ([[it.evadid.workbook.interactions.programming.state.JavaStateMetaInformation]]): as the module, its static fields
  * and methods are module variables and functions and `main` is the entry function; otherwise it is a class like any
  * other, whose static `main` startup calls (`Main.main()`). Classes without an entry point are object classes. Loose
  * statements and methods outside any class are module code.
  */
object JavaToExpression {
  /** Step 3 for Java ([[it.evadid.vm.parsing.source.SourceParsing]]): the expression tree of the step-2 syntax tree,
    * binding library calls to the libraries `environment` provides. Constructs without a shared form stay
    * placeholders, as in Python; conversion to another language reports them with their position
    * ([[it.evadid.vm.conversion.ProgrammingStateDerivations]]). A statement the grammar kept unreadable is an unparsable
    * part that keeps its text.
    */
  def convert(syntax: JavaSyntax, neutral: ParsedProgram, environment: ProgrammingEnvironment): (ProgrammingStateBeExpression, ParsedProgramBuilder.Result) = {
    val built = ParsedProgramBuilder(Java, environment).build(neutral)
    val body = built.expression.body
    val methods = body.collect { case definition: BeDefineFunction => definition.functionTypeInfo.displayName }.toSet
    // Java initializes fields in order, with all static methods already in scope.
    val (beforeInitializer, fromInitializer) = body.span {
      case BeDefineVariable(_, _, Some(value), _) => !value.subtree.exists {
        case BeFunctionCall(BeCallTarget.Function(definition), _) => methods(definition.functionTypeInfo.displayName)
        case _ => false
      }
      case _ => true
    }
    val (functions, statements) = fromInitializer.partition(_.isInstanceOf[BeDefineFunction])
    val ordered = if functions.isEmpty then built else
      built.copy(expression = built.expression.copy(body = beforeInitializer ++ functions ++ statements))
    ProgrammingStateBeExpression.of(BeStartProgram(ordered.expression)) -> ordered
  }

  /** The language-neutral program of the step-2 syntax tree. */
  def neutral(syntax: JavaSyntax, mainIsModule: Boolean): ParsedProgram = new JavaAstToParsed(syntax, mainIsModule).apply(syntax.program)

}

/** Translates Java syntax into the language-neutral [[ParsedProgram]]. */
private final class JavaAstToParsed(syntax: JavaSyntax, mainIsModule: Boolean) {
  private val lines = it.evadid.vm.parsing.source.SourceLines(syntax.structured.source)
  private def origin(node: JavaAST) = syntax.sourceMap.rangeOf(node).map(range => lines.span(range.start, range.end))
  /** The source of `node` as written, kept for a construct without a shared form ([[SourceText.relative]]). */
  private def written(node: JavaAST): Option[(String, it.evadid.vm.parsing.source.SourceSpan)] =
    origin(node).map(span => it.evadid.vm.parsing.source.SourceText.relative(syntax.structured.source, span) -> span)
  private def text(node: JavaAST): String = written(node).fold(node.toString)(_._1)

  /** Why a Java type has no shared form: `char` and `byte` (also boxed, or as items), which Python cannot express.
    * A declaration of such a type is an unsupported part; [[parsedType]] is asked only for the others.
    */
  private def unsupportedType(value: JavaType[?]): Option[String] = value match {
    case JAVA_ARRAY(element) => unsupportedType(element)
    case JAVA_LIST(element) => unsupportedType(element)
    case named: JAVA_UNPARSABLE_TYPE => named.str match {
      case "char" | "Character" => Some("The Java type char is not supported: Python has no character type.")
      case "byte" | "Byte" => Some("The Java type byte is not supported: Python has no byte type.")
      case "var" => Some("Declarations with var are not supported: write the type.")
      case _ => None
    }
    case _: (JAVA_INTEGER.type | JAVA_INTEGER_HEX.type | JAVA_INTEGER_OCT.type | JAVA_INTEGER_BIN.type) => None
    case JAVA_FLOAT | JAVA_BOOL | JAVA_STRING | JAVA_ANY => None
    case _ => Some(s"Unsupported Java type: ${value.typenameInCode}")
  }

  /** Why a method has no shared form: a parameter or result of an unsupported type. */
  private def unsupportedSignature(method: JavaMethodDef): Option[String] =
    (method.parameters.map(_.javaType) ++ method.returnType).flatMap(unsupportedType).headOption

  private final case class Owner(name: String, fields: Map[String, JavaVariableDeclaration], methods: Map[String, Boolean], isStatic: Boolean)
  private lazy val fieldTypes = syntax.structured.programClasses.flatMap(cls => cls.fields.map(field => (cls.name, field.name) -> field.javaType)).toMap
  /** `module` names the entry class, whose qualifier is dropped from calls and field accesses. `unusable` maps the
    * names whose uses have no shared form to the reason: program arguments, and locals hiding a module field.
    */
  private final case class Scope(owner: Option[Owner], locals: Map[String, JavaVariableDeclaration], module: Option[String],
      unusable: Map[String, String] = Map.empty) {
    def hidesModuleField(name: String): Boolean = owner.isEmpty && module.exists(module => fieldTypes.contains(module -> name))
    def withLocal(declaration: JavaVariableDeclaration): Scope = copy(locals = locals.updated(declaration.name, declaration),
      unusable = if hidesModuleField(declaration.name) then unusable.updated(declaration.name, hidingReason(declaration.name))
        else unusable - declaration.name)
  }
  private def hidingReason(name: String) = s"The local variable $name hides a module field with the same name."
  private val argumentsReason = "Program arguments cannot be represented by the shared startup expression."

  def apply(program: JavaProgram): ParsedProgram = {
    val topLevel = program.statements.map(_.statement)
    val classes = topLevel.collect { case definition: JavaClassDef => definition }
    val nested = classes.flatMap(definition => definition.body.statements.collect { case inner: JavaClassDef => inner })
    val otherClasses = classes.filterNot(definition => mainIsModule && entry.contains(definition)) ++ nested
    // Comments right above a class describe it and stay with it.
    val attached: Map[Int, Seq[JavaCommentStatement]] = topLevel.indices.collect { case index if topLevel(index).isInstanceOf[JavaClassDef] =>
      index -> topLevel.take(index).reverse.takeWhile(_.isInstanceOf[JavaCommentStatement]).reverse.collect { case comment: JavaCommentStatement => comment }
    }.toMap
    val attachedIndices = attached.toSeq.flatMap((index, comments) => (index - comments.size until index)).toSet
    def commentsAbove(definition: JavaClassDef): Seq[ParsedStatement] =
      topLevel.indexWhere(_ eq definition) match {
        case -1 => Nil
        case index => attached.getOrElse(index, Nil).map(comment => S.Comment(comment.text))
      }
    val objectClasses = otherClasses.flatMap(definition => commentsAbove(definition) ++
      (if entry.contains(definition) then entryClass(definition) else Seq(classDef(definition))))
    val moduleName = entry.filter(_ => mainIsModule).map(_.name).orElse(Option.when(!classes.exists(_.name == "Main"))("Main"))
    val moduleScope = Scope(None, Map.empty, moduleName)
    val loose = statements(topLevel.zipWithIndex.collect {
      case (statement, index) if !statement.isInstanceOf[JavaClassDef] && !attachedIndices(index) => statement
    }, moduleScope)
    // Statements outside a class are the body of `main`, as a snippet of it: they become the entry function, so their
    // variables are locals of main; methods among them stay the program's functions.
    val (definitions, code) = loose.partition {
      case _: S.FunctionDef | _: S.ClassDef => true
      case _ => false
    }
    val ownMain = definitions.exists { case function: S.FunctionDef => function.name == "main"; case _ => false }
    val snippet = if entry.nonEmpty || ownMain || code.forall(_.isInstanceOf[S.Comment]) then loose
      else definitions :+ S.FunctionDef("main", Nil, None, code, ParsedFunctionKind.Function) :+ S.Evaluate(E.Call(Seq("main"), Nil))
    val start = entry.toSeq.flatMap(definition => if mainIsModule then module(definition, moduleScope) else startCall(definition))
    ParsedProgram(objectClasses ++ snippet ++ start)
  }

  private def entryMethods(definition: JavaClassDef): Seq[JavaMethodDef] =
    definition.body.statements.collect { case method: JavaMethodDef if method.name == "main" => method }

  /** `main` of the entry class, the program's start, preferring `main(String[] args)`. Its program arguments have no
    * shared form: the start drops them, and their uses are unsupported parts.
    */
  private def entryMain(definition: JavaClassDef): JavaMethodDef = {
    val starts = entryMethods(definition).filter(isEntryPoint)
    starts.find(_.parameters.size == 1).getOrElse(starts.head)
  }

  private def overloadsMain(definition: JavaClassDef): Boolean = entryMethods(definition).size > 1

  /** The scope of the start's body, where the program arguments are unusable. */
  private def startScope(main: JavaMethodDef, scope: Scope): Scope =
    scope.copy(unusable = scope.unusable ++ main.parameters.map(_.name -> argumentsReason))

  /** Whether the entry class holds nothing but an empty `main`: the empty program, which starts nothing. */
  private def isEmptyEntry(definition: JavaClassDef): Boolean = {
    val members = definition.body.statements.filterNot(member => member.isInstanceOf[JavaCommentStatement] || member == JavaEmptyStatement)
    members.size == 1 && members.head.eq(entryMain(definition)) &&
      entryMain(definition).body.statements.forall(statement => statement.isInstanceOf[JavaCommentStatement] || statement == JavaEmptyStatement)
  }

  /** The entry class as a class of the program, its `main` without the program arguments. A class overloading the
    * program's start is an unsupported part, which startup does not call.
    */
  private def entryClass(definition: JavaClassDef): Seq[ParsedStatement] =
    if overloadsMain(definition) then Seq(S.Unsupported(text(definition),
      s"The class ${definition.name} may define only one method main, the program's start.", unparsable = false, origin(definition)))
    else if isEmptyEntry(definition) then Nil
    else Seq(classDef(definition))

  /** Startup's call of the entry class's `main`, e.g. `Main.main()`. */
  private def startCall(definition: JavaClassDef): Seq[ParsedStatement] =
    if overloadsMain(definition) || isEmptyEntry(definition) || !classDefinition(definition).isInstanceOf[S.ClassDef] then Nil else Seq(S.Evaluate(E.Call(Seq(definition.name, "main"), Nil)))

  /** The entry class's `main`, the program's start, whose program arguments are dropped. */
  private def isStart(method: JavaMethodDef): Boolean = entry.exists(definition => entryMain(definition) eq method)
  private lazy val entry: Option[JavaClassDef] = syntax.program.statements.map(_.statement).collectFirst {
    case definition: JavaClassDef if definition.body.statements.exists {
      case method: JavaMethodDef => isEntryPoint(method)
      case _ => false
    } => definition
  }

  private def isEntryPoint(method: JavaMethodDef): Boolean =
    method.name == "main" && method.modifiers.contains("static") && method.parameters.size <= 1 &&
      method.parameters.forall(_.javaType.isInstanceOf[JAVA_ARRAY[?]])

  /** The entry class's static members, which are the program's variables and functions, then `main` as the program's
    * entry function ([[it.evadid.vm.conversion.printing.EntryFunction]]), so its variables stay locals. The class has
    * exactly one `main`, the program's start: overloads of it are unsupported. An empty `main` starts nothing, so an
    * empty program stays empty.
    */
  private def module(definition: JavaClassDef, scope: Scope): Seq[ParsedStatement] = {
    val members = definition.body.statements.filterNot(member => member.isInstanceOf[JavaCommentStatement] || member.isInstanceOf[JavaClassDef] || member == JavaEmptyStatement)
    val isStaticMember: JavaStatement => Boolean = {
      case field: JavaVariableDeclaration => field.modifiers.contains("static")
      case method: JavaMethodDef => method.modifiers.contains("static")
      case _ => true
    }
    // Members without a shared form stay placeholders whatever they declare.
    // Module code may overload main: `main(String[] args)` is the start, one `main` of other parameters a helper
    // function `main`, as Python's uncalled `def main()`. The start then runs as startup code, as the helper has the name.
    val mains = entryMethods(definition)
    val main = entryMain(definition)
    val helperMain = mains.find(method => !(method eq main))
    val declarations = members.filterNot(_ eq main).flatMap {
      // Instance members beside the static ones have no shared form: the program's class is its module.
      case member if !member.isInstanceOf[JavaUnsupportedStatement] && !isStaticMember(member) =>
        Seq(S.Unsupported(text(member), "Instance members beside static ones are not supported in the program's class.",
          unparsable = false, origin(member)))
      case method: JavaMethodDef if method.name != "main" && members.takeWhile(_ ne method).exists {
          case earlier: JavaMethodDef => earlier.name == method.name
          case _ => false
        } => Seq(S.Unsupported(text(method), s"Overloading ${method.name} is not supported: Python has one function per name.",
          unparsable = false, origin(method)))
      case method: JavaMethodDef if method.name == "main" && !helperMain.exists(_ eq method) =>
        Seq(S.Unsupported(text(method), s"The class ${definition.name} may define only one method main besides main(String[] args).",
          unparsable = false, origin(method)))
      case field: JavaVariableDeclaration if unsupportedType(field.javaType).nonEmpty =>
        Seq(S.Unsupported(text(field), unsupportedType(field.javaType).get, unparsable = false))
      case field: JavaVariableDeclaration =>
        Seq(S.Declare(field.name, parsedType(field.javaType), field.value.map(expression(_, scope))))
      case method: JavaMethodDef => function(method, ParsedFunctionKind.Function, scope)
      case member: (JavaUnsupportedStatement | JavaUnparsableStatement) => statement(member, scope)
      case other => Seq(S.Unsupported(text(other), "Unsupported class member", unparsable = false))
    }
    if mains.size > 1 || main.body.statements.forall(statement => statement.isInstanceOf[JavaCommentStatement] || statement == JavaEmptyStatement) then
      declarations ++ block(main.body, startScope(main, scope))
    else declarations ++ function(main, ParsedFunctionKind.Function, scope) :+ S.Evaluate(E.Call(Seq(main.name), Nil))
  }

  private def mentions(node: it.evadid.vm.parsing.generic.abstractions.GenericAST, name: String): Boolean = node match {
    case target: JavaTarget if target.name == name && target.locationString.isEmpty => true
    case other => other.getChildren().exists(mentions(_, name))
  }

  private def numericLiteral(e: ParsedExpression): Option[Double] = e match {
    case E.Literal(raw) => raw.toDoubleOption
    case E.Unary("-", arg) => numericLiteral(arg).map(-_)
    case E.Unary("+", arg) => numericLiteral(arg)
    case _ => None
  }

  private def remainder(left: JavaExpression, right: JavaExpression, scope: Scope): ParsedExpression = {
    val divisor = expression(right, scope)
    val operands = Seq(divisionOperand(left, scope), divisionOperand(right, scope))
    if operands.contains(DivisionOperand.PossiblyWidened) || operands.contains(DivisionOperand.Unknown) then
      E.Unsupported("Java remainder with an unverified numeric range")
    else if operands.contains(DivisionOperand.Floating) && !numericLiteral(divisor).exists(value => value.isFinite && value != 0) then
      E.Unsupported("Java floating-point remainder whose divisor may be zero")
    else if operands.forall(_ == DivisionOperand.Int32) then E.Call(Seq("int"), Seq(E.Binary("fmod", expression(left, scope), divisor)))
    else E.Binary("fmod", expression(left, scope), divisor)
  }

  private def classDef(definition: JavaClassDef): ParsedStatement = {
    classDefinition(definition) match {
      case value: S.Unsupported => written(definition).fold(value.copy(origin = origin(definition)))((source, span) =>
        value.copy(source = source, origin = Some(span)))
      case other => other
    }
  }

  private def classDefinition(definition: JavaClassDef): ParsedStatement = {
    val source = s"class ${definition.name}"
    if definition.extendsType.nonEmpty || definition.implementsTypes.nonEmpty then S.Unsupported(source, "Inheritance", unparsable = false)
    else if definition.modifiers.contains("abstract") then S.Unsupported(source, "Abstract classes are not supported.", unparsable = false)
    else {
      val members = definition.body.statements.filterNot(member => member.isInstanceOf[JavaCommentStatement] || member.isInstanceOf[JavaClassDef] || member == JavaEmptyStatement)
      val fields = members.collect { case field: JavaVariableDeclaration => field }
      val methods = members.collect { case method: JavaMethodDef => method }
      // Unfinished code in a class makes the class unparsable as a whole.
      if members.exists(_.isInstanceOf[JavaUnparsableStatement]) then
        S.Unsupported(source, "This Java source contains unsupported or unfinished syntax.", unparsable = true)
      else if members.size != fields.size + methods.size then S.Unsupported(source,
        members.collectFirst { case JavaUnsupportedStatement(_, reason) => reason }.getOrElse("Class-body statements"), unparsable = false)
      else if fields.exists(field => unsupportedType(field.javaType).nonEmpty) then
        S.Unsupported(source, fields.flatMap(field => unsupportedType(field.javaType)).head, unparsable = false)
      else if overloaded(methods).nonEmpty then
        S.Unsupported(source, s"Overloading ${overloaded(methods).head} is not supported: Python has one function per name.", unparsable = false)
      else methods.find(method => objectMethods(method.name)).map(method =>
        S.Unsupported(source, s"Overriding ${method.name} is not supported.", unparsable = false)).getOrElse(
      if methods.exists(method => unsupportedSignature(method).nonEmpty && !isStart(method)) then
        S.Unsupported(source, methods.filterNot(isStart).flatMap(unsupportedSignature).head, unparsable = false)
      else {
        val owner = Owner(definition.name, fields.map(field => field.name -> field).toMap,
          methods.filterNot(_.name == definition.name).map(method => method.name -> method.modifiers.contains("static")).toMap, isStatic = false)
        val parsedMethods = methods.map { method =>
          val kind = if method.returnType.isEmpty && method.name == definition.name then ParsedFunctionKind.Constructor
            else if method.modifiers.contains("static") then ParsedFunctionKind.StaticMethod else ParsedFunctionKind.Method
          functionDef(method, kind, Scope(Some(owner.copy(isStatic = kind == ParsedFunctionKind.StaticMethod)), Map.empty, None))
            .copy(visibility = visibility(method.modifiers))
        }
        // A static field is the class's own variable; inside the class its name means `Owner.name`.
        val parsedFields = fields.map(field => S.Field(field.name, Some(parsedType(field.javaType)),
          field.value.map(expression(_, Scope(Some(owner.copy(isStatic = field.modifiers.contains("static"))), Map.empty, None))),
          isStatic = field.modifiers.contains("static"), visibility = visibility(field.modifiers)))
        S.ClassDef(definition.name, parsedFields, parsedMethods, source, visibility(definition.modifiers))
      })
    }
  }

  /** Names of several methods of a class (constructors included); the start's overloads count only once. */
  private def overloaded(methods: Seq[JavaMethodDef]): Seq[String] =
    methods.filterNot(method => method.name == "main" && entry.exists(definition => definition.body.statements.exists(_ eq method)))
      .groupBy(_.name).collect { case (name, group) if group.size > 1 => name }.toSeq.sorted

  /** Methods every Java object has, which `print`, `==` and collections call: overriding them changes what they mean. */
  private val objectMethods = Set("toString", "equals", "hashCode", "compareTo", "clone", "finalize")

  /** A class member's access modifier; without one it is package-private. */
  private def visibility(modifiers: Seq[String]): BeVisibility =
    if modifiers.contains("public") then BeVisibility.Public
    else if modifiers.contains("protected") then BeVisibility.Protected
    else if modifiers.contains("private") then BeVisibility.Private
    else BeVisibility.Package

  /** A method, or its source as an unsupported part when its signature has no shared form. */
  private def function(method: JavaMethodDef, kind: ParsedFunctionKind, scope: Scope): Seq[ParsedStatement] =
    Seq(unsupportedSignature(method).filterNot(_ => isStart(method)).fold[ParsedStatement](functionDef(method, kind, scope))(reason =>
      S.Unsupported(text(method), reason, unparsable = false, origin(method))))

  /** A method whose signature has a shared form. The program's start drops its program arguments. */
  private def functionDef(method: JavaMethodDef, kind: ParsedFunctionKind, scope: Scope): S.FunctionDef = {
    val (parameters, inner) =
      if isStart(method) then (Nil, startScope(method, scope))
      else (method.parameters.map(parameter => ParsedParameter(parameter.name, Some(parsedType(parameter.javaType)))),
        scope.copy(locals = scope.locals ++ method.parameters.map(parameter => parameter.name -> parameter),
          unusable = scope.unusable -- method.parameters.map(_.name)))
    S.FunctionDef(method.name, parameters, method.returnType.map(parsedType), block(method.body, inner), kind, origin(method))
  }

  private def block(value: JavaExecutionBlock, scope: Scope): Seq[ParsedStatement] = statements(value.statements, scope)

  /** Declarations extend the scope of the statements that follow them. */
  private def statements(values: Seq[JavaStatement], scope: Scope): Seq[ParsedStatement] =
    counterDeclarations(values, scope).foldLeft((Vector.empty[ParsedStatement], scope)) { case ((done, current), value) =>
      val next = value match {
        case declaration: JavaVariableDeclaration => current.withLocal(declaration)
        case _ => current
      }
      (done ++ statement(value, current), next)
    }._1

  /** The printer's declaration of a counter that Python keeps after the loop (`int j = 0;` right before a loop that
    * copies its counter into `j`) declares the counter's type: Java needs the value, the loop sets it first.
    */
  private def counterDeclarations(values: Seq[JavaStatement], scope: Scope): Seq[JavaStatement] = values match {
    case (declaration @ JavaVariableDeclaration(name, _, Some(initial), _)) +: (loop: (JavaForStatement | JavaForEachStatement)) +: rest
        if isDefault(expression(initial, scope)) && copiedInto(loop, scope.withLocal(declaration)).contains(name) =>
      declaration.copy(value = None) +: loop +: counterDeclarations(rest, scope.withLocal(declaration))
    case first +: rest => first +: counterDeclarations(rest, first match {
      case declaration: JavaVariableDeclaration => scope.withLocal(declaration)
      case _ => scope
    })
    case _ => Seq.empty
  }

  /** The printer's value of a declaration before a loop that sets it: 0, false or "". */
  private def isDefault(value: ParsedExpression): Boolean =
    E.wholeNumber(value).contains(0) || value == E.Literal("False") || value == E.Literal("\"\"")

  /** The variable a counting or for-each loop copies its counter or item into, see [[copiedCounter]]. */
  private def copiedInto(loop: JavaStatement, scope: Scope): Option[String] = loop match {
    case JavaForStatement(Seq(JavaVariableDeclaration(counter, _, Some(_), _)), _, _, body) => copiedCounter(counter, body, scope).map(_._1)
    case JavaForEachStatement(item, _, body) => copiedCounter(item.name, body, scope).map(_._1)
    case _ => None
  }

  private def statement(value: JavaStatement, scope: Scope): Seq[ParsedStatement] = {
    statementValue(value, scope).map {
      // A placeholder of this statement keeps the statement as written; nested ones keep their own source.
      case unsupported: S.Unsupported if unsupported.origin.isEmpty => written(value).fold(unsupported)((source, span) =>
        unsupported.copy(source = source, origin = Some(span)))
      case other => other
    }
  }

  private def statementValue(value: JavaStatement, scope: Scope): Seq[ParsedStatement] = value match {
    case JavaCommentStatement(text) => Seq(S.Comment(text))
    case JavaEmptyStatement | _: JavaImportStatement | _: JavaPackageStatement => Nil
    case definition: JavaClassDef => Seq(classDef(definition))
    case method: JavaMethodDef => function(method, ParsedFunctionKind.Function, scope)
    case declaration: JavaVariableDeclaration if unsupportedType(declaration.javaType).nonEmpty =>
      Seq(S.Unsupported(text(declaration), unsupportedType(declaration.javaType).get, unparsable = false))
    case declaration: JavaVariableDeclaration if scope.hidesModuleField(declaration.name) =>
      Seq(S.Unsupported(text(declaration), hidingReason(declaration.name), unparsable = false))
    case JavaVariableDeclaration(name, javaType, Some(initial), _) => Seq(S.Assign(name, Some(parsedType(javaType)), expression(initial, scope)))
    case JavaVariableDeclaration(name, javaType, None, _) => Seq(S.Declare(name, parsedType(javaType)))
    case JavaAssignment(target, value) => Seq(assign(target, expression(value, scope), scope))
    case JavaAugAssignment(target, operator, value) => Seq(compound(target, operator, value, scope))
    case JavaUpdateExpression(target: JavaTarget, operator, _) =>
      Seq(assign(target, E.Binary(operator.take(1), expression(target, scope), E.Literal("1")), scope))
    case JavaAssignmentExpression(target, "=", value) => Seq(assign(target, expression(value, scope), scope))
    case JavaAssignmentExpression(target, operator, value) => Seq(compound(target, operator, value, scope))
    case JavaIfStatement(condition, thenBlock, elseBlock) =>
      Seq(S.If(expression(condition, scope), block(thenBlock, scope), elseBlock.toSeq.flatMap(block(_, scope))))
    case JavaWhileStatement(condition, body) => Seq(S.While(expression(condition, scope), block(body, scope)))
    case loop: JavaForStatement => forLoop(loop, scope)
    case JavaReturnStatement(value) => Seq(S.Return(value.map(expression(_, scope))))
    case JavaUnparsableStatement(source) => Seq(S.Unsupported(source, "This Java source contains unsupported or unfinished syntax.", unparsable = true))
    case JavaUnsupportedStatement(source, reason) => Seq(S.Unsupported(source, reason, unparsable = false))
    case _: JavaDoWhileStatement => Seq(S.Unsupported("do ... while", "do-while loops are not supported", unparsable = false))
    case _: JavaYieldStatement => Seq(S.Unsupported("yield ...", "yield is not supported", unparsable = false))
    case _: JavaSwitchStatement => Seq(S.Unsupported("switch (...)", "switch statements are not supported", unparsable = false))
    // The printer's form of a loop over a variable declared before it, which keeps the last item afterwards.
    case JavaForEachStatement(declaration, iterable, body) if unsupportedType(declaration.javaType).isEmpty &&
        copiedCounter(declaration.name, body, scope).nonEmpty =>
      val (variable, rest) = copiedCounter(declaration.name, body, scope).get
      Seq(S.ForEach(variable, expression(iterable, scope), statements(rest, scope), None))
    case JavaForEachStatement(declaration, _, _) if unsupportedType(declaration.javaType).nonEmpty =>
      Seq(S.Unsupported(text(value), unsupportedType(declaration.javaType).get, unparsable = false))
    case JavaForEachStatement(declaration, _, _) if scope.hidesModuleField(declaration.name) =>
      Seq(S.Unsupported(text(value), hidingReason(declaration.name), unparsable = false))
    case JavaForEachStatement(declaration, iterable, body) =>
      Seq(S.ForEach(declaration.name, expression(iterable, scope), block(body, scope.withLocal(declaration)), Some(parsedType(declaration.javaType))))
    case value: JavaExpression => Seq(S.Evaluate(expression(value, scope)))
    case other => Seq(S.Unsupported(other.getClass.getSimpleName.stripPrefix("Java"), "Unsupported Java statement", unparsable = false))
  }

  private def assign(target: JavaTarget, value: ParsedExpression, scope: Scope): ParsedStatement =
    if target.sliceExpr.nonEmpty then S.AssignIndex(qualified(target.copy(sliceExpr = None), scope), expression(target.sliceExpr.get, scope), value)
    else qualified(target, scope) match {
      case E.Name(name) => S.Assign(name, None, value)
      case E.Member(receiver, name) => S.AssignMember(receiver, name, value)
      case unusable: E.Unsupported => S.Unsupported(s"${target.name} = ...", unusable.reason, unparsable = false)
      case other => S.Unsupported(s"${target.name} = ...", "Unsupported assignment target", unparsable = false)
    }

  /** `x op= v`, unsupported as a whole when its value has no shared form. */
  private def compound(target: JavaTarget, operator: String, value: JavaExpression, scope: Scope): ParsedStatement =
    compoundValue(target, operator, value, scope) match {
      case unusable: E.Unsupported =>
        S.Unsupported("", if unusable.reason.nonEmpty then unusable.reason else unusable.source, unparsable = false)
      case combined => assign(target, combined, scope)
    }

  private def compoundValue(target: JavaTarget, operator: String, value: JavaExpression, scope: Scope): ParsedExpression =
    if operator == "%=" && divisionOperand(target, scope) != DivisionOperand.Floating && divisionOperand(value, scope) == DivisionOperand.Floating then
      E.Unsupported("", reason = "Java integer compound remainder with a floating-point divisor")
    else if operator == "%=" then remainder(target, value, scope)
    else if operator == "/=" then
      if divisionOperand(target, scope) != DivisionOperand.Floating && divisionOperand(value, scope) == DivisionOperand.Floating then
        E.Unsupported("", reason = "Java integer compound division with a floating-point or unknown divisor")
      else division(target, value, scope) match {
        case unsupported: E.Unsupported => E.Unsupported("", reason = if unsupported.reason.nonEmpty then unsupported.reason else unsupported.source)
        case quotient => quotient
      }
    else expressionValue(JavaOperationBinary(target, operator.stripSuffix("="), value), scope)

  /** A counting `for` declares one counter, compares it with a bound (`<`, `<=`, `>`, `>=`) and
    * changes it by a whole-number literal in the direction of the bound, without the body assigning
    * the counter or a name in the bound. It becomes a fixed repetition, a counting loop or a stepped
    * while loop ([[ParsedStatement.countingLoop]]); the counter is observed only in the body, as Java
    * scopes it to the loop. Calls are assumed not to change the bound. Any other loop whose updates
    * are assignments runs its initialisation and then a while loop that ends with the updates.
    */
  private def forLoop(loop: JavaForStatement, scope: Scope): Seq[ParsedStatement] = {
    def isUpdate(value: JavaExpression): Boolean = value match {
      case JavaUpdateExpression(_: JavaTarget, _, _) | _: JavaAssignmentExpression => true
      case _ => false
    }
    countingLoop(loop, scope).getOrElse {
      if loop.update.forall(isUpdate) then {
        val inner = loop.init.foldLeft(scope) {
          case (current, declaration: JavaVariableDeclaration) => current.withLocal(declaration)
          case (current, _) => current
        }
        S.loopWithUpdate(statements(loop.init, scope), loop.condition.map(expression(_, inner)).getOrElse(E.Literal("True")),
          block(loop.bodyBlock, inner), loop.update.flatMap(statement(_, inner)))
      } else Seq(S.Unsupported("for (...)", "For-loop updates must be assignments or increments", unparsable = false))
    }
  }

  private def countingLoop(loop: JavaForStatement, scope: Scope): Option[Seq[ParsedStatement]] = loop match {
    case JavaForStatement(Seq(declaration @ JavaVariableDeclaration(counter, counterType, Some(start), _)),
        Some(JavaOperationBinary(JavaTarget(compared, Seq(), None), comparison @ ("<" | "<=" | ">" | ">="), limit)), Seq(update), body)
        if compared == counter && unsupportedType(counterType).isEmpty && !scope.hidesModuleField(counter) =>
      def literal(value: JavaExpression): Option[Int] = E.wholeNumber(expression(value, scope))
      val step = update match {
        case JavaUpdateExpression(JavaTarget(`counter`, Seq(), None), operator, _) => Some(if operator == "++" then 1 else -1)
        case JavaAssignmentExpression(JavaTarget(`counter`, Seq(), None), "+=", amount) => literal(amount)
        case JavaAssignmentExpression(JavaTarget(`counter`, Seq(), None), "-=", amount) => literal(amount).map(-_)
        case JavaAssignmentExpression(JavaTarget(`counter`, Seq(), None), "=", JavaOperationBinary(JavaTarget(`counter`, Seq(), None), operator @ ("+" | "-"), amount)) =>
          literal(amount).map(value => if operator == "+" then value else -value)
        case _ => None
      }
      val ascending = comparison.startsWith("<")
      val stable = !assigned(body).exists(name => name == counter || mentions(limit, name))
      step.filter(value => value != 0 && (value > 0) == ascending && stable).map { value =>
        val bound = expression(limit, scope)
        val stop = comparison match {
          case "<=" => E.offset(bound, 1)
          case ">=" => E.offset(bound, -1)
          case _ => bound
        }
        copiedCounter(counter, body, scope) match {
          // The printer's form of a loop over a variable declared before it, which keeps its last value afterwards.
          case Some((variable, rest)) =>
            S.countingLoop(variable, expression(start, scope), stop, value, statements(rest, scope), counterObserved = true)
          case None =>
            S.countingLoop(counter, expression(start, scope), stop, value, block(body, scope.copy(locals = scope.locals.updated(counter, declaration))),
              counterObserved = mentions(body, counter), typeHint = Some(parsedType(declaration.javaType)))
        }
      }
    case _ => None
  }

  /** A body that starts by copying the counter into a declared variable (`i = i2;`) and uses the counter nowhere else:
    * the variable and the rest of the body. Java cannot count with a variable declared before the loop and leave it at
    * its last value, so the printer counts with a fresh counter and copies it.
    */
  private def copiedCounter(counter: String, body: JavaExecutionBlock, scope: Scope): Option[(String, Seq[JavaStatement])] =
    body.statements match {
      case JavaAssignment(JavaTarget(variable, Seq(), None), JavaTarget(`counter`, Seq(), None)) +: rest
          if variable != counter && !rest.exists(mentions(_, counter)) && !rest.exists(assigned(_).contains(variable)) &&
            (scope.locals.contains(variable) || scope.module.exists(module => fieldTypes.contains(module -> variable))) =>
        Some((variable, rest))
      case _ => None
    }

  /** Names a statement assigns, including increments. */
  private def assigned(node: it.evadid.vm.parsing.generic.abstractions.GenericAST): Set[String] = (node match {
    case JavaAssignment(target, _) => Set(target.name)
    case JavaAugAssignment(target, _, _) => Set(target.name)
    case JavaAssignmentExpression(target, _, _) => Set(target.name)
    case JavaUpdateExpression(target: JavaTarget, _, _) => Set(target.name)
    case _ => Set.empty[String]
  }) ++ node.getChildren().flatMap(assigned)

  // Expressions


  private def expression(value: JavaExpression, scope: Scope): ParsedExpression = {
    expressionValue(value, scope) match {
      case unsupported: E.Unsupported if unsupported.origin.isEmpty => written(value).fold(unsupported)((source, span) =>
        unsupported.copy(source = source, origin = Some(span), reason = if unsupported.reason.isEmpty then unsupported.source else unsupported.reason))
      case index: E.Index => index.copy(origin = index.origin.orElse(origin(value)))
      case other => other
    }
  }

  private enum DivisionOperand { case Int32, PossiblyWidened, Floating, Unknown }
  import DivisionOperand.*

  private def width(name: String): DivisionOperand = name match {
    case "byte" | "short" | "int" => Int32
    case "long" => PossiblyWidened
    case "double" | "float" => Floating
    case _ => Unknown
  }

  private def declaredWidth(variable: JavaVariableDeclaration): DivisionOperand = variable.javaType match {
    case JAVA_FLOAT => Floating
    case JAVA_INTEGER =>
      // The grammar groups all integer widths. The declaration span still distinguishes long.
      val header = origin(variable).map(span => syntax.structured.codeMasked.substring(span.start, span.end).takeWhile(_ != '='))
      if header.exists("\\b(?:byte|short|int)\\b".r.findFirstIn(_).isDefined) then Int32 else PossiblyWidened
    case _ => Unknown
  }

  /** The kind of an arithmetic result. `int` arithmetic stays `int`: its overflow is a known difference to Python's
    * unbounded integers (ConversionInfo), as everywhere else.
    */
  private def promoted(kinds: Seq[DivisionOperand]): DivisionOperand =
    if kinds.contains(Floating) then Floating
    else if kinds.isEmpty || kinds.contains(Unknown) then Unknown
    else if kinds.forall(_ == Int32) then Int32
    else PossiblyWidened

  private lazy val programMethods = syntax.structured.programClasses.flatMap(_.functions) ++
    syntax.structured.looseMembers.collect { case method: it.evadid.vm.parsing.source.JavaFunctionStructured => method }

  private def returnWidth(path: Seq[String], values: Seq[JavaExpression], scope: Scope): DivisionOperand = {
    val currentClass = scope.owner.map(_.name).orElse(scope.module)
    val receiverClass = path.dropRight(1) match {
      case Seq() | Seq("this") => currentClass
      case Seq(receiver) => Some(scope.locals.get(receiver).fold(receiver)(_.javaType.typenameInCode))
      case _ => None
    }
    val returns = programMethods.filter(method => method.name == path.last && method.parameters.size == values.size &&
      (receiverClass.contains(method.className) || (path.size == 1 && method.className.isEmpty))).flatMap(_.returnType).map(width).distinct
    if returns.nonEmpty then returns match {
      case Seq(only) => only
      case _ => Unknown
    } else path.mkString(".").stripPrefix("java.lang.") match {
      case "Math.sqrt" | "Math.pow" | "Math.floor" | "Math.random" | "Double.parseDouble" => Floating
      case "Integer.parseInt" => Int32
      case "Math.round" => PossiblyWidened
      case "Math.abs" | "Math.max" | "Math.min" => promoted(values.map(divisionOperand(_, scope)))
      case _ => Unknown
    }
  }

  private def divisionOperand(value: JavaExpression, scope: Scope): DivisionOperand = value match {
    case JavaLiteral(raw, JAVA_INTEGER) => if raw.toIntOption.isDefined then Int32 else PossiblyWidened
    case JavaLiteral(_, JAVA_FLOAT) | JavaCastExpression(JAVA_FLOAT, _) => Floating
    case JavaCastExpression(JAVA_INTEGER, _) => PossiblyWidened
    case JavaParenthesizedExpression(inner) => divisionOperand(inner, scope)
    case JavaOperationUnary("+" | "-", inner) => divisionOperand(inner, scope)
    case field: JavaAttributeAccess => names(field).map(path => divisionOperand(JavaTarget(path.last, path.dropRight(1)), scope)).getOrElse(Unknown)
    case JavaTarget(name, path, None) =>
      val owner = scope.owner.map(_.name).orElse(scope.module)
      val receiver = path match {
        case Seq() | Seq("this") => owner
        case Seq(value) => Some(scope.locals.get(value).fold(value)(_.javaType.typenameInCode))
        case _ => None
      }
      val local = if path.isEmpty then scope.locals.get(name).map(declaredWidth) else None
      local.orElse(receiver.flatMap(cls => fieldTypes.get(cls -> name)).map(width)).getOrElse(Unknown)
    case JavaFunctionCall(target, values) => returnWidth(target.locationString :+ target.name, values, scope)
    case JavaCallExpression(callee, values) => names(callee).map(returnWidth(_, values, scope)).getOrElse(Unknown)
    case JavaOperationBinary(left, "+" | "-" | "*" | "/" | "%", right) => promoted(Seq(divisionOperand(left, scope), divisionOperand(right, scope)))
    case _ => Unknown
  }

  private def division(left: JavaExpression, right: JavaExpression, scope: Scope): ParsedExpression = {
    def operand(value: JavaExpression): ParsedExpression = value match {
      case JavaLiteral(raw, _) if raw.matches("[0-9]+\\.0") => E.Literal(raw.stripSuffix(".0"))
      case JavaCastExpression(tpe, inner) if tpe.typenameInCode == "double" => expression(inner, scope)
      case other => expression(other, scope)
    }
    val dividend = operand(left)
    val divisor = operand(right)
    val quotient = E.Binary("/", dividend, divisor)
    (divisionOperand(left, scope), divisionOperand(right, scope)) match {
      case (Floating, _) | (_, Floating) =>
        if numericLiteral(divisor).exists(value => value.isFinite && value != 0) then quotient
        else E.Binary("quotient", dividend, divisor)
      // Java truncates like `int(a / b)`; both fail for a zero divisor. Overflow (MIN_VALUE / -1) is int overflow.
      case (Int32, Int32) => E.Call(Seq("int"), Seq(quotient))
      case _ => E.Unsupported("Java division with an unverified divisor or numeric range")
    }
  }

  private def expressionValue(value: JavaExpression, scope: Scope): ParsedExpression = value match {
    case JavaLiteral("null", _) => E.NoneValue
    case JavaLiteral(raw, JAVA_BOOL) => E.Literal(raw.capitalize)
    case JavaLiteral(raw, JAVA_STRING) => it.evadid.vm.conversion.parsed.SourceLiterals.java(raw).fold[ParsedExpression](
      E.Unsupported("", reason = "This text literal is not supported."))(text => E.Literal(it.evadid.vm.conversion.parsed.SourceLiterals.quoted(text)))
    case JavaLiteral(raw, _) => E.Literal(it.evadid.vm.conversion.parsed.SourceLiterals.number(raw).getOrElse(raw))
    case target: JavaTarget if target.sliceExpr.nonEmpty => E.Index(qualified(target.copy(sliceExpr = None), scope), expression(target.sliceExpr.get, scope))
    case JavaSubscript(receiver, Seq(index)) => E.Index(expression(receiver, scope), expression(index, scope))
    // Arrays are lists: `new int[n]` holds n items of the type's default, as Java initializes them.
    // Arrays of arrays (nested initializers, several dimensions) have no shared form yet.
    case JavaArrayCreation(elementType, _, _) if unsupportedType(elementType).nonEmpty =>
      E.Unsupported(text(value), reason = unsupportedType(elementType).get)
    case JavaArrayCreation(elementType, Seq(length), None) if !elementType.isInstanceOf[JAVA_ARRAY[?]] =>
      val element = parsedType(elementType)
      defaultItem(element).fold(reason => E.Unsupported(text(value), reason = reason),
        item => E.ListFilled(expression(length, scope), E.Literal(item), Some(element)))
    case JavaArrayCreation(JAVA_ARRAY(element), Seq(), Some(JavaArrayInitializer(values)))
        if !element.isInstanceOf[JAVA_ARRAY[?]] && !values.exists(_.isInstanceOf[JavaArrayInitializer]) =>
      E.ListOf(values.map(expression(_, scope)), Some(parsedType(element)))
    // `{a, b}` initializes a declared array; the declaration gives the item type.
    case JavaArrayInitializer(values) if !values.exists(_.isInstanceOf[JavaArrayInitializer]) => E.ListOf(values.map(expression(_, scope)))
    case JavaNewExpression(JAVA_UNPARSABLE_TYPE("ArrayList" | "java.util.ArrayList"), arguments) =>
      expressionValue(JavaNewExpression(JAVA_LIST(JAVA_ANY), arguments), scope)
    case JavaNewExpression(javaType, _) if unsupportedType(javaType).nonEmpty => E.Unsupported(text(value), reason = unsupportedType(javaType).get)
    case JavaNewExpression(JAVA_LIST(elementType), arguments) =>
      val element = Option.when(elementType != JAVA_ANY)(parsedType(elementType))
      arguments.map(expression(_, scope)) match {
        // The capacity of a new list does not change its items.
        case Seq() | Seq(E.Literal(_)) => E.ListOf(Nil, element)
        case Seq(list: E.ListOf) => list.copy(element = element.orElse(list.element))
        case Seq(list: E.ListFilled) => list.copy(element = element.orElse(list.element))
        case _ => E.Unsupported("new ArrayList<>(...) copying a list")
      }
    case target: JavaTarget => qualified(target, scope)
    case JavaParenthesizedExpression(inner) => expression(inner, scope)
    case JavaCastExpression(javaType, operand) =>
      JavaSpelling.cast(javaType.typenameInCode).fold[ParsedExpression](E.Unsupported(s"(${javaType.typenameInCode}) ..."))(
        builtin => E.Call(Seq(builtin), Seq(expression(operand, scope))))
    // `String.valueOf(s.charAt(i))` is the letter at i; a bare `char` has no shared form (it adds like a number).
    case JavaCallExpression(callee, Seq(JavaCallExpression(JavaAttributeAccess(receiver, "charAt"), Seq(index))))
        if names(callee).contains(Seq("String", "valueOf")) && !scope.locals.contains("String") =>
      E.MethodCall(expression(receiver, scope), "charAt", Seq(expression(index, scope)))
    case JavaFunctionCall(target, Seq(JavaCallExpression(JavaAttributeAccess(receiver, "charAt"), Seq(index))))
        if (target.locationString :+ target.name) == Seq("String", "valueOf") && !scope.locals.contains("String") =>
      E.MethodCall(expression(receiver, scope), "charAt", Seq(expression(index, scope)))
    case JavaCallExpression(JavaAttributeAccess(_, "charAt"), Seq(_)) =>
      E.Unsupported("", reason = "Java's char values are not supported; String.valueOf(text.charAt(i)) is the letter at i.")
    case JavaOperationUnary("!", JavaCallExpression(JavaAttributeAccess(receiver, "equals"), Seq(other))) =>
      E.Binary("!=", expression(receiver, scope), expression(other, scope))
    case JavaOperationUnary("!", JavaCallExpression(JavaAttributeAccess(receiver, "isEmpty"), Seq())) =>
      E.Binary("!=", expression(receiver, scope), E.Literal("\"\""))
    case JavaOperationUnary(operator, operand) => E.Unary(JavaSpelling.operators.getOrElse(operator, operator), expression(operand, scope))
    // `a.compareTo(b) < 0` orders texts, as Python's `a < b`.
    case JavaOperationBinary(JavaCallExpression(JavaAttributeAccess(receiver, "compareTo"), Seq(other)), operator @ ("<" | "<=" | ">" | ">="),
        JavaLiteral("0", _)) => E.Binary(operator, expression(receiver, scope), expression(other, scope))
    // `null` compares by identity, as Python's `is None`.
    case JavaOperationBinary(left, operator @ ("==" | "!="), right) if Seq(left, right).exists {
        case JavaLiteral("null", _) => true
        case _ => false
      } => E.Binary(if operator == "==" then "is" else "is not", expression(left, scope), expression(right, scope))
    case JavaOperationBinary(left, "/", right) => division(left, right, scope)
    case JavaOperationBinary(left, "%", right) => remainder(left, right, scope)
    case JavaOperationBinary(_, ">>>", _) => E.Unsupported("... >>> ...", reason = "The unsigned right shift >>> is not supported.")
    case JavaOperationBinary(left, operator, right) =>
      E.Binary(JavaSpelling.operators.getOrElse(operator, operator), expression(left, scope), expression(right, scope))
    case JavaFunctionCall(target, arguments) => call(target.locationString :+ target.name, arguments.map(expression(_, scope)), scope)
    // The Java printer spells text equality and emptiness with String methods (JavaSpelling).
    case JavaCallExpression(JavaAttributeAccess(receiver, "equals"), Seq(other)) => E.Binary("==", expression(receiver, scope), expression(other, scope))
    case JavaCallExpression(JavaAttributeAccess(receiver, "isEmpty"), Seq()) => E.Binary("==", expression(receiver, scope), E.Literal("\"\""))
    case JavaCallExpression(JavaAttributeAccess(receiver, name), arguments) =>
      names(receiver) match {
        // A method of a static field's value, e.g. `items.add(3)` on a list field of the class.
        case Some(Seq(field)) if !scope.locals.contains(field) && scope.owner.exists(_.fields.get(field).exists(_.modifiers.contains("static"))) =>
          E.MethodCall(expression(receiver, scope), name, arguments.map(expression(_, scope)))
        case Some(path) => call(path :+ name, arguments.map(expression(_, scope)), scope)
        case None => E.MethodCall(expression(receiver, scope), name, arguments.map(expression(_, scope)))
      }
    // `Main.count` reads a module variable of the entry class.
    case JavaAttributeAccess(JavaTarget(owner, Seq(), None), name) if scope.module.contains(owner) && !scope.locals.contains(owner) =>
      qualified(JavaTarget(name, Seq(owner)), scope)
    case JavaAttributeAccess(JavaTarget("Math", Seq(), None), "PI") if !scope.locals.contains("Math") => E.Call(Seq("pi"), Nil)
    case JavaAttributeAccess(receiver, name) => expression(receiver, scope) match {
      // A member of an unusable value is as unusable.
      case unusable: E.Unsupported if names(receiver).exists(path => scope.unusable.contains(path.head)) =>
        E.Unsupported(text(value), reason = unusable.reason)
      case instance => E.Member(instance, name)
    }
    case JavaNewExpression(javaType, arguments) => E.Construct(javaType.typenameInCode, arguments.map(expression(_, scope)))
    case JavaArrayCreation(elementType, _, _) => E.Unsupported(s"new ${elementType.typenameInCode}[...]")
    case _: JavaArrayInitializer => E.Unsupported("{...}")
    case _: JavaConditionalExpression => E.Unsupported("... ? ... : ...")
    case _: JavaLambdaExpression => E.Unsupported("(...) -> ...")
    case _: JavaSwitchExpression => E.Unsupported("switch (...) { ... }")
    case JavaMethodReference(_, name) => E.Unsupported(s"...::$name")
    case JavaUnsupportedExpression(source, reason) => E.Unsupported(source, reason = reason)
    case other => E.Unsupported(other.getClass.getSimpleName.stripPrefix("Java"))
  }

  private def names(value: JavaExpression): Option[Seq[String]] = value match {
    case JavaTarget(name, location, None) => Some(location :+ name)
    case JavaAttributeAccess(receiver, name) => names(receiver).map(_ :+ name)
    case _ => None
  }

  /** Resolves implicit `this`, the module qualifier and `this.` prefixes. */
  private def qualified(target: JavaTarget, scope: Scope): ParsedExpression = {
    val written = (target.locationString :+ target.name).mkString(".")
    val path = (target.locationString :+ target.name).dropWhile(name => scope.module.contains(name) && target.locationString.nonEmpty)
    path match {
      case _ if target.locationString.headOption == scope.module && target.locationString.nonEmpty && scope.locals.contains(target.name) =>
        E.Unsupported(written, reason = hidingReason(target.name))
      case name +: _ if scope.unusable.contains(name) => E.Unsupported(written, reason = scope.unusable(name))
      case Seq("this") => E.Self
      case Seq("Math", "PI") if !scope.locals.contains("Math") => E.Call(Seq("pi"), Nil)
      case Seq(name) if !scope.locals.contains(name) && scope.owner.exists(_.fields.get(name).exists(_.modifiers.contains("static"))) =>
        E.Member(E.Name(scope.owner.get.name), name)
      case Seq(name) if !scope.locals.contains(name) && scope.owner.exists(owner => owner.fields.contains(name) && !owner.isStatic) => E.Member(E.Self, name)
      case Seq(name) => E.Name(name)
      case head +: rest => rest.foldLeft[ParsedExpression](if head == "this" then E.Self else E.Name(head))(E.Member(_, _))
    }
  }

  private def call(rawPath: Seq[String], arguments: Seq[ParsedExpression], scope: Scope): ParsedExpression = {
    val path = (if rawPath.size > 1 && scope.module.contains(rawPath.head) then rawPath.tail else rawPath)
      .mkString(".").stripPrefix("java.lang.").split('.').toSeq
    (path, arguments) match {
      case (Seq("List", "of") | Seq("Arrays", "asList") | Seq("java", "util", "List", "of"), items) => E.ListOf(items)
      // `println(a + " " + b)` prints several values separated by spaces, as Python's `print(a, b)`: the printer's form.
      case (Seq("System", "out" | "err", "println"), Seq(single)) if printedValues(single).size > 1 => E.Call(path, printedValues(single))
      case (Seq("Collections", "nCopies"), Seq(length, value)) => E.ListFilled(length, value)
      // The shared split is a dependency: `WorkbookText.split(t, sep)` unless the program defines its own class.
      case (Seq("WorkbookText", "split"), Seq(text, separator)) if !syntax.structured.classes.exists(cls => !cls.library && cls.name == "WorkbookText") =>
        E.MethodCall(text, "splitText", Seq(separator))
      // The arithmetic helper is a dependency: its calls are the shared operators unless the program defines its own class.
      case (Seq("WorkbookMath", method), Seq(left, right)) if KnownDependencies.arithmeticMethods.contains(method) &&
          !syntax.structured.classes.exists(cls => !cls.library && cls.name == "WorkbookMath") =>
        E.Binary(KnownDependencies.arithmeticMethods(method), left, right)
      // The Java printer spells Python's floor division and power with java.lang.Math.
      case (Seq("Math", "floor"), Seq(E.Binary("/", left, right))) => E.Binary("//", left, right)
      case (Seq("Math", "floor"), Seq(truncated @ E.Call(Seq("int"), Seq(_)))) => truncated
      // Java's power is a decimal number, also of whole numbers: `float(a ** b)`.
      case (Seq("Math", "pow"), Seq(base, exponent)) => E.Call(Seq("float"), Seq(E.Binary("**", base, exponent)))
      // Java's floor division and modulo of whole numbers are Python's // and %.
      case (Seq("Math", "floorDiv"), Seq(value, divisor)) => E.Binary("//", value, divisor)
      case (Seq("Math", "floorMod"), Seq(value, divisor)) => E.Binary("%", value, divisor)
      // Library helpers are printed as static methods of their dependency class.
      case (qualified, _) if KnownDependencies.functionForJavaCall(qualified).nonEmpty =>
        E.Call(Seq(KnownDependencies.functionForJavaCall(qualified).get), arguments)
      case (qualified, _) if JavaSpelling.calls.contains(qualified) => E.Call(Seq(JavaSpelling.calls(qualified)), arguments)
      // Other java.lang.Math methods have no shared built-in; a plain call would print as an unimported `math.…`.
      case (Seq("Math", name), _) => E.Unsupported("", reason = s"Math.$name has no shared form.")
      // Other methods of Java's own classes have no shared form either.
      case (owner +: name +: rest, _) if isStandardClass(owner, scope) && (owner != "System" || systemMembers(name) || rest.headOption.exists(printStreamMethods)) &&
          it.evadid.vm.naming.KnownBeEntityNames.resolveCanonicalNames(path.mkString(".")).isEmpty => E.Unsupported("", reason = s"${(owner +: name +: Nil).mkString(".")} has no shared form.")
      case (Seq(name), _) if !scope.locals.contains(name) && scope.owner.exists(_.methods.contains(name)) =>
        val owner = scope.owner.get
        if owner.methods(name) then E.Call(Seq(owner.name, name), arguments)
        else if owner.isStatic then E.Unsupported(s"$name(...)", reason = s"The instance method '$name' needs an object.")
        else E.MethodCall(E.Self, name, arguments)
      case _ => E.Call(path, arguments)
    }
  }

  /** The values of `a + " " + b + " " + c`, Java's spelling of printing several values; one value otherwise. */
  private def printedValues(value: ParsedExpression): Seq[ParsedExpression] = value match {
    case E.Binary("+", E.Binary("+", left, E.Literal("\" \"")), right) => printedValues(left) :+ right
    case other => Seq(other)
  }

  /** Classes of Java's standard library (or a package path into it), unless the program names its own so. */
  private def isStandardClass(name: String, scope: Scope): Boolean =
    !scope.locals.contains(name) && !syntax.structured.classes.exists(cls => !cls.library && cls.name == name) &&
      !scope.owner.exists(_.fields.contains(name)) && !scope.module.exists(module => fieldTypes.contains(module -> name)) &&
      (standardClasses(name) || name == "java" || name == "javax")
  /** `System`'s own methods and its streams' other methods; other paths into `System` are unknown dependencies. */
  private val systemMembers = Set("currentTimeMillis", "nanoTime", "exit", "getProperty", "getenv", "arraycopy", "lineSeparator", "identityHashCode", "gc")
  private val printStreamMethods = Set("print", "printf", "format", "write", "flush", "append", "close", "checkError")
  private val standardClasses = Set("System", "String", "Integer", "Double", "Long", "Float", "Short", "Byte", "Boolean", "Character",
    "Math", "StrictMath", "Collections", "Arrays", "Objects", "List", "Map", "Set", "Thread", "StringBuilder", "Scanner", "Random",
    "Optional", "Stream", "IntStream", "Runtime")

  /** The value Java gives a new array item of `element` type, or why it has no shared form. */
  private def defaultItem(element: ParsedType): Either[String, String] = element match {
    case ParsedType.Integer | ParsedType.Numeric => Right("0")
    case ParsedType.Boolean => Right("False")
    case ParsedType.Text => Left("New String arrays hold null items, which have no shared form. Initialize them with {...}.")
    case _ => Left("Arrays of this item type need their items, for example {a, b}.")
  }

  /** The shared form of a type [[unsupportedType]] accepts. */
  private def parsedType(value: JavaType[?]): ParsedType = value match {
    case JAVA_ARRAY(element) => ParsedType.ListOf(parsedType(element))
    case JAVA_LIST(element) => ParsedType.ListOf(parsedType(element))
    case _: (JAVA_INTEGER.type | JAVA_INTEGER_HEX.type | JAVA_INTEGER_OCT.type | JAVA_INTEGER_BIN.type) => ParsedType.Integer
    case JAVA_FLOAT => ParsedType.Numeric
    case JAVA_BOOL => ParsedType.Boolean
    case JAVA_STRING => ParsedType.Text
    case JAVA_ANY => ParsedType.AnyValue
    case named: JAVA_UNPARSABLE_TYPE => named.str match {
      case "void" => ParsedType.Unit
      case "Object" => ParsedType.AnyValue
      // Boxed items of generic lists.
      case "Integer" | "Long" | "Short" => ParsedType.Integer
      case "Double" | "Float" => ParsedType.Numeric
      case "Boolean" => ParsedType.Boolean
      case "Date" | "LocalDate" => ParsedType.Date
      case other => ParsedType.Named(other)
    }
    case _ => ParsedType.AnyValue
  }
}
