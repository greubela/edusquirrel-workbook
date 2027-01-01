package it.evadid.vm.conversion.binding

import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.vm.conversion.ClassHierarchy
import it.evadid.vm.conversion.intrinsics.{CoreLibrary, SharedOperations}
import it.evadid.vm.types.BeDataType.AnyType

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeFunctionKind, BeFunctionSignature, BeReference, BeVisibility}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.modules.{ErrorFunctionality, SystemFunctionality}
import it.evadid.vm.conversion.layer.{BehaviorDifference, Lineage, PatternInfo, SourceIdentity}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{AssigningNotPossible, AssigningPossibleWithImplicitCast, AssigningPossibleWithSameType, BeDataType}
import it.evadid.vm.code.errors.BeSourcePlaceholder

private[conversion] object SymbolTable {
  sealed trait KnownStructure {
    def name: String
  }

  object KnownStructure {
    final case class Variable(name: String, variable: BeDefineVariable) extends KnownStructure

    final case class Function(name: String, function: BeFunctionSignature) extends KnownStructure

    final case class Operator(name: String, function: BeFunctionSignature) extends KnownStructure

    final case class Class(name: String, clazz: BeDefineClass) extends KnownStructure
  }

  val defaultKnownStructures: Seq[KnownStructure] =
    CoreLibrary.operatorDefinitionsWithSymbols.map { case (symbol, function) =>
      KnownStructure.Operator(symbol, function)
    } ++ CoreLibrary.builtinFunctionDefinitions.map { case (name, function) =>
      KnownStructure.Function(name, function)
    } ++ ErrorFunctionality.classes.map(owner => KnownStructure.Class(owner.name.universalInterpretation(), owner))

  /** The predefined names of a program depending on `dependencies`: the built-ins and its libraries' functions
    * ([[KnownDependencies.provides]]).
    */
  def knownStructures(dependencies: Set[BeDependency]): Seq[KnownStructure] = defaultKnownStructures.filter {
    case KnownStructure.Function(_, function) => KnownDependencies.provides(dependencies, function)
    case KnownStructure.Operator(_, function) => KnownDependencies.provides(dependencies, function)
    case _ => true
  }

  /** @param functions by name, the one known last
    * @param overloads functions by name and number of parameters, which tells a program's overloads apart
    */
  final case class CurrentlyKnownStructures(
      variables: Map[String, BeDefineVariable],
      functions: Map[String, BeFunctionSignature],
      operators: Map[(String, Int), List[BeFunctionSignature]],
      classes: Map[String, BeDefineClass],
      overloads: Map[(String, Int), BeFunctionSignature] = Map.empty
  ) {
    def addVariable(name: String, variable: BeDefineVariable): CurrentlyKnownStructures =
      copy(variables = variables.updated(name, variable))

    def addFunction(name: String, function: BeFunctionSignature): CurrentlyKnownStructures =
      copy(functions = functions.updated(name, function), overloads = overloads.updated(name -> function.inputs.size, function))

    def addOperator(name: String, function: BeFunctionSignature): CurrentlyKnownStructures = {
      val key = name -> function.inputs.length
      val existing = operators.getOrElse(key, List.empty)
      val updatedList =
        if (existing.exists(_ eq function)) existing.map(cur => if (cur eq function) function else cur)
        else existing :+ function
      copy(
        functions = functions.updated(name, function),
        operators = operators.updated(key, updatedList)
      )
    }

    def removeOperator(key: (String, Int), function: BeFunctionSignature): CurrentlyKnownStructures =
      copy(operators = operators.updatedWith(key)(_.map(_.filterNot(_ eq function))))

    def addClass(name: String, clazz: BeDefineClass): CurrentlyKnownStructures =
      copy(classes = classes.updated(name, clazz))

    def +(structure: KnownStructure): CurrentlyKnownStructures = structure match {
      case KnownStructure.Variable(name, variable) => addVariable(name, variable)
      case KnownStructure.Function(name, function) => addFunction(name, function)
      case KnownStructure.Operator(name, function) => addOperator(name, function)
      case KnownStructure.Class(name, clazz) => addClass(name, clazz)
    }
  }

  object CurrentlyKnownStructures {
    val empty: CurrentlyKnownStructures =
      CurrentlyKnownStructures(Map.empty, Map.empty, Map.empty[(String, Int), List[BeFunctionSignature]], Map.empty)

    def fromKnown(structures: Seq[KnownStructure]): CurrentlyKnownStructures =
      structures.foldLeft(empty)(_ + _)
  }

  /** What is known while a parsed program is bound to definitions. A context is an immutable value: each operation
    * that learns something returns the extended context together with its result, and the builder passes it on.
    *
    * @param structures            definitions that names, operators and class types resolve against
    * @param scopes                variable scopes, innermost first; the last one is the module scope
    * @param functionsByName       call-resolution cache: known functions, declared signatures and the definitions
    *                              made for unknown names
    * @param declaredCallableNames functions and classes declared in the source; they shadow known names
    * @param definedVariables      every variable defined so far, in order, including those of closed scopes
    * @param definedFunctions      every registered function and operator, in order
    * @param definedClasses        every class, replaced in place when it is registered again
    * @param currentClass          the class whose code is read, which may use its private members
    * @param hasInstance           whether that code runs on an object of the class (`self`/`this`), as static code does not
    * @param dependencies          the libraries the program depends on, which its library calls bind to; a call of
    *                              another library binds like undefined code ([[ParsedSources.missingLibraries]])
    * @param sources               where built definitions and placeholders came from in the source
    * @param overloaded            declared functions of one name and several numbers of parameters: a call binds to the
    *                              one of its number of arguments ([[resolveFunction]])
    * @param result                the type the function whose body is read returns, if any
    */
  final case class ParseContext(
      structures: CurrentlyKnownStructures,
      scopes: List[Map[String, BeDefineVariable]],
      functionsByName: Map[String, BeFunctionSignature],
      declaredCallableNames: Set[String],
      definedVariables: List[BeDefineVariable],
      definedFunctions: List[BeFunctionSignature],
      definedClasses: List[BeDefineClass],
      currentClass: Option[BeDefineClass],
      hasInstance: Boolean,
      dependencies: Set[BeDependency],
      sources: ParsedSources,
      readsSnap: Boolean = false,
      overloaded: Set[String] = Set.empty,
      result: Option[BeDataType] = None) {

    /** A fresh context on what this one knows so far, with the same declared names, dependencies and recorded
      * sources, e.g. for a class or method body.
      */
    def child(currentClass: Option[BeDefineClass] = None, hasInstance: Boolean = false): ParseContext =
      ParseContext.initial(structures, dependencies, declaredCallableNames, currentClass, hasInstance, sources, readsSnap).copy(overloaded = overloaded)

    /** The class of `self`/`this` where the read code has one. */
    def instanceClass: Option[BeDefineClass] = currentClass.filter(_ => hasInstance)

    /** Whether the read code may use a member of `visibility` the class `owner` declares ([[Lineage.mayUse]]). */
    def mayUse(visibility: BeVisibility, owner: BeReference.OfClass): Boolean =
      Lineage.mayUse(visibility, owner, currentClass.map(_.reference))

    def withSources(update: ParsedSources => ParsedSources): ParseContext = copy(sources = update(sources))

    // Variables

    def pushScope: ParseContext = copy(scopes = Map.empty :: scopes)

    def popScope: ParseContext = copy(scopes = scopes.tail)

    def lookupVariable(name: String): Option[BeDefineVariable] = scopes.collectFirst { case scope if scope.contains(name) => scope(name) }

    /** The visible variable `name`, defined in the innermost scope if there is none. */
    def assignVariable(name: String, dataType: BeDataType): (BeDefineVariable, ParseContext) =
      lookupVariable(name).map(_ -> this).getOrElse(defineVariable(name, dataType))

    /** The variable `name` of the innermost scope, defined there if it has none: a loop counter is local to its
      * function, as in Python, unless the function declares it `global` (which makes it the module variable).
      */
    def localVariable(name: String, dataType: BeDataType): (BeDefineVariable, ParseContext) =
      scopes.head.get(name).map(_ -> this).getOrElse(defineVariable(name, dataType))

    /** A new variable `name` in the innermost scope, hiding outer ones. */
    def defineVariable(name: String, dataType: BeDataType): (BeDefineVariable, ParseContext) = {
      val variable = newVariable(name, dataType)
      (variable, copy(scopes = scopes.head.updated(name, variable) :: scopes.tail).registerVariable(name, variable))
    }

    /** The module-level variable `name`, defined there if no module code has assigned it yet. */
    def moduleVariable(name: String, dataType: BeDataType): (BeDefineVariable, ParseContext) =
      scopes.last.get(name).map(_ -> this).getOrElse {
        val variable = newVariable(name, dataType)
        (variable, copy(scopes = scopes.init :+ scopes.last.updated(name, variable)).registerVariable(name, variable))
      }

    /** The module variable `name` (see [[moduleVariable]]), which this scope then uses for `name`, its loops included. */
    def globalVariable(name: String): (BeDefineVariable, ParseContext) = {
      val (variable, next) = moduleVariable(name, AnyType)
      (variable, next.copy(scopes = next.scopes.head.updated(name, variable) :: next.scopes.tail))
    }

    /** The variable of a handler's error, visible in the handler only ([[withoutHandled]]). None where the innermost scope
      * has a variable of that name: Python would end that one with the handler.
      */
    def handledVariable(name: String, dataType: BeDataType): Option[(BeDefineVariable, ParseContext)] =
      Option.unless(scopes.head.contains(name))(defineVariable(name, dataType))

    def withoutHandled(name: String): ParseContext = copy(scopes = (scopes.head - name) :: scopes.tail)

    def registerVariable(name: String, variable: BeDefineVariable): ParseContext =
      copy(definedVariables = withAdded(definedVariables, variable), structures = structures.addVariable(name, variable))

    /** A variable named as written; read from Snap, it keeps its Snap spelling (`my var`). */
    private def newVariable(name: String, dataType: BeDataType) = {
      val entity = BeEntityName.fromCodeString(name)
      BeDefineVariable(if readsSnap then entity.readFromSnap(name) else entity, dataType)
    }

    // Functions

    /** Binds a function's signature before its body is read, so recursive calls know its parameters and
      * result; [[registerFunction]] then replaces it with the built definition.
      */
    def declareFunction(name: String, signature: BeFunctionSignature): ParseContext =
      copy(functionsByName = functionsByName.updated(name, signature), structures = structures.addFunction(name, signature))

    def registerFunction(name: String, function: BeFunctionSignature, isOperator: Boolean = false): ParseContext =
      copy(functionsByName = functionsByName.updated(name, function), definedFunctions = withAdded(definedFunctions, function),
        structures = if isOperator then structures.addOperator(name, function) else structures.addFunction(name, function))

    /** Reserve declarations before reading their bodies or any calls in the block, with the names it overloads. */
    def reserveCallableNames(names: Set[String], overloads: Set[String] = Set.empty): ParseContext = {
      val added = names -- declaredCallableNames
      copy(declaredCallableNames = declaredCallableNames ++ added, functionsByName = functionsByName -- added, overloaded = overloaded ++ overloads)
    }

    private def hasSourceBinding(name: String): Boolean = {
      val owner = name.takeWhile(_ != '.')
      declaredCallableNames.contains(owner) || lookupVariable(owner).nonEmpty || structures.classes.contains(owner)
    }

    /** The definition a call of `name` binds to: a cached one, or one made for a turtle command, console output
      * ([[newFunction]]), or else an unknown function with `arity` untyped parameters.
      * A callable parameter/local shadows a cached builtin or turtle alias in this scope and is not cached.
      * An [[overloaded]] name binds to its overload of `arity` parameters, declared so far or later.
      */
    def resolveFunction(name: String, arity: Int): (BeFunctionSignature, ParseContext) = {
      val (resolved, next) =
        if lookupVariable(name.takeWhile(_ != '.')).nonEmpty then (newFunction(name, arity), this)
        else if overloaded(name) then (structures.overloads.getOrElse(name -> arity, newFunction(name, arity)), this)
        else functionsByName.get(name).map(_ -> this).getOrElse {
          val function = newFunction(name, arity)
          val missing = Option.unless(hasSourceBinding(name))(missingLibrary(name)).flatten
          // Neither the source nor a library (one it depends on or not) defines the name: the call stays as written.
          val undefined = !hasSourceBinding(name) && missing.isEmpty && libraryNamed(name).isEmpty
          (function, copy(functionsByName = functionsByName.updated(name, function)).withSources(sources =>
            if undefined then sources.undefined(name) else missing.fold(sources)(sources.missing)))
        }
      // print/println accepts zero or several arguments; one call must not fix later calls' arity.
      resolved.intrinsic match {
        case Some(value) if SystemFunctionality.intrinsics(value) => (SystemFunctionality.function(value, arity), next)
        case _ => (resolved, next)
      }
    }

    /** A function for a call of `name` that no cached definition answers: the shared function of an intrinsic theme the
      * binder reads by name ([[SharedOperations.named]]) unless the source binds `name` itself; one of a library the
      * program does not depend on stays the written, undefined name.
      */
    private def newFunction(name: String, arity: Int): BeFunctionSignature = {
      val named = Option.unless(hasSourceBinding(name))(libraryNamed(name)).flatten
      named.flatMap(_.definition).map { method =>
        // Preserve the class signature while binding only the arguments supplied by this call.
        if arity < method.inputs.size then method.copy(inputs = method.inputs.take(arity)) else method
      }.getOrElse(BeFunctionSignature.function(named.fold(BeEntityName.fromCodeString(name))(_.name), positionalParameters(0, arity), None,
        named.flatMap(_.intrinsic)))
    }

    /** The intrinsic a call of `name` binds to by name, from a library the program depends on. */
    private def libraryNamed(name: String) = SharedOperations.named(name).filter(_.intrinsic.forall(KnownDependencies.provides(dependencies, _)))

    /** The library a call of `name` would bind to if the program depended on it, when it does not. */
    private def missingLibrary(name: String): Option[BeDependency] = {
      val intrinsics = SharedOperations.named(name).flatMap(_.intrinsic) ++ ParseContext.libraryFunctions.get(name).flatMap(_.intrinsic)
      intrinsics.find(!KnownDependencies.provides(dependencies, _)).flatMap(KnownDependencies.libraryOf)
    }

    /** `function`, widened with untyped parameters when a call passes more than `arity` arguments. A widened
      * operator moves from its old arity to the new one.
      */
    def ensureFunctionArity(name: String, function: BeFunctionSignature, arity: Int): (BeFunctionSignature, ParseContext) =
      if arity <= function.inputs.length then (function, this)
      else {
        val updated = function.copy(inputs = function.inputs ++ positionalParameters(function.inputs.length, arity))
        val previousKey = name -> function.inputs.length
        val isOperator = structures.operators.get(previousKey).exists(_.exists(_ eq function))
        (updated, copy(
          functionsByName = functionsByName.updated(name, updated),
          definedFunctions = definedFunctions.map(existing => if existing eq function then updated else existing),
          structures = if isOperator then structures.removeOperator(previousKey, function).addOperator(name, updated)
          else structures.addFunction(name, updated)))
      }

    private def positionalParameters(from: Int, until: Int): List[BeDefineVariable] =
      (from until until).map(index => newVariable(s"arg$index", AnyType)).toList

    // Operators

    /** The operator overload whose parameters fit the arguments best; an untyped operator is made for unknown ones. */
    def resolveOperator(symbol: String, arity: Int, arguments: List[BeExpression]): (BeFunctionSignature, ParseContext) =
      structures.operators.get(symbol -> arity).filter(_.nonEmpty) match {
        case Some(candidates) => (CoreLibrary.specializedOperator(symbol, bestCandidate(candidates, arguments), arguments), this)
        case None =>
          val parameters = (0 until arity).map {
            case 0 => "left"
            case 1 => "right"
            case other => s"arg$other"
          }.map(newVariable(_, AnyType)).toList
          val function = BeFunctionSignature(BeFunctionKind.Operator(BeEntityName.fromLiteral(symbol), 1), parameters, Some(newVariable("result", AnyType)))
          (function, registerFunction(symbol, function, isOperator = true))
      }

    /** The overload whose parameters fit the arguments best: an exact type costs 0, a conversion 1, and an `Any`
      * parameter taking a value of a known type 2, so `int + int` is numeric addition rather than `str + Any`.
      */
    private def bestCandidate(candidates: List[BeFunctionSignature], arguments: List[BeExpression]): BeFunctionSignature = {
      val scored = candidates.zipWithIndex.flatMap { case (candidate, index) =>
        val assignmentResults = candidate.inputs.zip(arguments).map { case (param, argument) =>
          val argumentType = argument.staticInformationExpression.staticType
          (param.variableType == AnyType && argumentType != AnyType, param.variableType.canTakeValuesFrom(argumentType))
        }
        Option.when(!assignmentResults.exists(_._2.isInstanceOf[AssigningNotPossible])) {
          val score = assignmentResults.map {
            case (true, _) => 2
            case (_, _: AssigningPossibleWithSameType) => 0
            case (_, _: AssigningPossibleWithImplicitCast) => 1
            case _ => 2
          }.sum
          (candidate, score, index)
        }
      }
      scored.sortBy { case (_, score, index) => (score, index) }.headOption.map(_._1).getOrElse(candidates.head)
    }

    // Classes

    def registerClass(name: String, clazz: BeDefineClass): ParseContext = {
      val existing = definedClasses.indexWhere(_.name.universalInterpretation() == clazz.name.universalInterpretation())
      copy(definedClasses = if existing < 0 then definedClasses :+ clazz else definedClasses.updated(existing, clazz),
        structures = structures.addClass(name, clazz))
    }

    /** The class `name` names: spelled so, or spelled in another naming style (`draw_square` for `DrawSquare`) unless the
      * source declares a function of exactly that name (`main` beside a class `Main`).
      */
    def lookupClass(name: String): Option[BeDefineClass] =
      structures.classes.get(name).orElse(Option.unless(declaredCallableNames(name))(
        structures.classes.values.find(_.name.universalInterpretation() == BeEntityName.fromCodeString(name).universalInterpretation())).flatten)

    /** The known classes as they inherit from each other. */
    def hierarchy: ClassHierarchy = ClassHierarchy(owner => classForType(BeDataType.ClassType(owner.name)))

    def classForType(dataType: BeDataType): Option[BeDefineClass] = dataType match {
      case BeDataType.ClassType(name) => structures.classes.values.find(_.name.universalInterpretation() == name.universalInterpretation())
      case _ => None
    }

    /** `items` with `item` appended unless that very instance is already present. */
    private def withAdded[T <: AnyRef](items: List[T], item: T): List[T] = if items.exists(_ eq item) then items else items :+ item
  }

  object ParseContext {
    /** The built-in functions of libraries, by name ([[KnownDependencies.libraryOf]]): what a program calls without them. */
    private val libraryFunctions: Map[String, BeFunctionSignature] = defaultKnownStructures.collect {
      case KnownStructure.Function(name, function) if function.intrinsic.exists(KnownDependencies.libraryOf(_).nonEmpty) => name -> function
    }.toMap

    /** A context that knows `known`; known operators also answer calls by their symbol. */
    def initial(known: CurrentlyKnownStructures, dependencies: Set[BeDependency], declaredNames: Set[String] = Set.empty,
        currentClass: Option[BeDefineClass] = None, hasInstance: Boolean = false, sources: ParsedSources = ParsedSources.empty, readsSnap: Boolean = false): ParseContext = {
      val operators = known.operators.toList.flatMap { case ((symbol, _), functions) => functions.map(symbol -> _) }
      val functions = operators.map(_._2) ++ known.functions.values
      ParseContext(
        structures = known,
        scopes = List(known.variables),
        functionsByName = operators.foldLeft(known.functions) { case (cache, (symbol, function)) =>
          if cache.contains(symbol) then cache else cache.updated(symbol, function)
        },
        declaredCallableNames = declaredNames,
        definedVariables = known.variables.values.toList,
        definedFunctions = functions.foldLeft(List.empty[BeFunctionSignature])((defined, function) =>
          if defined.exists(_ eq function) then defined else defined :+ function),
        definedClasses = known.classes.values.toList,
        currentClass = currentClass,
        hasInstance = hasInstance,
        dependencies = dependencies,
        sources = sources,
        readsSnap = readsSnap)
    }
  }

  /** What binding recorded about the source: where built definitions and parts came from (functions by the span
    * of their declaration; placeholders, unsupported or unreadable code, and each statement and field value read from a
    * text, by identity, for located diagnostics and notes), and the libraries the program calls without depending on them
    * (their calls are part of its unknown dependency), the functions it calls that neither it nor a library defines, and
    * the patterns binding applied, at the statements they changed (`pending` until that statement is built; those never
    * located stay there), and the behavior differences it found, likewise at their statements (`pendingDifferences`).
    */
  final case class ParsedSources(functions: Map[CodeLocation, BeDefineFunction], origins: Map[SourceIdentity[BeExpression], CodeLocation],
      missingLibraries: Set[BeDependency] = Set.empty, undefinedFunctions: Vector[String] = Vector.empty,
      applied: Vector[(PatternInfo, CodeLocation)] = Vector.empty, pending: Vector[PatternInfo] = Vector.empty,
      differences: Vector[(BehaviorDifference, CodeLocation)] = Vector.empty, pendingDifferences: Vector[BehaviorDifference] = Vector.empty) {
    def function(origin: CodeLocation, function: BeDefineFunction): ParsedSources = copy(functions = functions.updated(origin, function))

    def origin(value: BeExpression, origin: CodeLocation): ParsedSources = copy(origins = origins.updated(SourceIdentity(value), origin))

    /** `value` built from the statement at `origin`, and the placeholders in it, each unless it has an origin of its own: a
      * message always has a place.
      */
    def statement(value: BeExpression, origin: CodeLocation): ParsedSources = {
      val located = copy(applied = applied ++ pending.map(_ -> origin), pending = Vector.empty,
        differences = differences ++ pendingDifferences.map(_ -> origin), pendingDifferences = Vector.empty)
      val placeholders = value.subtree.filter(_.isInstanceOf[BeSourcePlaceholder])
      (value +: placeholders).filterNot(part => origins.contains(SourceIdentity(part))).foldLeft(located)(_.origin(_, origin))
    }

    /** `pattern` applied, located at the statement it changed once that has been built ([[statement]]). */
    def applying(pattern: PatternInfo): ParsedSources = copy(pending = pending :+ pattern)

    /** `difference` found, located at its statement once that has been built ([[statement]]). */
    def differing(difference: BehaviorDifference): ParsedSources = copy(pendingDifferences = pendingDifferences :+ difference)

    /** `pattern` applied to the definition at `origin`, which records no statement to wait for (a class). */
    def appliedAt(pattern: PatternInfo, origin: CodeLocation): ParsedSources = copy(applied = applied :+ (pattern -> origin))

    def missing(library: BeDependency): ParsedSources = copy(missingLibraries = missingLibraries + library)

    def undefined(function: String): ParsedSources =
      if undefinedFunctions.contains(function) then this else copy(undefinedFunctions = undefinedFunctions :+ function)
  }

  object ParsedSources {
    val empty: ParsedSources = ParsedSources(Map.empty, Map.empty)
  }
}
