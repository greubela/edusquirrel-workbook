package it.evadid.vm.conversion.dependencies

import it.evadid.core.datastructures.language.AppLanguage.{English, German}
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.vm.naming.NamingStyle

/** The class `Robot` a Python or Java program adds when it is exported, generated from the library's table
  * ([[RobotFunctionality.operations]]): operations that do nothing and queries that answer false, under their English
  * and their German names, as a program is written in either. The world is simulated only where the program runs in the
  * workbook ([[it.evadid.vm.execution.robot.RobotWorld]]).
  */
private[conversion] object RobotLibrary {
  private val name = RobotFunctionality.moduleName

  private def named(style: NamingStyle): Seq[(RobotFunctionality.Operation, String)] =
    Seq(English, German).flatMap(language => RobotFunctionality.operations.map(operation => operation -> operation.spelled(language, style)))

  val python: String = {
    val methods = named(NamingStyle.SnakeCase).map { (operation, method) =>
      s"""    @staticmethod
         |    def $method():
         |        ${if operation.result.isEmpty then "pass" else "return False"}""".stripMargin
    }
    (s"class $name:" +: methods.flatMap(Seq("", _)).drop(1)).mkString("\n")
  }

  val java: String = {
    val methods = named(NamingStyle.CamelCase).map { (operation, method) =>
      if operation.result.isEmpty then s"    static void $method() {}" else s"    static boolean $method() { return false; }"
    }
    (s"class $name {" +: methods :+ "}").mkString("\n")
  }
}
