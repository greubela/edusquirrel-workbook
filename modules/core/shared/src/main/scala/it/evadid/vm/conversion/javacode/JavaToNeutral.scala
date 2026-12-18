package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.UnsupportedReason
import it.evadid.vm.conversion.layer.Phase.Adjusted
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.code.errors.{ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.conversion.intrinsics.{ConversionIntrinsics, OperatorIntrinsics}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{SourceLines, StructureType}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.{GenericAstElement, Program}
import it.evadid.vm.conversion.intrinsics.IntrinsicSpellings
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralCountingHead, NeutralExpression, NeutralFunctionKind, NeutralOperator, NeutralParameter, NeutralProgram, NeutralStatement, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.javacode.JavaCountingLoops.{assigned, mentions}

/** A member of a global script, lowered: the name it declares in the namespace global scripts share (`name`), its
  * lowering, what it is when an earlier script declares that name (`declaredBefore`) and the comments before it, which
  * stay with it either way.
  */
private[conversion] final case class JavaScriptMember(name: Option[String], lowered: Seq[NeutralStatement], declaredBefore: NeutralStatement,
    comments: Seq[NeutralStatement] = Nil)

/** A global script (the members of a class with a program start) lowered without its place among the program's scripts:
  * its members but the start, the start as a function (its body is the script's startup code where the start runs as
  * such) with the comments before it, the comments after the last member, how many methods it names `main`, whether
  * the start is empty, and the names it declares.
  */
private[conversion] final case class JavaScriptPart(members: Vector[JavaScriptMember], start: NeutralStatement.FunctionDef,
    startComments: Seq[NeutralStatement], trailing: Seq[NeutralStatement], mains: Int, empty: Boolean, declared: Set[String])

/** One module of a Java program lowered with the whole program's facts ([[JavaProgramFacts]]): its object classes
  * (top-level, then nested ones), its loose statements (each marked whether it defines part of the program's module),
  * its global scripts and its unused code's functions. The program joins its modules' parts ([[JavaToNeutral.joined]]).
  */
private[conversion] final case class JavaModulePart(classes: Vector[NeutralStatement], nested: Vector[NeutralStatement],
    loose: Vector[(Boolean, NeutralStatement)], scripts: Vector[JavaScriptPart], unused: Vector[NeutralStatement])

/** Java's lowering: its program, after [[MoveMainMethodsToGlobalCode]], becomes the language-neutral
  * [[NeutralProgram]], module by module ([[module]], with the whole program's facts), then joined ([[joined]]). Global
  * code holds module variables and functions; the first global script's `main` is the entry
  * function (`main1` when that script overloads `main` and later scripts have starts), further scripts' are the
  * uncalled functions `main2`, `main3`, … Classes are object classes. Loose
  * statements outside any class (a `.jsh` module's) are the entry function's body; methods and static fields among
  * them are module code. The static methods of the unused code's class
  * (`UnusedCode`, [[Program.unusedCode]]) are module functions of the first global script, before its start. Library
  * classes (the generated `Turtle`, …) are provided by their dependencies and skipped. Each node's text is its
  * module's (`texts`, by its origin).
  */
private[conversion] object JavaToNeutral {
  /** A module (or a program read as one) lowered with the whole program's `facts`. */
  def module(texts: Map[ModuleId, String], program: Program[JavaCompilationUnit[Adjusted]], facts: JavaProgramFacts): JavaModulePart =
    new JavaToNeutral(texts, program, facts).part

  /** The function the start of the global script at `index` becomes: the entry function `main` for the first one, the
    * uncalled `main2`, `main3`, … for later ones.
    */
  def startName(index: Int): String = if index == 0 then "main" else s"main${index + 1}"

  /** The function the first global script's start becomes when that script overloads `main` (its helper is the function
    * `main`) and later scripts have starts: startup calls it as it calls the entry function, so a run started at a later
    * script does not run it.
    */
  val overloadedStartName: String = "main1"

  /** The names the first global script's start may have: what startup calls unless a later script's start is chosen. */
  val firstStartNames: Seq[String] = Seq(startName(0), overloadedStartName)

  /** The program of its modules' parts, in module order: every object class (top-level ones first), the loose code, then
    * the global scripts numbered across all modules ([[script]]). Statements outside a class are the body of `main`, as a
    * snippet of it: they become the entry function, so their variables are locals of main; methods and static fields
    * among them (JShell's top-level declarations, a `.jsh` module's) are the program's functions and variables, as
    * global code's are; comments stay with what follows them. Without global code, the unused code's functions follow
    * the module's definitions, before the start.
    */
  def joined(parts: Vector[JavaModulePart]): NeutralProgram = {
    val scripts = parts.flatMap(_.scripts)
    val unused = parts.flatMap(_.unused)
    val loose = parts.flatMap(_.loose)
    val (definitions, code, trailing) = loose.foldLeft((Vector.empty[NeutralStatement], Vector.empty[NeutralStatement], Vector.empty[NeutralStatement])) {
      case ((definitions, code, comments), (_, comment: S.Comment)) => (definitions, code, comments :+ comment)
      case ((definitions, code, comments), (true, statement)) => (definitions ++ comments :+ statement, code, Vector.empty)
      case ((definitions, code, comments), (false, statement)) => (definitions, code ++ comments :+ statement, Vector.empty)
    }
    val ownMain = definitions.exists { case function: S.FunctionDef => function.name == "main" && function.parameters.isEmpty; case _ => false }
    val global = scripts.indices.flatMap(index => script(scripts, index, if index == 0 then unused else Nil))
    val unusedHere = if scripts.isEmpty then unused else Nil
    val snippet = if scripts.nonEmpty || ownMain || code.isEmpty then loose.map(_._2) ++ unusedHere
    else definitions ++ unusedHere :+ S.FunctionDef("main", Nil, None, code ++ trailing, NeutralFunctionKind.Function) :+
      S.Evaluate(E.Call(Seq("main"), Nil))
    NeutralProgram(parts.flatMap(_.classes) ++ parts.flatMap(_.nested) ++ snippet ++ global)
  }

  /** The global script at `index` of the program's `scripts`: its variables and functions, then its `main` as a function.
    * The first script's `main` is the program's entry function ([[it.evadid.vm.conversion.printing.EntryFunction]]), so
    * its variables stay locals; later scripts' are the uncalled functions `main2`, `main3`, … Global scripts share one
    * namespace: a static member an earlier script declares has no shared form here. A script may overload main:
    * `main(String[] args)` is the start, a `main` of other parameters a helper function `main` (helpers of different
    * numbers of parameters are overloads). The first script's start then runs as startup code, or, when later scripts
    * have starts that a run may choose instead, as the called function `main1` (unless the program declares a `main1`
    * itself). An empty `main` starts nothing, so an empty program stays empty.
    */
  private def script(scripts: Vector[JavaScriptPart], index: Int, unused: Seq[NeutralStatement]): Seq[NeutralStatement] = {
    val part = scripts(index)
    val declaredBefore = scripts.take(index).flatMap(_.declared).toSet
    val declarations = part.members.flatMap(member =>
      member.comments ++ (if member.name.exists(declaredBefore) then Seq(member.declaredBefore) else member.lowered)) ++ unused
    val calledStart = index == 0 && part.mains > 1 && !part.empty && scripts.size > 1 && !scripts.flatMap(_.declared).contains(overloadedStartName)
    val name = if calledStart then overloadedStartName else startName(index)
    val start =
      if index == 0 && (part.mains > 1 || part.empty) && !calledStart then part.start.body
      else if part.empty then Nil
      else {
        val entry = part.start.copy(name = name)
        if index == 0 then Seq(entry, S.Evaluate(E.Call(Seq(name), Nil))) else Seq(entry)
      }
    declarations ++ part.startComments ++ start ++ part.trailing
  }
}

private final class JavaToNeutral(texts: Map[ModuleId, String], javaProgram: Program[JavaCompilationUnit[Adjusted]], facts: JavaProgramFacts) {
  /** The text of the module `node` was read from. */
  private def source(node: JavaAstElement[?]): String = texts(node.origin.module)

  private val widths = JavaNumericWidths(facts)

  private def text(node: JavaAstElement[Adjusted]): String = node.span.text(source(node))

  private def isLibrary(definition: JavaClassDef[Adjusted]): Boolean = JavaLibraryClasses.isLibrary(definition)

  private def unsupportedType(value: JavaType): Option[String] = JavaTypeLowering.unsupported(value)

  private def parsedType(value: JavaType): NeutralType = JavaTypeLowering.lowered(value)

  /** `result`, or `unsupported` with the reason when a part of it has no shared form (a type, an array's items): the
    * smallest expression, statement or class around that part becomes unsupported, readable Java never fails.
    */
  private def orUnsupported[A](result: => A)(unsupported: String => A): A = try result catch {
    case error: ProgrammingConversionException if error.error.kind == ProgrammingConversionKind.UnsupportedConstruct => unsupported(error.getMessage)
  }

  private def located[A](node: JavaAstElement[Adjusted])(result: => A): A = try result catch {
    case error: ProgrammingConversionException if error.error.span.isEmpty =>
      val span = node.span
      throw new ProgrammingConversionException(error.getMessage, error.error.copy(span = Some(span),
        line = Some(span.startLine), column = Some(SourceLines(source(node)).column(span.start))))
  }

  /** A class being read: its fields, and whether each of its methods is static, by name and number of parameters. */
  private final case class Owner(name: String, fields: Map[String, JavaVariableDeclaration[Adjusted]], methods: Map[(String, Int), Boolean], isStatic: Boolean) {
    /** Whether the method `name` a call passes `arity` arguments to is static: the overload of that many parameters, else the first. */
    def isStaticMethod(name: String, arity: Int): Option[Boolean] =
      methods.get(name -> arity).orElse(methods.collectFirst { case ((`name`, _), static) => static })
  }

  /** What the lowering knows where it reads: the class it reads, its locals, the locals assigned again, and the names
    * without a shared form (`unsupported`, with the reason): a local hiding a module field, the program's arguments.
    * Their declarations and uses become unsupported parts.
    *
    * Which declarations a construct brings into scope follows Java's rules, read from [[JavaLocals]] (which also says
    * why this walk is not that one's). The lowering adds its own policies: the variables of loose code are the module's,
    * which its methods see (as in JShell); a local hiding a module field is unsupported, unless it is a parameter or a
    * counting loop's counter ([[seeing]]).
    */
  private final case class Scope(owner: Option[Owner], locals: Map[String, JavaVariableDeclaration[Adjusted]], reassigned: Set[String] = Set.empty,
      unsupported: Map[String, String] = Map.empty) {
    def withLocal(declaration: JavaVariableDeclaration[Adjusted]): Scope = hiding(declaration).fold(seeing(Vector(declaration)))(reason =>
      copy(unsupported = unsupported.updated(declaration.name, reason)))

    def withLocals(declarations: Seq[JavaVariableDeclaration[Adjusted]]): Scope = declarations.foldLeft(this)(_.withLocal(_))

    /** `declarations` as locals without the check for [[hiding]]: a method's parameters, a counting loop's counter. */
    def seeing(declarations: Seq[JavaVariableDeclaration[Adjusted]]): Scope =
      copy(locals = locals ++ declarations.map(declaration => declaration.name -> declaration), unsupported = unsupported -- declarations.map(_.name))

    /** Why `declaration` has no shared form: a local of the module's code hiding a module field. */
    def hiding(declaration: JavaVariableDeclaration[Adjusted]): Option[String] =
      Option.when(owner.isEmpty && facts.globalFields.contains(declaration.name))(
        s"The local variable ${declaration.name} hides a module field with the same name.")
  }

  /** A method's body; one without a body ([[JavaUnsupported]] reports it) has an empty one. */
  private def bodyOf(method: JavaMethodDef[Adjusted]): JavaBlock[Adjusted] = method.body.getOrElse(JavaBlock(method.origin, Vector.empty))

  lazy val part: JavaModulePart = {
    val topLevel = javaProgram.classDefinitions.flatMap(_.statements).filterNot {
      case definition: JavaClassDef[Adjusted] => isLibrary(definition)
      case _ => false
    }
    val classes = topLevel.collect { case definition: JavaClassDef[Adjusted] => definition }
    val nested = classes.flatMap(_.members.collect { case inner: JavaClassDef[Adjusted] => inner })
    val moduleScope = Scope(None, Map.empty)
    val looseStatements = topLevel.filterNot(_.isInstanceOf[JavaClassDef[Adjusted]])
    val looseCode = looseStatements.filter {
      case _: JavaMethodDef[Adjusted] => false
      case field: JavaVariableDeclaration[Adjusted] => !field.isStatic
      case _ => true
    }
    JavaModulePart(classes.map(classDef), nested.map(classDef), lowerLoose(looseStatements, moduleScope.copy(reassigned = looseCode.flatMap(assigned).toSet)),
      javaProgram.globalCode.map(script(_, moduleScope)), unusedCode(moduleScope).toVector)
  }

  /** Loose statements, each marked whether it defines part of the program's module (functions, classes, static fields)
    * rather than running in `main`. A static field is a module variable ([[moduleField]]) and ends a run of statements
    * lowered together, so it is never a loop's counter declaration.
    */
  private def lowerLoose(values: Seq[JavaStatement[Adjusted]], scope: Scope): Vector[(Boolean, NeutralStatement)] = {
    val runs = values.foldLeft(Vector.empty[Either[JavaVariableDeclaration[Adjusted], Vector[JavaStatement[Adjusted]]]]) {
      case (done, field: JavaVariableDeclaration[Adjusted]) if field.isStatic => done :+ Left(field)
      case (done :+ Right(run), other) => done :+ Right(run :+ other)
      case (done, other) => done :+ Right(Vector(other))
    }
    runs.foldLeft((Vector.empty[(Boolean, NeutralStatement)], scope)) {
      case ((done, current), Left(field)) => (done ++ located(field)(moduleField(field, current)).map(true -> _), current)
      case ((done, current), Right(run)) => (done ++ statements(run, current).map {
        case definition@(_: S.FunctionDef | _: S.ClassDef) => true -> definition
        case source: S.Unsupported if source.definition.nonEmpty => true -> source
        case other => false -> other
      }, current.withLocals(run.flatMap(JavaLocals.declares)))
    }._1
  }

  /** A module variable: a static field of global code, or of loose code. */
  private def moduleField(field: JavaVariableDeclaration[Adjusted], scope: Scope): Seq[NeutralStatement] =
    unsupportedType(field.javaType).fold(Seq[NeutralStatement](S.Declare(field.name, Some(parsedType(field.javaType)), field.value.map(expression(_, scope)),
      Some(field.span))))(reason =>
      Seq(S.Unsupported(text(field), reason, unparsable = false)))

  /** The static methods of the unused code's classes (`UnusedCode.java`) and its methods outside a class
    * (`UnusedCode.jsh`) as module functions; anything else there has no shared form.
    */
  private def unusedCode(scope: Scope): Seq[NeutralStatement] = javaProgram.unusedCode.flatMap(_.statements).filterNot(_.isTrivia).flatMap {
    case method: JavaMethodDef[Adjusted] => Seq(located(method)(moduleFunction(method, scope)))
    case owner: JavaClassDef[Adjusted] => owner.members.filterNot(_.isTrivia).map {
      case method: JavaMethodDef[Adjusted] if method.isStatic => located(method)(moduleFunction(method, scope))
      case other => S.Unsupported(other.span.relativeText(source(other)), "The unused code holds static methods only.", unparsable = false,
        Some(other.span), other.asDefinition)
    }
    case other => Seq(S.Unsupported(other.span.relativeText(source(other)), "The unused code holds static methods only.",
      unparsable = false, Some(other.span), other.asDefinition))
  }


  /** The name a member of a global script declares in the namespace global scripts share. */
  private def declaredName(member: JavaStatement[Adjusted]): Option[String] = member match {
    case field: JavaVariableDeclaration[Adjusted] => Some(field.name)
    case method: JavaMethodDef[Adjusted] if method.name != "main" => Some(method.name)
    case _ => None
  }

  /** A global script without its place among the program's scripts, which [[JavaToNeutral.joined]] gives it. */
  private def script(unit: JavaCompilationUnit[Adjusted], scope: Scope): JavaScriptPart = located(unit) {
    val members = unit.statements.filterNot(_.isTrivia)
    val mains = members.collect { case method: JavaMethodDef[Adjusted] if method.name == "main" => method }
    val main = MoveMainMethodsToGlobalCode.startOf(members).get
    val startScope = main.parameters.headOption.filter(arguments => mentions(bodyOf(main), arguments.name)).fold(scope)(arguments =>
      scope.copy(unsupported = scope.unsupported.updated(arguments.name, "Program arguments cannot be represented by the shared startup expression.")))

    def undeclared(statements: Seq[NeutralStatement]) = JavaScriptMember(None, statements, S.Pass)

    // Each member with the comments before it, and the comments after the last member.
    val (commented, trailing) = unit.statements.foldLeft((Vector.empty[(Vector[NeutralStatement], JavaStatement[Adjusted])], Vector.empty[NeutralStatement])) {
      case ((done, pending), JavaComment(_, comment)) => (done, pending :+ S.Comment(comment))
      case ((done, pending), member) if member.isTrivia => (done, pending)
      case ((done, pending), member) => (done :+ (pending -> member), Vector.empty)
    }
    val startComments = commented.collectFirst { case (comments, member) if member eq main => comments }.getOrElse(Vector.empty)

    def lowered(member: JavaStatement[Adjusted]): JavaScriptMember = member match {
      // Instance members beside the static ones have no shared form: the class with the start is the program's module.
      case member if MoveMainMethodsToGlobalCode.isInstanceMember(member) => undeclared(Seq(S.Unsupported(member.span.relativeText(source(member)),
        "Instance members beside static ones are not supported in the program's class.", unparsable = false, Some(member.span), member.asDefinition)))
      // Overloads with as many parameters as another are among them (AdjustJavaUnsupported).
      case member: JavaUnsupportedStatement => undeclared(statement(member, scope))
      case field: JavaVariableDeclaration[Adjusted] => declared(field, moduleField(field, scope))
      case method: JavaMethodDef[Adjusted] => declared(method, Seq(moduleFunction(method, scope)))
      case other => undeclared(Seq(S.Unsupported(text(other), UnsupportedReason.ClassMember.english, unparsable = false)))
    }

    val declarations = commented.filterNot((_, member) => member eq main).map((comments, member) => lowered(member).copy(comments = comments))
    JavaScriptPart(declarations, function(main.copy(name = JavaToNeutral.startName(0), parameters = Vector.empty), NeutralFunctionKind.Function, startScope),
      startComments, trailing, mains.size, main.statements.forall(_.isTrivia), unit.statements.flatMap(declaredName).toSet)
  }

  /** A member declaring a name of the shared namespace, and what it is when an earlier script declares that name. */
  private def declared(member: JavaStatement[Adjusted], lowered: Seq[NeutralStatement]): JavaScriptMember =
    JavaScriptMember(declaredName(member), lowered, S.Unsupported(text(member), "The static member is declared in several classes with a main method.", unparsable = false))

  private def numericLiteral(e: NeutralExpression): Option[Double] = e match {
    case E.Literal(raw) => raw.toDoubleOption
    case E.Unary(NeutralOperator.Minus, arg) => numericLiteral(arg).map(-_)
    case E.Unary(NeutralOperator.Plus, arg) => numericLiteral(arg)
    case _ => None
  }

  /** Java's `%`, whose sign follows the dividend (`math.fmod`); `((a % b) + b) % b`, whose sign follows the divisor, is
    * Python's `%`, as Java's writer spells it for decimals. A remainder by zero stops the program, as Python's.
    */
  private def remainder(left: JavaExpression[Adjusted], right: JavaExpression[Adjusted], scope: Scope): NeutralExpression = {
    def unparenthesized(value: JavaExpression[Adjusted]): JavaExpression[Adjusted] = value match {
      case JavaParenthesized(_, inner) => unparenthesized(inner)
      case other => other
    }

    val divisor = expression(right, scope)
    val operands = Seq(divisionOperand(left, scope), divisionOperand(right, scope))

    // Whole numbers that may leave int's range compute without Java's overflow (JavaNumberModel); an operand of unknown
    // number type stays unsupported, as for division.
    def remainderOf(value: NeutralExpression) =
      if operands.contains(NumericWidth.Floating) then value
      else JavaNumberModel.wholeNumbers(operands).fold(value)(E.Differing(value, _))

    if operands.contains(NumericWidth.Unknown) then
      E.Unsupported("Java remainder of an operand whose number type is not known")
    else remainderOf(unparenthesized(left) match {
      case JavaBinary(_, shifted, JavaBinaryOperator.Plus, added) => unparenthesized(shifted) match {
        case JavaBinary(_, dividend, JavaBinaryOperator.Remainder, inner) if Set(text(inner), text(added)) == Set(text(right)) =>
          E.Binary(NeutralOperator.Remainder, expression(dividend, scope), divisor)
        case _ => E.Binary(NeutralOperator.Fmod, expression(left, scope), divisor)
      }
      case _ => E.Binary(NeutralOperator.Fmod, expression(left, scope), divisor)
    })
  }

  private def classDef(definition: JavaClassDef[Adjusted]): NeutralStatement = located(definition) {
    orUnsupported(classDefinition(definition))(reason => S.Unsupported(s"class ${definition.name}", reason, unparsable = false)) match {
      case value: S.Unsupported => value.copy(source = definition.span.relativeText(source(definition)), origin = Some(definition.span), definition = definition.asDefinition)
      case other => other
    }
  }

  private def classDefinition(definition: JavaClassDef[Adjusted]): NeutralStatement = {
    val source = s"class ${definition.name}"
    val members = definition.members.filterNot(member => member.isTrivia || member.isInstanceOf[JavaClassDef[Adjusted]])
    val memberReason = members.collectFirst { case JavaUnsupportedStatement(_, reason, _) => reason }
    if memberReason.nonEmpty then S.Unsupported(source, memberReason.get, unparsable = false)
    else if definition.modifiers.contains(JavaModifier.Abstract) then S.Unsupported(source, UnsupportedReason.AbstractClass.english, unparsable = false)
    else if definition.extendsTypes.nonEmpty || definition.implementsTypes.nonEmpty then S.Unsupported(source, UnsupportedReason.Inheritance.english, unparsable = false)
    else {
      val fields = members.collect { case field: JavaVariableDeclaration[Adjusted] => field }
      val methods = members.collect { case method: JavaMethodDef[Adjusted] => method }
      if members.exists(_.isInstanceOf[JavaUnparsable[Adjusted]]) then
        S.Unsupported(source, "This class contains unfinished syntax.", unparsable = true)
      else if members.size != fields.size + methods.size then S.Unsupported(source, UnsupportedReason.JavaClassBody.english, unparsable = false)
      else if methods.exists(method => Set("toString", "equals", "hashCode")(method.name)) then S.Unsupported(source, UnsupportedReason.ObjectMethods.english, unparsable = false)
      else if fields.exists(field => unsupportedType(field.javaType).nonEmpty) then
        S.Unsupported(source, fields.flatMap(field => unsupportedType(field.javaType)).head, unparsable = false)
      else if methods.exists(unsupportedSignature(_).nonEmpty) then
        S.Unsupported(source, methods.flatMap(unsupportedSignature).head, unparsable = false)
      else {
        val owner = Owner(definition.name, fields.map(field => field.name -> field).toMap,
          methods.filterNot(_.name == definition.name).map(method => (method.name, method.parameters.size) -> method.isStatic).toMap, isStatic = false)
        val parsedMethods = methods.map { method =>
          val kind = if method.returnType.isEmpty && method.name == definition.name then NeutralFunctionKind.Constructor
          else if method.isStatic then NeutralFunctionKind.StaticMethod else NeutralFunctionKind.Method
          function(method, kind, Scope(Some(owner.copy(isStatic = kind == NeutralFunctionKind.StaticMethod)), Map.empty))
            .copy(visibility = visibility(method.modifiers))
        }
        // A static field is the class's own variable; inside the class its name means `Owner.name`.
        val parsedFields = fields.map(field => S.Field(field.name, Some(parsedType(field.javaType)),
          field.value.map(expression(_, Scope(Some(owner.copy(isStatic = field.isStatic)), Map.empty))), isStatic = field.isStatic,
          visibility = visibility(field.modifiers), origin = Some(field.span)))
        S.ClassDef(definition.name, parsedFields, parsedMethods, source, visibility(definition.modifiers), Some(definition.span))
      }
    }
  }

  /** A class's or member's access modifier; without one it is package-private. */
  private def visibility(modifiers: Vector[JavaModifier]): BeVisibility =
    if modifiers.contains(JavaModifier.Public) then BeVisibility.Public
    else if modifiers.contains(JavaModifier.Protected) then BeVisibility.Protected
    else if modifiers.contains(JavaModifier.Private) then BeVisibility.Private
    else BeVisibility.Package

  /** Why a method's signature has no shared form: a parameter or result type without one. */
  private def unsupportedSignature(method: JavaMethodDef[Adjusted]): Option[String] =
    (method.parameters.map(_.javaType) ++ method.returnType).flatMap(unsupportedType).headOption

  /** A function of the module, or the method as an unsupported part when its signature has no shared form. */
  private def moduleFunction(method: JavaMethodDef[Adjusted], scope: Scope): NeutralStatement = unsupportedSignature(method).fold[NeutralStatement](
    function(method, NeutralFunctionKind.Function, scope))(reason =>
    S.Unsupported(method.span.relativeText(source(method)), reason, unparsable = false, Some(method.span), method.asDefinition))

  private def function(method: JavaMethodDef[Adjusted], kind: NeutralFunctionKind, scope: Scope): S.FunctionDef = {
    val parameters = method.parameters.map(parameter => NeutralParameter(parameter.name, Some(parsedType(parameter.javaType))))
    // Unlike Java's methods (JavaLocals.inMethod), a method of loose code also sees the locals of that code (Scope).
    val inner = scope.seeing(JavaLocals.inMethod(method)).copy(reassigned = assigned(bodyOf(method)))
    S.FunctionDef(method.name, parameters, method.returnType.map(parsedType), block(bodyOf(method), inner), kind, Some(method.span))
  }

  private def block(value: JavaBlock[Adjusted], scope: Scope): Seq[NeutralStatement] = statements(value.statements, scope)

  /** Declarations extend the scope of the statements that follow them. */
  private def statements(values: Seq[JavaStatement[Adjusted]], scope: Scope): Seq[NeutralStatement] =
    counterDeclarations(values, scope).foldLeft((Vector.empty[NeutralStatement], scope)) { case ((done, current), value) =>
      (done ++ statement(value, current), current.withLocals(JavaLocals.declares(value)))
    }._1

  /** The printer's declaration of a counter that Python keeps after the loop (`int j = 0;` right before a loop that
    * copies its counter into `j`) declares the counter's type: Java needs the value, the loop sets it first. Alike the
    * declaration with the type's default value of a variable a loop over a collection copies its items into.
    */
  private def counterDeclarations(values: Seq[JavaStatement[Adjusted]], scope: Scope): Seq[JavaStatement[Adjusted]] = values match {
    case (declaration@JavaVariableDeclaration(_, name, _, _, Some(initial), _, _, _, _)) +: (loop: JavaFor[Adjusted]) +: rest
      if E.wholeNumber(expression(initial, scope)).contains(0) && copiedInto(loop, scope.withLocal(declaration)).contains(name) =>
      declaration.copy(value = None) +: loop +: counterDeclarations(rest, scope.withLocal(declaration))
    case first +: rest => first +: counterDeclarations(rest, scope.withLocals(JavaLocals.declares(first)))
    case _ => Seq.empty
  }

  /** The variable a counting loop copies its counter into, see [[copiedCounter]]. */
  private def copiedInto(loop: JavaFor[Adjusted], scope: Scope): Option[String] = loop.init match {
    case Seq(JavaVariableDeclaration(_, counter, _, _, Some(_), _, _, _, _)) => copiedCounter(counter, loop.body, scope).map(_._1)
    case _ => None
  }

  private def statement(value: JavaStatement[Adjusted], scope: Scope): Seq[NeutralStatement] = located(value) {
    orUnsupported(statementValue(value, scope))(reason => Seq(S.Unsupported(text(value), reason, unparsable = false))).map {
      case unsupported: S.Unsupported => unsupported.copy(source = value.span.relativeText(source(value)), origin = unsupported.origin.orElse(Some(value.span)),
        definition = unsupported.definition.orElse(value.asDefinition.filter(_.typeToDefine != StructureType.Variable)))
      case loop: S.ForEach => loop.copy(origin = Some(value.span))
      case other => S.located(other, value.span)
    }
  }

  private def statementValue(value: JavaStatement[Adjusted], scope: Scope): Seq[NeutralStatement] = value match {
    case unsupported: JavaUnsupportedStatement => Seq(S.Unsupported(text(unsupported), unsupported.reason, unparsable = false))
    case JavaComment(_, comment) => Seq(S.Comment(comment))
    case _: JavaEmptyStatement[Adjusted] | _: JavaImport[Adjusted] | _: JavaPackage[Adjusted] => Nil
    case definition: JavaClassDef[Adjusted] => Seq(classDef(definition))
    case method: JavaMethodDef[Adjusted] => Seq(moduleFunction(method, scope))
    case declaration: JavaVariableDeclaration[Adjusted] if scope.hiding(declaration).nonEmpty =>
      Seq(S.Unsupported(text(declaration), scope.hiding(declaration).get, unparsable = false))
    case assignment@JavaAssignment(_, JavaName(_, name), _) if scope.unsupported.contains(name) =>
      Seq(S.Unsupported(text(assignment), scope.unsupported(name), unparsable = false))
    case declaration: JavaVariableDeclaration[Adjusted] if unsupportedType(declaration.javaType).nonEmpty =>
      Seq(S.Unsupported(text(declaration), unsupportedType(declaration.javaType).get, unparsable = false))
    case value@JavaVariableDeclaration(_, _, _, JavaType.Named("var"), _, _, _, _, _) => Seq(S.Unsupported(text(value), "Inferred var declarations have no shared type.", unparsable = false))
    case JavaVariableDeclaration(_, name, _, javaType, Some(initial), _, _, _, _) => Seq(S.Assign(name, Some(parsedType(javaType)), expression(initial, scope)))
    case JavaVariableDeclaration(_, name, _, javaType, None, _, _, _, _) => Seq(S.Declare(name, Some(parsedType(javaType))))
    case JavaAssignment(_, target, JavaNarrowed(_, JavaBinary(_, _, operator, assigned))) =>
      Seq(assign(target, compoundValue(target, operator, assigned, scope), scope))
    case JavaAssignment(_, target, assigned) => Seq(assign(target, expression(assigned, scope), scope))
    case JavaExpressionStatement(_, expressionValue) => expressionStatement(expressionValue, scope)
    case JavaIf(_, condition, thenBlock, elseBlock) =>
      Seq(S.If(expression(condition, scope), block(thenBlock, scope), elseBlock.toSeq.flatMap(block(_, scope))))
    case loop@JavaWhile(_, condition, body) => Seq(S.While(expression(condition, scope), block(body, scope), Some(loop.span)))
    case loop: JavaFor[Adjusted] => forLoop(loop, scope)
    case JavaReturn(_, returned) => Seq(S.Return(returned.map(expression(_, scope))))
    case unreadable: JavaUnparsable[Adjusted] => Seq(S.Unsupported(text(unreadable), "This Java source contains unsupported or unfinished syntax.", unparsable = true))
    case loop: JavaForEach[Adjusted] => forEach(loop, scope)
  }

  /** An expression used as a statement: increments and assignments assign, other expressions are evaluated. */
  private def expressionStatement(value: JavaExpression[Adjusted], scope: Scope): Seq[NeutralStatement] = value match {
    case JavaAssignmentExpression(_, target, JavaNarrowed(_, JavaBinary(_, _, operator, assigned))) =>
      Seq(assign(target, compoundValue(target, operator, assigned, scope), scope))
    case JavaAssignmentExpression(_, target, assigned) => Seq(assign(target, expression(assigned, scope), scope))
    case other => Seq(S.Evaluate(expression(other, scope)))
  }

  private def assign(target: JavaExpression[Adjusted], value: NeutralExpression, scope: Scope): NeutralStatement = target match {
    case JavaSubscript(_, receiver, index) => S.AssignIndex(expression(receiver, scope), expression(index, scope), value)
    case other => names(other).map(qualified(_, scope)) match {
      case Some(E.Name(name)) => S.Assign(name, None, value)
      case Some(E.Member(receiver, name)) => S.AssignMember(receiver, name, value)
      case _ => S.Unsupported(s"${text(other)} = ...", "Unsupported assignment target", unparsable = false)
    }
  }

  private def compoundValue(target: JavaExpression[Adjusted], operator: JavaBinaryOperator, value: JavaExpression[Adjusted], scope: Scope): NeutralExpression =
    operator match {
      case JavaBinaryOperator.Remainder if divisionOperand(target, scope) != NumericWidth.Floating && divisionOperand(value, scope) == NumericWidth.Floating =>
        E.Unsupported("Java integer compound remainder with a floating-point divisor", Some(value.span))
      case JavaBinaryOperator.Remainder => remainder(target, value, scope)
      case JavaBinaryOperator.Divide =>
        if divisionOperand(target, scope) != NumericWidth.Floating && divisionOperand(value, scope) == NumericWidth.Floating then
          E.Unsupported("Java integer compound division with a floating-point or unknown divisor", Some(value.span))
        else division(target, value, scope) match {
          case unsupported: E.Unsupported => unsupported.copy(origin = Some(value.span))
          case quotient => quotient
        }
      // Normalizing narrows only division and remainder ([[NormalizeJava]]); another operator is its operation.
      case other => expression(JavaBinary(value.origin, target, other, value), scope)
    }

  /** A counting `for` declares one counter, compares it with a bound (`<`, `<=`, `>`, `>=`) and changes it by a
    * whole-number literal in the direction of the bound, without the body assigning the counter or a name in the bound.
    * It becomes a fixed repetition, a counting loop or a stepped while loop ([[NeutralStatement.countingLoop]]); the
    * counter is observed only in the body, as Java scopes it to the loop. Calls are assumed not to change the bound.
    * Any other loop whose updates are assignments runs its initialisation and then a while loop that ends with the
    * updates, which [[NonCountingForToWhile]] reports.
    */
  private def forLoop(loop: JavaFor[Adjusted], scope: Scope): Seq[NeutralStatement] = {
    // Increments are assignments here (NormalizeJava).
    def isUpdate(value: JavaExpression[Adjusted]): Boolean = value.isInstanceOf[JavaAssignmentExpression[Adjusted]]

    countingLoop(loop, scope).getOrElse {
      if loop.update.forall(isUpdate) then {
        val inner = scope.withLocals(JavaLocals.inFor(loop))
        S.loopWithUpdate(statements(loop.init, scope), loop.condition.map(expression(_, inner)).getOrElse(E.Literal("True")),
          block(loop.body, inner), loop.update.flatMap(update => statement(JavaExpressionStatement(update.origin, update), inner)))
      } else Seq(S.Unsupported("for (...)", "For-loop updates must be assignments or increments", unparsable = false))
    }
  }

  /** `for (T x : c)` iterates a list or set, `for (K k : d.keySet())` a dictionary's keys. A body that starts by copying
    * the item into a declared variable is the printer's form of a loop over a variable declared before it ([[copiedCounter]]).
    */
  private def forEach(loop: JavaForEach[Adjusted], scope: Scope): Seq[NeutralStatement] = {
    val collection = loop.iterable match {
      case JavaMethodCall(_, Some(dict), "keySet", Vector(), _, _) => expression(dict, scope)
      case other => expression(other, scope)
    }
    copiedCounter(loop.variable.name, loop.body, scope) match {
      case Some((variable, rest)) => Seq(S.ForEach(variable, collection, statements(rest, scope)))
      case None => unsupportedType(loop.variable.javaType) match {
        case Some(reason) => Seq(S.Unsupported(text(loop.variable), reason, unparsable = false))
        case None => Seq(S.ForEach(loop.variable.name, collection, block(loop.body, scope.withLocals(JavaLocals.inForEach(loop)))))
      }
    }
  }

  /** A loop Java counts ([[JavaCountingLoops.header]]): its limit becomes the shared tree's exclusive stop. */
  private def countingLoop(loop: JavaFor[Adjusted], scope: Scope): Option[Seq[NeutralStatement]] = JavaCountingLoops.header(loop).map { head =>
    val bound = expression(head.limit, scope)
    val stop = head.comparison match {
      case JavaBinaryOperator.LessEqual => E.offset(bound, 1)
      case JavaBinaryOperator.GreaterEqual => E.offset(bound, -1)
      case _ => bound
    }
    val written = Some(NeutralCountingHead(head.exclusive, head.step, JavaCountingLoops.wholeNumber(head.start).contains(0)))
    copiedCounter(head.counter, loop.body, scope) match {
      // The printer's form of a loop over a variable declared before it, which keeps its last value afterwards.
      case Some((variable, rest)) =>
        S.countingLoop(variable, expression(head.start, scope), stop, head.step, statements(rest, scope), counterObserved = true, head = written)
      case None =>
        S.countingLoop(head.counter, expression(head.start, scope), stop, head.step,
          block(loop.body, scope.seeing(JavaLocals.inFor(loop))),
          counterObserved = mentions(loop.body, head.counter), typeHint = Some(parsedType(head.declaration.javaType)), head = written)
    }
  }

  /** A body that starts by copying the counter into a declared variable (`i = i2;`) and uses the counter nowhere else:
    * the variable and the rest of the body. Java cannot count with a variable declared before the loop and leave it at
    * its last value, so the printer counts with a fresh counter and copies it.
    */
  private def copiedCounter(counter: String, body: JavaBlock[Adjusted], scope: Scope): Option[(String, Seq[JavaStatement[Adjusted]])] =
    body.statements match {
      case JavaAssignment(_, JavaName(_, variable), JavaName(_, `counter`)) +: rest
        if variable != counter && !rest.exists(mentions(_, counter)) && !rest.exists(assigned(_).contains(variable)) &&
          (scope.locals.contains(variable) || (scope.owner.isEmpty && facts.globalFields.contains(variable))) =>
        Some((variable, rest))
      case _ => None
    }

  // Expressions

  private def expression(value: JavaExpression[Adjusted], scope: Scope): NeutralExpression = located(value) {
    orUnsupported(expressionValue(value, scope))(reason => E.Unsupported(text(value), reason = reason)) match {
      case unsupported: E.Unsupported => unsupported.copy(reason = if unsupported.reason.nonEmpty then unsupported.reason else unsupported.source,
        source = value.span.relativeText(source(value)), origin = unsupported.origin.orElse(Some(value.span)))
      case index: E.Index => index.copy(origin = index.origin.orElse(Some(value.span)))
      case other => other
    }
  }

  private def divisionOperand(value: JavaExpression[Adjusted], scope: Scope): NumericWidth = widths.of(value, scope.locals, scope.owner.map(_.name))

  private def division(left: JavaExpression[Adjusted], right: JavaExpression[Adjusted], scope: Scope): NeutralExpression = {
    // Binding reads a whole number written as a decimal for Java's sake as that whole number (JavaWholeDivision).
    val dividend = expression(left, scope)
    val divisor = expression(right, scope)
    val quotient = E.Binary(NeutralOperator.Divide, dividend, divisor)

    // An operand's constant value: a literal or a local initialized with one and never reassigned.
    def known(operand: NeutralExpression, written: JavaExpression[Adjusted]): Option[Double] = numericLiteral(operand).orElse(written match {
      case JavaName(_, name) if !scope.reassigned(name) => scope.locals.get(name).flatMap(_.value).collect {
        case JavaLiteral(_, JavaLiteralKind.Integer, raw) => raw.toDouble
      }
      case _ => None
    })

    (divisionOperand(left, scope), divisionOperand(right, scope)) match {
      // A division by zero stops the program, as Python's (Java's decimal one gives an infinity).
      case (NumericWidth.Floating, _) | (_, NumericWidth.Floating) => quotient
      // Truncating the true quotient is Java's quotient unless it overflows, which for ints only Integer.MIN_VALUE / -1
      // does: a constant divisor other than -1 or a constant dividend other than Integer.MIN_VALUE rules it out; otherwise
      // it computes as Python's, a difference reported (JavaNumberModel). A whole division by zero stops the program in
      // every language.
      case (NumericWidth.Int32, NumericWidth.Int32) =>
        val truncated = E.Call(Seq("int"), Seq(quotient))
        if known(divisor, right).exists(value => value != 0 && value != -1) || known(dividend, left).exists(_ != Int.MinValue.toDouble) then truncated
        else E.Differing(truncated, JavaNumberModel.intQuotientOverflow)
      case (NumericWidth.Unknown, _) | (_, NumericWidth.Unknown) =>
        // An operand the source does not show to be a whole number may be a decimal, whose quotient Java does not truncate.
        E.Unsupported("Java division of an operand whose number type is not known")
      case operands =>
        val truncated = E.Call(Seq("int"), Seq(quotient))
        JavaNumberModel.wholeNumbers(Seq(operands._1, operands._2)).fold(truncated)(E.Differing(truncated, _))
    }
  }

  /** The shared symbol of a Java operator (`&&` is `and`), if it has a shared meaning. */
  private def shared(symbol: String): Option[NeutralOperator] = NeutralOperator.bySymbol(OperatorIntrinsics.javaOperators.getOrElse(symbol, symbol))

  /** The type name of a cast, as the shared built-ins name it: every whole number is an `int`, every fraction a `double`. */
  private def castName(javaType: JavaType): String =
    if JavaNumericWidths.isIntegral(javaType) then "int" else if JavaNumericWidths.isFractional(javaType) then "double" else javaType.spelling

  /** The arguments of a new collection, a collection it copies read as the shared tree reads it (`List.of(1, 2)` is a
    * list literal, `Map.of("a", 1)` a dictionary).
    */
  private def copiedCollection(arguments: Seq[JavaExpression[Adjusted]], scope: Scope): Seq[NeutralExpression] =
    arguments.map(expression(_, scope)).map {
      case value@E.Call(path, items) => IntrinsicSpellings.meaning(AppLanguage.Java, path, items, facts.classes.toSet).getOrElse(value)
      case other => other
    }

  private val dictionaryViews = Set("keySet", "values")

  private def expressionValue(value: JavaExpression[Adjusted], scope: Scope): NeutralExpression = value match {
    case unsupported: JavaUnsupportedExpression => E.Unsupported(text(unsupported), reason = unsupported.reason)
    // Normalizing narrows only the value of a compound assignment, which the assignment lowers ([[compoundValue]]).
    case JavaNarrowed(_, JavaBinary(_, left, operator, right)) => compoundValue(left, operator, right, scope)
    case JavaNarrowed(_, narrowed) => expression(narrowed, scope)
    case JavaLiteral(_, JavaLiteralKind.Null, _) => E.NoneValue
    case JavaLiteral(_, JavaLiteralKind.Boolean, raw) => E.Literal(raw.capitalize)
    case JavaLiteral(_, _, raw) => E.Literal(raw)
    case JavaSubscript(_, receiver, index) => E.Index(expression(receiver, scope), expression(index, scope))
    case JavaArrayCreation(_, JavaType.Text, _, None) => E.Unsupported("new String[]", reason = "String arrays need explicit initial items.")
    // Arrays are lists: `new int[n]` holds n items of the type's default, as Java initializes them.
    // Arrays of arrays (nested initializers, several dimensions) have no shared form yet.
    case JavaArrayCreation(_, elementType, Vector(length), None) if !elementType.isInstanceOf[JavaType.ArrayOf] =>
      val element = parsedType(elementType)
      E.ListFilled(expression(length, scope), E.Literal(JavaTypeLowering.defaultItem(element)), Some(element))
    case JavaArrayCreation(_, JavaType.ArrayOf(element), Vector(), Some(JavaArrayInitializer(_, values)))
      if !element.isInstanceOf[JavaType.ArrayOf] && !values.exists(_.isInstanceOf[JavaArrayInitializer[Adjusted]]) =>
      E.ListOf(values.map(expression(_, scope)), Some(parsedType(element)))
    // `{a, b}` initializes a declared array; the declaration gives the item type.
    case JavaArrayInitializer(_, values) if !values.exists(_.isInstanceOf[JavaArrayInitializer[Adjusted]]) => E.ListOf(values.map(expression(_, scope)))
    case JavaNew(_, JavaType.Named("StringBuilder" | "StringBuffer"), _, _) => E.Unsupported("StringBuilder", reason = "Mutable text builders have no shared form.")
    case JavaNew(span, JavaType.Named("ArrayList" | "java.util.ArrayList"), arguments, _) =>
      expressionValue(JavaNew(span, JavaType.ListOf("ArrayList", None), arguments), scope)
    case JavaNew(_, JavaType.ListOf(_, elementType), arguments, _) =>
      val element = elementType.map(parsedType)
      copiedCollection(arguments, scope) match {
        // The capacity of a new list does not change its items.
        case Seq() | Seq(E.Literal(_)) => E.ListOf(Nil, element)
        case Seq(list: E.ListOf) => list.copy(element = element.orElse(list.element))
        case Seq(list: E.ListFilled) => list.copy(element = element.orElse(list.element))
        // A dictionary's keys or values as a new list: `new ArrayList<>(d.keySet())`.
        case Seq(view@E.Call(path, Seq())) if path.size > 1 && dictionaryViews(path.last) => view
        case Seq(view@E.MethodCall(_, name, Seq())) if dictionaryViews(name) => view
        // A computed collection's items as a new list.
        case Seq(collection) => E.CollectionOperation(NeutralCollectionOperation.ToList, collection, Nil)
        case _ => E.Unsupported("new ArrayList<>(...)")
      }
    case JavaNew(span, JavaType.Named("HashSet" | "java.util.HashSet" | "LinkedHashSet" | "java.util.LinkedHashSet"), arguments, _) =>
      expressionValue(JavaNew(span, JavaType.SetOf("HashSet", None), arguments), scope)
    case JavaNew(_, JavaType.SetOf(_, elementType), arguments, _) =>
      val element = elementType.map(parsedType)
      copiedCollection(arguments, scope) match {
        case Seq() | Seq(E.Literal(_)) => E.SetOf(Nil, element)
        // `new HashSet<>(List.of(a, b))` is the set of those items (duplicates allowed, unlike `Set.of`).
        case Seq(E.ListOf(items, listElement)) => E.SetOf(items, element.orElse(listElement))
        case Seq(set: E.SetOf) => set.copy(element = element.orElse(set.element))
        case Seq(collection) => E.CollectionOperation(NeutralCollectionOperation.ToSet, collection, Nil)
        case _ => E.Unsupported("new HashSet<>(...)")
      }
    case JavaNew(span, JavaType.Named("HashMap" | "java.util.HashMap" | "LinkedHashMap" | "java.util.LinkedHashMap"), arguments, _) =>
      expressionValue(JavaNew(span, JavaType.MapOf("HashMap", None), arguments), scope)
    case JavaNew(_, JavaType.MapOf(_, javaTypes), arguments, _) =>
      val types = javaTypes.map((key, value) => (parsedType(key), parsedType(value)))
      copiedCollection(arguments, scope) match {
        case Seq() | Seq(E.Literal(_)) => E.DictOf(Nil, types)
        case Seq(dict: E.DictOf) => dict.copy(types = types.orElse(dict.types))
        case Seq(map) => E.CollectionOperation(NeutralCollectionOperation.ToDict, map, Nil)
        case _ => E.Unsupported("new HashMap<>(...)")
      }
    case JavaName(_, name) if scope.unsupported.contains(name) => E.Unsupported(name, reason = scope.unsupported(name))
    case _: JavaName[Adjusted] | _: JavaThis[Adjusted] => qualified(names(value).get, scope)
    case JavaParenthesized(_, inner) => expression(inner, scope)
    case JavaCast(_, JavaType.Primitive.Int, JavaMethodCall(_, Some(receiver), "pow", arguments, _, _))
      if names(receiver).exists(path => Set("Math", "java.lang.Math")(path.mkString("."))) && !facts.isClass("Math") && arguments.size == 2 =>
      E.Call(Seq("int"), Seq(E.Binary(NeutralOperator.Power, expression(arguments.head, scope), expression(arguments(1), scope))))
    case JavaCast(_, javaType, operand) =>
      ConversionIntrinsics.javaCast(castName(javaType)).fold[NeutralExpression](E.Unsupported(s"(${javaType.spelling}) ..."))(
        builtin => E.Call(Seq(builtin), Seq(expression(operand, scope))))
    case JavaUnary(_, operator, operand) => shared(operator.symbol).fold(
      E.Unsupported(text(value), reason = s"The operator ${operator.symbol} is not supported."))(E.Unary(_, expression(operand, scope)))
    case JavaBinary(_, left, JavaBinaryOperator.Divide, right) => division(left, right, scope)
    case JavaBinary(_, left, JavaBinaryOperator.Remainder, right) => remainder(left, right, scope)
    case JavaBinary(_, _, JavaBinaryOperator.UnsignedShiftRight, _) =>
      E.Unsupported("... >>> ...", reason = "The unsigned right shift >>> is not supported.")
    case JavaBinary(_, left, operator, right) => shared(operator.symbol).fold(
      E.Unsupported(text(value), reason = s"The operator ${operator.symbol} is not supported."))(E.Binary(_, expression(left, scope), expression(right, scope)))
    case JavaMethodCall(_, None, name, arguments, _, _) => call(Seq(name), arguments.map(expression(_, scope)), scope)
    case JavaMethodCall(_, Some(receiver), name, arguments, _, _) =>
      names(receiver) match {
        // A method of a static field's value, e.g. `items.add(3)` on a list field of the class.
        case Some(Seq(field)) if !scope.locals.contains(field) && scope.owner.exists(_.fields.get(field).exists(_.isStatic)) =>
          E.MethodCall(expression(receiver, scope), name, arguments.map(expression(_, scope)))
        case Some(path) => call(path :+ name, arguments.map(expression(_, scope)), scope)
        case None => E.MethodCall(expression(receiver, scope), name, arguments.map(expression(_, scope)))
      }
    // A global variable read through its former class where a local of its name hides it (see MoveMainMethodsToGlobalCode).
    case JavaFieldAccess(_, JavaName(_, owner), name) if facts.globalFields.contains(name) && !facts.isClass(owner) &&
      !scope.locals.contains(owner) && (scope.locals.contains(name) || scope.unsupported.contains(name)) =>
      E.Unsupported(s"$owner.$name", reason = s"The local variable $name hides a module field with the same name.")
    case JavaFieldAccess(_, receiver, name) => E.Member(expression(receiver, scope), name)
    case JavaNew(_, javaType, arguments, _) => E.Construct(javaType.spelling, arguments.map(expression(_, scope)))
    case JavaArrayCreation(_, elementType, _, _) => E.Unsupported(s"new ${elementType.spelling}[...]")
    case _: JavaArrayInitializer[Adjusted] => E.Unsupported("{...}")
    // An assignment used as a value; a loop's update is read by the loop.
    case other: JavaAssignmentExpression[Adjusted] => E.Unsupported(text(other))
  }

  private def names(value: JavaExpression[Adjusted]): Option[Seq[String]] = JavaNumericWidths.path(value)


  /** Resolves implicit `this` and `this.` prefixes of a dotted path. */
  private def qualified(path: Seq[String], scope: Scope): NeutralExpression =
    path match {
      case Seq("this") => E.Self
      case Seq(only) if !scope.locals.contains(only) && scope.owner.exists(_.fields.get(only).exists(_.isStatic)) =>
        E.Member(E.Name(scope.owner.get.name), only)
      case Seq(only) if !scope.locals.contains(only) && scope.owner.exists(owner => owner.fields.contains(only) && !owner.isStatic) => E.Member(E.Self, only)
      case Seq(only) => E.Name(only)
      case head +: rest => rest.foldLeft[NeutralExpression](if head == "this" then E.Self else E.Name(head))(E.Member(_, _))
    }

  private def call(rawPath: Seq[String], arguments: Seq[NeutralExpression], scope: Scope): NeutralExpression = {
    val path = rawPath.mkString(".").stripPrefix("java.lang.").split('.').toSeq
    (path, arguments) match {
      case (qualifiedPath, _) if IntrinsicSpellings.unsupportedCall(AppLanguage.Java, qualifiedPath).nonEmpty =>
        E.Unsupported(qualifiedPath.mkString("."), reason = IntrinsicSpellings.unsupportedCall(AppLanguage.Java, qualifiedPath).get)
      // Built-in and library spellings stay calls; ReadIntrinsicCalls gives them their shared meaning.
      case (qualifiedPath, _) if IntrinsicSpellings.of(AppLanguage.Java, qualifiedPath).nonEmpty =>
        if IntrinsicSpellings.meaning(AppLanguage.Java, qualifiedPath, arguments, Set.empty).nonEmpty then E.Call(qualifiedPath, arguments)
        else E.Unsupported(qualifiedPath.mkString("."), reason = "These arguments have no shared form.")
      // Other java.lang.Math methods have no shared built-in; a plain call would print as an unimported `math.…`.
      case (Seq("Math", name), _) => E.Unsupported(s"Math.$name(...)")
      case (Seq(name), _) if !scope.locals.contains(name) && scope.owner.exists(_.isStaticMethod(name, arguments.size).nonEmpty) =>
        val owner = scope.owner.get
        if owner.isStaticMethod(name, arguments.size).get then E.Call(Seq(owner.name, name), arguments)
        else if owner.isStatic then E.Unsupported(name, reason = s"Instance method '$name' needs an object.")
        else E.MethodCall(E.Self, name, arguments)
      case _ => E.Call(path, arguments)
    }
  }


}
