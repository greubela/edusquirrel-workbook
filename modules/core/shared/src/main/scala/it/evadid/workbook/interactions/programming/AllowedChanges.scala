package it.evadid.workbook.interactions.programming

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeReference, BeDefineFunction}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceSpan, StructurePath, StructureType}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import upickle.default.ReadWriter
import upickle.implicits.key

/** Which parts of an exercise's starting program students may change. New functions are always allowed. Editors block
  * changes to the locked parts and [[ProtectedFunctionsGrader]] checks them; neither rewrites an answer.
  */
enum AllowedChanges derives ReadWriter {
  /** Everything may change. */
  @key("Everything") case Everything
  /** Only these functions of the starting program may change; its other functions, `main` included, are locked. */
  @key("WhitelistedMethods") case WhitelistedMethods(methods: Set[BeReference.OfFunction])
  /** All functions may change except these, e.g. `main`. */
  @key("BlacklistedMethods") case BlacklistedMethods(methods: Set[BeReference.OfFunction])
  /** The program's own code may change, free code included; what its dependencies define is locked. */
  @key("NonModuleMethods") case NonModuleMethods

  /** The functions of `program` that may not change, in program order; dependencies are not part of a program. */
  def lockedIn(program: BeExpression): Seq[BeDefineFunction] = this match {
    case Everything | NonModuleMethods => Nil
    case WhitelistedMethods(methods) => AllowedChanges.definitions(program).filterNot(function => methods.contains(function.signature.reference))
    case BlacklistedMethods(methods) => AllowedChanges.definitions(program).filter(function => methods.contains(function.signature.reference))
  }

  /** Whether what the program's dependencies define is locked. */
  def locksDependencies: Boolean = this == NonModuleMethods

  def restricts: Boolean = this != Everything

  /** The functions [[lockedIn]] the exercise's `startingProgram`, by name: what editors lock in an answer. */
  def lockedFunctions(startingProgram: ProgrammingState): Seq[BeReference.OfFunction] =
    lockedIn(startingProgram.toBeExpression.expression).map(_.signature.reference).distinct

  /** The spans of `module`'s text whose definitions are locked: those of the functions [[lockedIn]] the exercise's
    * `startingProgram`, matched by name, so functions the answer adds stay free. None while the text cannot be read.
    */
  def lockedSpans(startingProgram: ProgrammingState, module: ProgrammingStateTextBased): Seq[SourceSpan] = {
    val locked = lockedFunctions(startingProgram)
    if locked.isEmpty then Nil
    else ProgrammingStateConverter.definitionPaths(module).toOption.toSeq.flatMap(_.values.flatMap(_._2))
      .filter(defined => locked.exists(AllowedChanges.definedAt(_, defined.path))).map(_.span).sortBy(_.start)
  }

  /** The functions of `program` that an answer must keep with the same number of parameters, though their body may
    * change: every function except the locked ones ([[lockedIn]]) and the entry function (`main`, Snap's green flag),
    * which runs the program and is no part of the task's structure.
    */
  def givenIn(program: BeExpression): Seq[BeDefineFunction] = {
    val entry = program match {
      case start: BeStartProgram => ProgrammingStateConverter.entryFunction(start).map(_.signature.reference)
      case _ => None
    }
    val locked = lockedIn(program).map(_.signature.reference).toSet
    AllowedChanges.definitions(program).filterNot(function =>
      locked.contains(function.signature.reference) || entry.contains(function.signature.reference))
  }

  /** The functions this names, which a starting program must define. */
  def named: Set[BeReference.OfFunction] = this match {
    case WhitelistedMethods(methods) => methods
    case BlacklistedMethods(methods) => methods
    case Everything | NonModuleMethods => Set.empty
  }
}

object AllowedChanges {
  /** The functions of `program` named `names`, each `name` (every function of that name) or `Class.name` (the methods
    * of that name of the class): how an exercise names what it locks or frees, e.g.
    * `BlacklistedMethods(AllowedChanges.functionsNamed(initProgram, "main"))`. Overloads are all named.
    */
  def functionsNamed(program: ProgrammingState, names: String*): Set[BeReference.OfFunction] = names.flatMap { written =>
    val (owner, name) = written.split('.') match {
      case Array(owner, name) => (Some(owner), name)
      case _ => (None, written)
    }
    val found = definitions(program.toBeExpression.expression).map(_.signature.reference).filter(reference =>
      reference.name.isSpelledAs(name) && owner.forall(expected => reference.owner.exists(_.name.isSpelledAs(expected))))
    require(found.nonEmpty, s"The starting program does not define $written.")
    found
  }.toSet

  /** `Main.draw` or `main`, as the code spells them. */
  def label(reference: BeReference.OfFunction): String =
    (reference.owner.map(_.name.spelling()).toSeq :+ reference.name.spelling()).mkString(".")

  /** Whether the definition at `path` (`[class Main, function draw(int)]`) is `reference`'s function, by name: a
    * function of its name in its owner's class, or outside classes (Java's static `main` has no owner).
    */
  def definedAt(reference: BeReference.OfFunction, path: StructurePath): Boolean = path.definitions.lastOption.exists(last =>
    last.typeToDefine == StructureType.Function && reference.name.isSpelledAs(last.identifierGiven) &&
      reference.owner.forall(owner => path.definitions.dropRight(1).lastOption.forall(parent =>
        parent.typeToDefine != StructureType.Class || owner.name.isSpelledAs(parent.identifierGiven))))

  /** Whether a class diagram's member `name` of `className` is `reference`'s function. */
  def isMember(reference: BeReference.OfFunction, name: String, className: String): Boolean =
    reference.name.isSpelledAs(name) && reference.owner.forall(_.name.isSpelledAs(className))

  /** The functions `program` defines, its entry function (`main`, Snap's green flag) included and Snap's detached
    * scripts left out, in program order.
    */
  def definitions(program: BeExpression): Seq[BeDefineFunction] =
    program.subtree.collect { case function: BeDefineFunction if !BeProgram.isUnusedCode(function) => function }
}
