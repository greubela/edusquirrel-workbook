package it.evadid.util

object JvmUtils {

  def env(name: String): Option[String] =
    Option(System.getenv(name)).map(_.trim).filter(_.nonEmpty)

}
