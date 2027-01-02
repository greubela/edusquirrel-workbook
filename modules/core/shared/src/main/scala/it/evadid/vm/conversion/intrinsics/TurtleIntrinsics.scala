package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.conversion.dependencies.LibraryTexts
import it.evadid.vm.execution.behaviour.{Behaviour, RuntimeValue, WorldStep}
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleOperation, TurtleOperations, TurtlePathBuilder, TurtleQuery}
import it.evadid.vm.modules.ModuleCommand
import it.evadid.vm.naming.{BeEntityName, ErrorKind}
import it.evadid.vm.types.BeDataType

/** Turtle commands ([[TurtleOperations.operations]]), the shared `turtle.<command>` (`turtle.pen_up`): Python's
  * standard `turtle` module (`turtle.penup`), Java's `Turtle` class of the turtle library (`Turtle.turnRight`) and
  * Snap's motion and pen blocks (`turn`). Their calls need the turtle library (`KnownDependencies.turtle`, through
  * [[BeIntrinsic.Turtle]]); programs cannot call the drawing-only commands (stitches). What a command draws and its
  * names in each language are its record's. Beside them stands Python's `turtle.done()` ([[BeIntrinsic.TurtleDone]]), which a
  * program for Python's own turtle ends with; it does nothing here and no writer adds it.
  */
private[evadid] object TurtleIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.{call, declared, reading}

  /** The canonical name of a turtle command, `name` itself if it names none. */
  def canonical(name: BeEntityName): BeEntityName =
    TurtleOperations.named(name.universalInterpretation()).fold(name)(TurtleOperations.name)

  /** The calls of `owner`'s `names`, the first one written, the others only read. */
  private def calls(owner: String, names: Seq[String]): Notation = call(owner, names.head).reading(names.tail.map(name => SourceForm.Call(Seq(owner, name))) *)

  /** Each operation programs call. A command draws, a query answers where the turtle is after the commands drawn so far. */
  override val operations: Seq[SharedOperation] = commands :+ SharedOperation.fixed(
    declared(BeIntrinsic.TurtleDone, LibraryTexts.Python.turtle, "done").copy(output = None))(
    Python -> calls("turtle", Seq("done", "mainloop")))(Behaviour.Computed(_ => RuntimeValue.Nothing))

  private def commands: Seq[SharedOperation] = TurtleOperations.operations.flatMap(operation => TurtleOperations.libraryMethod(operation).map(method =>
    SharedOperation.overloaded(TurtleOperations.signatures(operation))(Seq(Python -> calls("turtle", operation.pythonNames), Java -> calls("Turtle", operation.javaNames)) ++
      operation.snap.map(block => SnapLanguage -> call(block.selector)) *)(operation.query.fold(drawn(operation, method))(asked))))

  private def asked(query: TurtleQuery): Behaviour = Behaviour.InWorld { call =>
    WorldStep(RuntimeValue.Num(TurtlePathBuilder[Double]().movedBy(call.recorded.collect { case ModuleCommand.Turtle(command) => command }).answer(query)))
  }

  /** The command of a call of `method`: its numbers and, apart from them, its texts. Where the method takes a number, every
    * value must be one; elsewhere a truth value is the text `print` shows.
    */
  private def drawn(operation: TurtleOperation, method: BeFunctionSignature): Behaviour = Behaviour.InWorld { call =>
    val taken = method.inputs.map(_.variableType)
    val (numbers, texts) = call.operands.values.zip(call.operands.types).zipWithIndex.filterNot(_._1._1 == RuntimeValue.Nothing).partitionMap {
      case ((value, _), index) if taken.lift(index).contains(BeDataType.Numeric) => Left(value.number)
      case ((RuntimeValue.Num(number), kind), _) if kind != BeDataType.Boolean => Left(number)
      case ((value, kind), _) => Right(call.operands.shown(value, kind))
    }
    TurtleCommand.fromCall(BeEntityName.fromCodeString(operation.python), numbers, texts) match {
      case _ if !numbers.forall(_.isFinite) => WorldStep(failure = Some(RuntimeValue.Error(ErrorKind.InvalidArgument, "A drawing command needs finite numbers.")))
      // A number of steps that is none, which no turtle can draw.
      case TurtleCommand.Circle(_, _, Some(steps)) if TurtlePathBuilder.stepCount(steps).isEmpty => WorldStep(
        failure = Some(RuntimeValue.Error(ErrorKind.InvalidArgument, TurtlePathBuilder.invalidSteps)))
      case command => WorldStep(command = Some(ModuleCommand.Turtle(command)))
    }
  }
}
