import sbt.*

/** Every library and its version; build.sbt only says which module uses which list. */
object Dependencies {
  private val munit = "org.scalameta" %% "munit" % "1.3.6" % sbt.Test

  val coreDependencies = Def.setting(Seq(
    "com.lihaoyi" %% "upickle" % "4.4.3",
    "com.lihaoyi" %% "fastparse" % "3.1.1",
    munit,
  ))

  /** Dependencies exported by core.jvm are already on the server's classpath. */
  val serverDependencies = Def.setting(Seq(
    "org.playframework" %% "play-netty-server" % "3.0.12",
    "org.playframework" %% "play-json" % "3.0.6",
    "com.github.jwt-scala" %% "jwt-play-json" % "12.0.0",
    "com.mysql" % "mysql-connector-j" % "26.10.0",
    "com.github.jsqlparser" % "jsqlparser" % "5.3",
    "org.eclipse.angus" % "jakarta.mail" % "2.0.5",
    "org.slf4j" % "slf4j-simple" % "2.0.20" % Runtime,
    munit,
  ))

  val jsDependencies = Def.setting(Seq(
    "org.scala-js" %% "scalajs-dom" % "2.8.1",
    "com.raquo" %% "laminar" % "17.2.1",
    "io.github.cquiroz" %% "scala-java-time" % "2.11.0",
    ("org.scala-js" %% "scalajs-java-securerandom" % "1.0.0").cross(CrossVersion.for3Use2_13)
  ))

  /** For the Scala.js applications (client, worker), whose main libraries come from core.js. */
  val testDependencies = Def.setting(Seq(munit))
}
