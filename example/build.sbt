// An example application using wasmIsolated
//
//   demo (Scala 3, JVM) - uses wasmIsolated { ... }
//   shared              - sources compiled for both the JVM and Wasm (case classes exchanged with blocks, and image processing called from blocks)
//
// sbt-scala-wasm-isolated adds demo-wasm-blocks and demo-wasm-exports, which link the blocks into main.wasm.

ThisBuild / scalaVersion := "3.10.1"

lazy val demo = project
  .enablePlugins(WasmIsolatedPlugin)
  .settings(
    wasmIsolatedSharedSourceDirectories += (ThisBuild / baseDirectory).value / "shared" / "src" / "main" / "scala",
    libraryDependencies += "io.bullet" %% "borer-derivation" % "1.19.0",
    Compile / run / mainClass := Some("demo"),
    fork := true,
    javaOptions ++= Seq("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8"),
    outputStrategy := Some(StdoutOutput),
  )
