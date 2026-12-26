package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.Messages

/** Reasons reading gives for code without a shared form that the editors show translated: each is stated in English
  * where reading finds it (`english`, as reading's unsupported nodes carry it) and translated in the editor's language
  * maps under `Message-Reason<id>` ([[text]]), `id` being the case's name. Other reasons are shown as stated.
  */
enum UnsupportedReason(val english: String) {
  case Inheritance extends UnsupportedReason("Inheritance")
  case SpecialMethods extends UnsupportedReason("Special object methods have no shared semantics.")
  case ObjectMethods extends UnsupportedReason("Overriding object methods has no shared semantics.")
  case ConstructorSelf extends UnsupportedReason("The constructor __init__ requires an explicit self parameter.")
  case PythonClassBody extends UnsupportedReason("Class-body statements or decorators")
  case JavaClassBody extends UnsupportedReason("Class-body statements")
  case ClassMember extends UnsupportedReason("Unsupported class member")
  case AbstractClass extends UnsupportedReason("Abstract classes have no shared form.")
  case ClassDecorators extends UnsupportedReason("Class decorators are not supported.")
  case FunctionDecorators extends UnsupportedReason("Decorators are not supported outside classes")
  case NestedFunctions extends UnsupportedReason("Nested functions have no shared scope.")
  case NoSharedStatement extends UnsupportedReason("This statement has no shared form.")
  case NoSharedExpression extends UnsupportedReason("This expression has no shared form.")
  /** A variable given a value of another type than it has ([type inference](../../../../../../../../../docs/architecture/type-inference.md)). */
  case VariableTypeChanged extends UnsupportedReason("Changing the variable type has no shared form.")
  /** A variable declared as a whole number given a value that need not be whole. */
  case WholeNumberVariable extends UnsupportedReason("A whole-number variable takes only whole numbers.")

  def id: String = toString

  /** Its text, the entry `Message-Reason<id>`. */
  def text: MessageText = Messages(s"Reason$id")
}

object UnsupportedReason {
  /** The translated reason `english` states, if it is one. */
  def of(english: String): Option[UnsupportedReason] = values.find(_.english == english)

  /** The text of a reason reading states in English: translated where it is one of these, else as stated. */
  def text(english: String): MessageText = of(english).fold(MessageText.Untranslated(english))(_.text)
}
