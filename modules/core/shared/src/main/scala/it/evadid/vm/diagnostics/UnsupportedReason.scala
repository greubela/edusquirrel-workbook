package it.evadid.vm.diagnostics

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.Messages
import upickle.default.ReadWriter

/** Why code has no shared form ([messages](../../../../../../../../../../docs/architecture/messages.md#translations)): the one
  * register of reasons, chosen where reading or writing finds the code and carried as this type through the syntax trees,
  * the neutral tree and the shared tree. Each is translated in the editor's language maps under `Message-Reason<id>`
  * ([[text]]), `id` being the case's name, with its parameters filling the entry's places in order. Transported between
  * worker and page, never persisted.
  */
enum UnsupportedReason derives ReadWriter {
  /** Other superclasses than one written by its name. */
  case OneSuperclass
  /** A class deriving from one that is no supported class of the program. */
  case SuperclassUnknown(superclass: String)
  /** A program's own error class, deriving from one of the language's. */
  case OwnErrorClass
  /** An attribute the superclass has already, declared again. */
  case AttributeRedeclared(attribute: String)
  /** Two members a class has, its own or inherited, that the shared tree or another language spells alike: `getName` and
    * `get_name`, Python's `name` and `__name`, whose underscores mark the visibility, or Java's `name` and `name()`.
    */
  case MembersSpelledAlike(owner: String, first: String, second: String)
  /** A method called like an inherited one, with other parameters, another result or another visibility. */
  case OverridesOtherwise(method: String)
  /** A method marked as overriding one (Java's `@Override`) where no superclass has it. */
  case OverridesNothing(method: String)
  /** `super(…)` elsewhere than once at the start of the constructor. */
  case SuperConstructorFirst
  /** A constructor that leaves out the superclass's. */
  case SuperConstructorMissing
  /** Python's special methods other than `__init__`. */
  case SpecialMethods
  /** Java's `toString`, `equals` or `hashCode` overridden. */
  case ObjectMethods
  /** A constructor `__init__` without `self`. */
  case ConstructorSelf
  /** Other statements than methods and attributes in a Python class body. */
  case PythonClassBody
  /** Other members than fields, constructors and methods in a Java class body. */
  case JavaClassBody
  /** Another kind of class member. */
  case ClassMember
  /** A class `owner` that is not abstract but has the abstract method `method`, its own or an inherited one. */
  case AbstractMethodOpen(owner: String, method: String)
  /** An abstract method with code. */
  case AbstractMethodWithBody(method: String)
  /** An abstract method no subclass could override: private, static or final ones, and constructors. */
  case AbstractNotOverridable(method: String)
  /** An object of the abstract class `owner`, whose method `method` has no code. */
  case AbstractObject(owner: String, method: String)
  /** The superclass's method `method` called, which is abstract. */
  case SuperMethodAbstract(method: String)
  case ClassDecorators
  /** Decorators other than those of static and abstract methods, or outside classes. */
  case FunctionDecorators
  case NestedFunctions
  /** A statement without a more specific reason. */
  case NoSharedStatement
  /** An expression without a more specific reason. */
  case NoSharedExpression
  /** A definition of a name the language has for itself or its library ([[it.evadid.vm.naming.SourceNames.keptApart]]). */
  case NameTaken(name: String)
  /** A variable given a value of another type than it has ([type inference](../../../../../../../../../docs/architecture/type-inference.md)). */
  case VariableTypeChanged
  /** A variable declared as a whole number given a value that need not be whole. */
  case WholeNumberVariable
  /** A construct of the language without a shared form, named by its code (`with`, `x if c else y`). */
  case Construct(code: String)
  /** A Java modifier without a shared meaning (`synchronized`, `default`, `sealed`, …). */
  case Modifier(modifier: String)
  /** An operator without a shared form. */
  case Operator(symbol: String)
  /** A standard call known to have no shared semantics. */
  case NoSharedCall(call: String)
  case Annotations
  case SeveralVariables
  case Interfaces
  case Enums
  case Records
  case AnnotationTypes
  case GenericClasses
  case SealedClasses
  /** A generic type other than the collections'. */
  case GenericType(spelling: String)
  case GenericMethods
  case VariableArguments
  case CompactConstructors
  case MethodsWithoutBody
  case WildcardTypes
  case CharType
  case ByteType
  case VarDeclarations
  /** A constructor overloading another: a class of the shared form has one constructor, as in Python. */
  case OverloadedConstructor(signature: String)
  /** A method overloading another with as many parameters: the shared form tells overloads apart by their number of parameters alone. */
  case OverloadedMethod(signature: String)
  /** A Java local named like a module field. */
  case LocalHidesField(name: String)
  case UnusedCodeStaticOnly
  case ProgramArguments
  case InstanceMembersBesideStatic
  case StaticMemberInSeveralMains
  case ForUpdate
  case TextBuilders
  case StringArrayItems
  /** A Java number literal beyond the exact shared numeric range. */
  case NumberOutOfRange(literal: String)
  case StaticInitializers
  case NestedBlocks
  case LabeledStatements
  case LabeledJumps
  /** One handler of several error classes. */
  case MultiCatch
  /** A handler without an error class: Python's `except:`. */
  case CatchWithoutClass
  /** A thrown value that is not known to be an error. */
  case ThrownValue
  /** A handler of the error class `covered` after one of `earlier`, which catches everything it would. */
  case CoveredHandler(covered: String, earlier: String)
  /** Two handlers of the error class `caught`, as both are read. */
  case RepeatedHandler(caught: String)
  /** A handler of `covered` that never runs in `language`, where the one of `earlier` before it catches `instead`. */
  case CoveredHandlerIn(covered: String, earlier: String, language: String, instead: String)
  /** A handler naming its error like a variable of the same scope. */
  case HandlerVariableTaken(variable: String)
  /** A variable made inside a block and needed outside it, where the language ends it with the block (Java). */
  case VariableOfBlock(variable: String)
  case ExplicitTypeArguments
  case AnonymousClasses
  case GenericConstruction
  case SwitchPatterns
  /** A call of a computed value, also of a variable or parameter: only functions are called, by their names. */
  case CalledValue
  case NestedIncrement
  case InstanceMethodNeedsObject(name: String)
  case StaticMethodOnClass(name: String)
  /** Arguments of a standard call without a shared form. */
  case SharedArguments
  case AssignmentTarget
  /** Code the grammar reads only in part. */
  case UnfinishedSyntax
  /** Code a parser cannot read at all, with the parser's own words. */
  case ParserFailure(detail: String)
  case TypeAliases
  case ImportForm
  /** `name` comes from a library the module does not import; with `statement` its full name is `written`. */
  case MissingImport(name: String, statement: String, written: String)
  case Imports
  case DeleteOneEntry
  case ChainedAssignments
  case TypeAnnotation
  case UnpackingAssignments
  case DecoratorArguments
  case SpecialParameters
  case TypeHints
  case ConditionalExpressions
  case Comprehensions
  case Lambdas
  case SliceStep
  case Slices
  /** A negative bound of a part that is not known to count from the end, or of a value that would be computed twice. */
  case SliceFromEnd
  case Ellipsis
  case ComplexNumbers
  case FStringFormat
  case StringPrefixes
  case AdjacentStrings
  case UnpackingEntries
  case UnpackingItems
  case UnpackingArguments
  case SeveralLoopVariables
  case DefaultParameters(function: String)
  case TurtleObjects
  /** A Python function assigning a module variable's name without `global`. */
  case HiddenModuleVariable(function: String, name: String)
  case LoopCounterAssigned(name: String)
  case RangeBoundAssigned(name: String)
  case RangeStep
  case LoopVariable
  case TextFormatting
  case TwoNumericArguments
  case PrintEnd
  case ArgumentCount(call: String, expected: Int, received: Int)
  case NoMethod(owner: String, method: String)
  /** A method of a value whose type has none of that name. */
  case ReceiverType
  case UnknownClass(name: String)
  /** An assignment to an attribute nothing defines. */
  case UnknownMember(target: String)
  /** An attribute nothing defines. */
  case UnknownAttribute
  /** A private member used outside the class declaring it, spelled as in the source. */
  case PrivateMember(member: String, owner: String)
  case SetMethod(method: String, count: Int)
  case DictMethod(method: String, count: Int)
  case DeleteDictEntries
  case IndexLists
  case IterateCollections
  case ContainsCollections
  /** A new list or set of a value that is no collection. */
  case CopiedCollection(target: String)
  case OperationValues(operation: String, count: Int)
  case CollectionOperator(symbol: String)
  case SelfOutsideClass
  case SetArgument(method: String)
  case SetItems(method: String)
  /** Set algebra that Java cannot write as a copy and an in-place change. */
  case SetAlgebraPlacement
  case SymmetricDifference
  case TruncationNumber
  case SignedRemainderDividend
  case CommandValue
  case ScriptValue
  case ScriptVariableName
  case ScriptVariableTwice
  case AmbiguousScriptVariable(name: String)
  case SnapBlockInputs(block: String, count: Int)
  case SnapListPosition(position: String)
  case StopThisBlockOnly
  case SnapFunctionReporter(functions: String)
  case TextAttribute
  case ListAttributeLength
  case SnapRandomBounds
  case BlockSelector
  case TurtleClassConflict
  case DuplicateJavaFunction(name: String)
  case MainClassBesideModule
  case NoJavaForm(call: String)
  case NoArduinoForm(construct: String)
  /** An Arduino C struct: its type, definition or member access (not supported for now). */
  case ArduinoStructs
  case JavaTruthValue
  case ArrayItemsNeeded
  /** A table's columns or value call a function, which Python's form would call for every row. */
  case TableParts
  case SnapLocalVariable(name: String, block: String)
  /** A list repeated in a list, which Snap's `reshape` flattens. */
  case SnapRepeatedList
  /** A part up to the end of a text that calls a function: Snap's block would call it again for the end. */
  case SnapTextPart
  case SnapRemainder(left: String, right: String)
  case SnapOneProject(count: Int)
  case SnapSavedValue(variable: String)
  case SnapCollections
  case SnapBlockNames(names: String)
  /** Statements the Snap writer has no blocks for, by their code. */
  case SnapStatements(statements: String)
  /** A statement or line the grammar cannot read. */
  case Unreadable
  /** A Python block header without its colon. */
  case ColonMissing(keyword: String)
  /** A Python `for` line the grammar cannot read. */
  case ForRange
  case ProgramLength(limit: Int)
  case TokenLength(limit: Int)
  case TokenCount(limit: Int)
  case SegmentLength(limit: Int)
  case IfCount(limit: Int)
  case NestingDepth(limit: Int)
  /** A Python function defined again with another number of parameters: Python replaces the earlier one, the shared form keeps both as overloads. */
  case RedefinedWithOtherParameters(function: String)
  /** Java's `%` of an operand whose number type is not known. */
  case UnknownNumberRemainder
  /** Java's `/` of an operand whose number type is not known. */
  case UnknownNumberDivision
  /** Java's `%=` of a whole number by a floating-point divisor. */
  case CompoundRemainder
  /** Java's `/=` of a whole number by a floating-point or unknown divisor. */
  case CompoundDivision
  case NotSnapProject(tag: String)
  /** A Python method without `self`. */
  case MethodSelf(method: String)
  case SubsetSets
  /** A subset test of values with effects, which Java's `containsAll` evaluates in the other order. */
  case SubsetOrder
  case SliceLists
  /** A new dictionary of a value that is none. */
  case CopiedDict
  case SnapBlockNeedsInputs(block: String)
  case BlockCommentOpen
  case LiteralOpen
  case LiteralLineBreak
  case TextBlockOpen
  case UnexpectedIndentation
  case IndentationMismatch
  /** Snap blocks without a shared form, by their selectors. */
  case SnapBlocks(blocks: String)
  /** Code a parser cannot read, with the parser's own words and where it stopped. */
  case ParserFailureAt(detail: String, line: Int, column: Int)

  def id: String = productPrefix

  /** Its text, the entry `Message-Reason<id>` with the parameters: numbers as numbers, everything else as code. */
  def text: MessageText = Messages(s"Reason$id", productIterator.map {
    case value: Int => Messages.number(value)
    case value => Messages.code(value.toString)
  }.toSeq *)
}
