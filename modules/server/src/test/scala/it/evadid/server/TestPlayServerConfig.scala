package it.evadid.server

import java.util.Properties
import play.api.Mode
import play.core.server.ServerConfig as PlayServerConfig

/** A local Play test server on a free port that stops without Netty's two-second shutdown quiet period. */
object TestPlayServerConfig {
  def apply(properties: (String, String)*): PlayServerConfig = {
    val all = new Properties()
    (("play.server.netty.shutdownQuietPeriod" -> "0 seconds") +: properties).foreach((key, value) => all.setProperty(key, value))
    PlayServerConfig(port = Some(0), address = "127.0.0.1", mode = Mode.Test, properties = all)
  }
}
