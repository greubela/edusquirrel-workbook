package it.evadid.vm.conversion

/** Reasons reading gives for code without a shared form that the editors show translated: each is stated in English
  * where reading finds it (`english`, as [[UnsupportedPart.reason]] carries it) and translated in the editor's language
  * maps under `SourceWarning-Reason-<id>`, `id` being the case's name. Other reasons are shown as stated.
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

  def id: String = toString
}

object UnsupportedReason {
  /** The translated reason `english` states, if it is one. */
  def of(english: String): Option[UnsupportedReason] = values.find(_.english == english)
}
