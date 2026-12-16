package it.evadid.vm.conversion.snapexpression

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.StaticClassModule
import it.evadid.vm.naming.BeEntityName

/** Snap has no classes, but keeps a class of static members only (Java's `Main` read as a class): each static field
  * is a project variable and each static method a custom block, named `Owner.member` (`Main.count`, `Main.main`).
  * The writer flattens such classes into these program variables and functions ([[flattened]]); the reader restores
  * the classes from the names ([[it.evadid.vm.conversion.snapcode.SnapStaticClasses]]). A class with instance members has
  * no Snap form.
  */
object SnapStaticMembers {
  private def spelled(name: BeEntityName): String = name.spelling(English)

  private def qualified(owner: BeEntityName, member: BeEntityName): BeEntityName =
    BeEntityName.fromCodeString(s"${spelled(owner)}.${spelled(member)}")

  /** `expression` with each top-level class of static members only as program variables and functions `Owner.member`. */
  def flattened(expression: BeExpression): BeExpression = expression match {
    case program: BeStartProgram => StaticClassModule.flattened(program, StaticClassModule.isStaticOnly, qualified)
    case other => other
  }
}
