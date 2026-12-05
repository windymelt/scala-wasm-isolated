// wasmIsolated を使うアプリの例
//
//   demo (Scala 3, JVM) ─ wasmIsolated { ... } を使う
//   shared              ─ JVM と Wasm の両方でコンパイルするソース (ブロックとやりとりする case class や、ブロックから呼ぶ画像処理)
//
// sbt-scala-wasm-isolated が、ブロックを main.wasm にリンクする demo-wasm-blocks と demo-wasm-exports を足す。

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
