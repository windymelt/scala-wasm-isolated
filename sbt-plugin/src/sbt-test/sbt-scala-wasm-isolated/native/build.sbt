import scala.scalanative.sbtplugin.ScalaNativeCrossVersion

ThisBuild / scalaVersion := "3.10.1"

lazy val app = project.in(file("."))
  .enablePlugins(ScalaNativePlugin, WasmIsolatedPlugin)
  .settings(
    wasmIsolatedSharedSourceDirectories += baseDirectory.value / "shared" / "src" / "main" / "scala",
    libraryDependencies += {
      val m = "io.bullet" %% "borer-derivation" % "1.19.0"
      // sbt 1.x: %% resolves to the JVM artifact, so add the Scala Native suffix. sbt 2.x adds it to %% itself
      if (sbtVersion.value.startsWith("1.")) m.cross(ScalaNativeCrossVersion.binary) else m
    },
    wasmIsolatedWasmtimeLibraryDirectory := sys.props.get("wasmtime.lib").map(file),
  )
