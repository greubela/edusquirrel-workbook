package it.evadid.vm.conversion.javaexpression

import it.evadid.vm.parsing.java.clean.model.JavaAST.*

/** The dotted path a Java expression names (`System.out`, `this.size`), if it is only names. */
private[javaexpression] object JavaPaths {
  def of(value: JavaExpression): Option[Seq[String]] = value match {
    case JavaTarget(name, location, None) => Some(location :+ name)
    case JavaAttributeAccess(receiver, name) => of(receiver).map(_ :+ name)
    case _ => None
  }
}
