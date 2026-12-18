package it.evadid.server

object JvmUtils {

  def env(name: String): Option[String] =
    Option(System.getenv(name)).map(_.trim).filter(_.nonEmpty)

}
