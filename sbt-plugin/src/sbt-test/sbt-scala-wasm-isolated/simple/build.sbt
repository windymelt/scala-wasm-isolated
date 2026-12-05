ThisBuild / scalaVersion := "3.10.1"

lazy val app = project.in(file("."))
  .enablePlugins(WasmIsolatedPlugin)
  .settings(
    wasmIsolatedSharedSourceDirectories += baseDirectory.value / "shared" / "src" / "main" / "scala",
    libraryDependencies += "io.bullet" %% "borer-derivation" % "1.19.0",
    fork := true,
  )
