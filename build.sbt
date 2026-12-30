import org.scalajs.jsenv.nodejs.NodeJSEnv
import Dependencies.*
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.*
import BuildArchitecture.*
import BuildCommands.*

// Downstream modules and test sources start type-checking from the upstream pickles, while the upstream
// compiler still expands macros (upickle derivations, fastparse grammars): about a tenth off clean builds.
ThisBuild / usePipelining := true

lazy val root = (project in file("."))
  .settings(Settings.globalSettings)
  .aggregate(server, client, worker)
  .settings(
    name := "edusquirrel-workbook",
    publish / skip := true
  )
  .settings(buildCommandSettings(workbookArtifactArchitecture(client, worker, server)))

lazy val core = crossProject(JSPlatform, JVMPlatform)
  .crossType(CrossType.Full)
  .in(file("./modules/core"))
  .settings(Settings.globalSettings)
  .settings(
    name := "core",
    libraryDependencies ++= coreDependencies.value,
    // A library: sbt 2 packages it for its dependents (exportJars) and would otherwise warn that it has several mains.
    Compile / mainClass := None,
    // Test helpers shared by the JVM and Scala.js tests (and, through test->test, by the client's tests).
    Test / unmanagedSourceDirectories += baseDirectory.value.getParentFile / "shared" / "src" / "fixtures" / "scala"
  )
  .jvmSettings(
    coverageMinimumBranchTotal := 60.01,
    coverageFailOnMinimum := true
  )
  .jsSettings(
    libraryDependencies ++= jsDependencies.value,
    // Shared tests run on the JVM, which runs them several times faster; Scala.js compiles and runs only the suites of
    // modules/core/js, which test what differs on that platform. Add a JS case there when a difference turns up.
    Test / unmanagedSourceDirectories ~= (_.filterNot(_.getPath.contains(s"shared${java.io.File.separator}src${java.io.File.separator}test")))
  )

lazy val MysqlIntegration = config("mysqlIntegration").extend(Test)

lazy val server = (project in file("./modules/server"))
  .configs(MysqlIntegration)
  .settings(Settings.globalSettings).settings(Settings.jvmSettings)
  .settings(inConfig(MysqlIntegration)(Defaults.testSettings))
  .dependsOn(core.jvm % "compile->compile;test->test")
  .settings(
    name := "server",
    MysqlIntegration / parallelExecution := false,
    MysqlIntegration / fork := true,
    // The SQL editor runs on its own allow-listed teaching databases; the integration tests use the disposable one.
    // Uncached: it reads the environment, which sbt 2 would not see as input of a cached task (each CI run has its own
    // password).
    MysqlIntegration / envVars ++= Def.uncached(sys.env.get("SQL_DATABASE").toList.flatMap(database => List(
      "SQL_EDITOR_DATABASES" -> database, "SQL_EDITOR_USER" -> sys.env.getOrElse("SQL_USER", ""),
      "SQL_EDITOR_PW" -> sys.env.getOrElse("SQL_PW", ""))).toMap),
    // Histories the deployed GdP version wrote (core's `gdp-deployed` fixtures), stored as that version stored them.
    Test / unmanagedResourceDirectories +=
      (LocalRootProject / baseDirectory).value / "modules" / "core" / "shared" / "src" / "test" / "resources",
    // Package only the schema script; the deployment scripts beside it stay out of the server JAR. Generated into
    // resource_managed so the JAR maps it like any resource; uncached, since sbt 2 would key the copy on the path only.
    Compile / resourceGenerators += Def.task {
      Def.uncached {
        val packaged = (Compile / resourceManaged).value / "setup.sql"
        IO.copyFile((LocalRootProject / baseDirectory).value / "deployment" / "database" / "setup.sql", packaged)
        Seq(packaged)
      }
    }.taskValue,
    Compile / mainClass := Some("it.evadid.server.BackendServer"),
    assembly / mainClass := Some("it.evadid.server.BackendServer"),
    assembly / assemblyJarName := "server.jar",
    assembly / packageOptions += Package.ManifestAttributes("Multi-Release" -> "true"),
    assembly / assemblyMergeStrategy := {
      case PathList("module-info.class") => MergeStrategy.discard
      case PathList("META-INF", "io.netty.versions.properties") => MergeStrategy.first
      case PathList("google", "protobuf", file) if file.endsWith(".proto") => MergeStrategy.first

      case PathList("META-INF", "versions", _, "module-info.class") => MergeStrategy.discard
      case x => (assembly / assemblyMergeStrategy).value(x)

    },
    // Dependencies exported by core.jvm are already on this project's classpath.
    libraryDependencies ++= serverDependencies.value ++ Seq(
      "com.mysql" % "mysql-connector-j" % "26.10.0",
      "com.github.jsqlparser" % "jsqlparser" % "5.3",
      "org.eclipse.angus" % "jakarta.mail" % "2.0.5",
      "org.slf4j" % "slf4j-simple" % "2.0.20" % Runtime,
      "org.scalameta" %% "munit" % "1.3.6" % Test
    )
  )

lazy val client = (project in file("./modules/client"))
  .settings(Settings.globalSettings).settings(Settings.jsSettings)
  .enablePlugins(ScalaJSPlugin)
  // Client tests reuse core test helpers such as SvgPathParser.
  .dependsOn(core.js % "compile->compile;test->test")
  .settings(
    name := "client",
    // Uncached: it reads the language map folders, which sbt 2 would not see as inputs of a cached task.
    Compile / sourceGenerators += Def.task {
      Def.uncached {
        LanguageMapInventory.generate((LocalRootProject / baseDirectory).value, (Compile / sourceManaged).value)
      }
    }.taskValue,
    scalaJSUseMainModuleInitializer := true,
    Compile / mainClass := Some("mainApp"),
    libraryDependencies += "org.scalameta" %% "munit" % "1.3.6" % Test,
    Test / jsEnv := Def.uncached(new NodeJSEnv()),
    // Each parallel test runner is its own Node process with its own jsdom window (EditorDomSuite), so suites that
    // share global state per process still run one at a time inside it.
    Test / parallelExecution := true
  )

lazy val worker = (project in file("./modules/worker"))
  .settings(Settings.globalSettings).settings(Settings.jsSettings)
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(core.js)
  .settings(
    name := "worker",
    scalaJSUseMainModuleInitializer := true,
    Compile / mainClass := Some("it.evadid.worker.WebWorkerBackendServer"),
    libraryDependencies += "org.scalameta" %% "munit" % "1.3.6" % Test,
    Test / jsEnv := Def.uncached(new NodeJSEnv())
  )
