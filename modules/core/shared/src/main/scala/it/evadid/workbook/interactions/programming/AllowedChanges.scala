package it.evadid.workbook.interactions.programming

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceSpan, StructurePath, StructureType}
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}
import upickle.default.ReadWriter

/** A function named as in every language: `main`, or a method `draw` of `Main` (`owner = Some("Main")`). Without an
  * owner it names the function whichever class (or none) defines it, so the same reference holds after a language
  * switch moves Java's `main` out of its class.
  */
final case class FunctionRef(name: String, owner: Option[String] = None) derives ReadWriter {
  require(name.nonEmpty && name == name.trim, "A function reference needs a name.")

  def matches(function: BeDefineFunction): Boolean =
    FunctionRef.namesOf(function).contains(name) &&
      owner.forall(expected => function.functionTypeInfo.isMethodInClass.forall(_.name.isSpelledAs(expected)))

  /** Whether the definition at `path` (`[class Main, function draw(int)]`) is this function: a function of this name
    * in the owner's class, or outside classes.
    */
  def matches(path: StructurePath): Boolean = path.definitions.lastOption.exists(last =>
    last.typeToDefine == StructureType.Function && last.identifierGiven == name &&
      owner.forall(expected => path.definitions.dropRight(1).lastOption.forall(parent =>
        parent.typeToDefine != StructureType.Class || FunctionRef.sameName(parent.identifierGiven, expected))))

  /** Whether a member `name` of the class `className` (as a class diagram names it) is this function. */
  def matches(name: String, className: String): Boolean = name == this.name && owner.forall(FunctionRef.sameName(className, _))

  /** `Main.draw` or `main`. */
  def label: String = owner.fold(name)(owner => s"$owner.$name")
}

object FunctionRef {
  /** The names `function` is known by: its universal name and the name Python writes it with. */
  private[programming] def namesOf(function: BeDefineFunction): Set[String] =
    Set(function.universalName, SnapExpressionSupport.pythonNameOf(function))

  /** The class `function` is a method of, as its code spells it (`Helper`). */
  private[programming] def ownerOf(function: BeDefineFunction): Option[String] =
    function.functionTypeInfo.isMethodInClass.map(_.name.spelling())

  /** Whether two spellings name the same class, whatever their naming style (`Helper`, `helper`). */
  private[programming] def sameName(written: String, expected: String): Boolean =
    BeEntityName.fromCodeString(written).isSpelledAs(expected)

  /** The reference naming `function` by its name and owner. */
  def of(function: BeDefineFunction): FunctionRef = FunctionRef(SnapExpressionSupport.pythonNameOf(function), ownerOf(function))
}

/** Which parts of an exercise's starting program students may change. New functions are always allowed. Editors block
  * changes to the locked parts and [[ProtectedFunctionsGrader]] checks them; neither rewrites an answer.
  */
enum AllowedChanges derives ReadWriter {
  /** Everything may change. */
  @upickle.implicits.key("Everything") case Everything
  /** Only these functions of the starting program may change; its other functions, `main` included, are locked. */
  @upickle.implicits.key("WhitelistedMethods") case WhitelistedMethods(methods: Set[FunctionRef])
  /** All functions may change except these, e.g. `main`. */
  @upickle.implicits.key("BlacklistedMethods") case BlacklistedMethods(methods: Set[FunctionRef])
  /** The program's own code may change, free code included; what its dependencies define is locked. */
  @upickle.implicits.key("NonModuleMethods") case NonModuleMethods

  /** The functions of `program` that may not change, in program order; dependencies are not part of a program. */
  def lockedIn(program: BeExpression): Seq[BeDefineFunction] = this match {
    case Everything | NonModuleMethods => Nil
    case WhitelistedMethods(methods) => AllowedChanges.definitions(program).filterNot(function => methods.exists(_.matches(function)))
    case BlacklistedMethods(methods) => AllowedChanges.definitions(program).filter(function => methods.exists(_.matches(function)))
  }

  /** Whether what the program's dependencies define is locked. */
  def locksDependencies: Boolean = this == NonModuleMethods

  def restricts: Boolean = this != Everything

  /** The functions [[lockedIn]] the exercise's `startingProgram`, by name: what editors lock in an answer. */
  def lockedFunctions(startingProgram: ProgrammingState): Seq[FunctionRef] =
    lockedIn(startingProgram.toBeExpression.expression).map(FunctionRef.of).distinct

  /** The spans of `module`'s text whose definitions are locked: those of the functions [[lockedIn]] the exercise's
    * `startingProgram`, matched by name, so functions the answer adds stay free. None while the text cannot be read.
    */
  def lockedSpans(startingProgram: ProgrammingState, module: ProgrammingStateTextBased): Seq[SourceSpan] = {
    val locked = lockedFunctions(startingProgram)
    if locked.isEmpty then Nil
    else ProgrammingStateConverter.definitionPaths(module).toOption.toSeq.flatMap(_.values.flatMap(_._2))
      .filter(defined => locked.exists(_.matches(defined.path))).map(_.span).sortBy(_.start)
  }

  /** The functions this names, which a starting program must define. */
  def named: Set[FunctionRef] = this match {
    case WhitelistedMethods(methods) => methods
    case BlacklistedMethods(methods) => methods
    case Everything | NonModuleMethods => Set.empty
  }
}

object AllowedChanges {
  /** The functions `program` defines, its entry function (`main`, Snap's green flag) included and Snap's detached
    * scripts left out, in program order.
    */
  def definitions(program: BeExpression): Seq[BeDefineFunction] =
    program.subtree.collect { case function: BeDefineFunction if !BeProgram.isUnusedCode(function) => function }
}
