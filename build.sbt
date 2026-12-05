// wasm-isolated のライブラリと sbt プラグイン
//
//   core      (JVM、Scala 3)        : wasmIsolated マクロと、main.wasm を GraalWasm で動かす実行時ライブラリ
//   exports   (Scala.js、Scala 2.13): JVM から Wasm に配列を渡すための @WasmExport の窓口 (Alloc)
//   plugin    (sbt 1.x)             : 利用者のプロジェクトに、ブロックを main.wasm にリンクする派生プロジェクトを足す
//
// 利用例は example/ (別のビルド) にある。

inThisBuild(List(
  organization := "dev.capslock",
  homepage := Some(url("https://github.com/windymelt/scala-wasm-isolated")),
  licenses := List("BSD-3-Clause" -> url("https://opensource.org/license/bsd-3-clause")),
  developers := List(Developer("windymelt", "Windymelt", "windymelt@capslock.dev", url("https://github.com/windymelt"))),
  scmInfo := Some(ScmInfo(url("https://github.com/windymelt/scala-wasm-isolated"), "scm:git@github.com:windymelt/scala-wasm-isolated.git")),
))

/** core のコンパイルに使う Scala 3。利用者が LTS 以降のどの Scala 3 からでも使えるよう、LTS でコンパイルする */
val scala3Lts = "3.3.7"
/** ブロックをコンパイルする Scala.js 側の Scala 3 の既定値。3.8 以降は標準ライブラリが scala-library 3.x になり、2.13 の窓口から読めないので 3.7 系にする */
val scala3ForWasm = "3.7.4"
/** @WasmExport を処理できる Scala 2.13 */
val scala213 = "2.13.18"
val graalVersion = "25.6.5.1"
/** CBOR のコーデック。JVM と Scala.js の両方に出ていて、Scala 3.3 系でビルドされている */
val borerVersion = "1.19.0"

lazy val root = project.in(file("."))
  .aggregate(core, exports, plugin)
  .settings(
    name := "scala-wasm-isolated-root",
    publish / skip := true,
  )

/** マクロと実行時ライブラリ */
lazy val core = project
  .settings(
    name := "scala-wasm-isolated-core",
    scalaVersion := scala3Lts,
    libraryDependencies ++= Seq(
      "org.graalvm.polyglot" % "polyglot" % graalVersion,
      ("org.graalvm.polyglot" % "wasm" % graalVersion).pomOnly(),
      // SandboxPolicy.UNTRUSTED (別ヒープで動かし、JIT も効く) に必要
      ("org.graalvm.polyglot" % "wasm-isolate-community" % graalVersion).pomOnly(),
      // 数値でも数値の配列でもない値は、CBOR のバイト列にして境界を越える
      "io.bullet" %% "borer-core" % borerVersion,
    ),
  )

/** Wasm 側の窓口。Scala 3 は @WasmExport を処理しないので Scala 2.13 で書く */
lazy val exports = project
  .enablePlugins(ScalaJSPlugin)
  .settings(
    name := "scala-wasm-isolated-exports",
    scalaVersion := scala213,
  )

/** sbt プラグイン */
lazy val plugin = project.in(file("sbt-plugin"))
  .enablePlugins(SbtPlugin)
  .settings(
    name := "sbt-scala-wasm-isolated",
    addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0"),
    // プラグインが利用者のプロジェクトに足す依存のバージョンを、ビルド時に埋め込む
    Compile / sourceGenerators += Def.task {
      val file = (Compile / sourceManaged).value / "wasmisolated" / "sbtplugin" / "BuildInfo.scala"
      IO.write(file,
        s"""|package wasmisolated.sbtplugin
            |
            |private[sbtplugin] object BuildInfo {
            |  val organization = "${organization.value}"
            |  val version = "${version.value}"
            |  val borerVersion = "$borerVersion"
            |  val blocksScalaVersion = "$scala3ForWasm"
            |  val exportsScalaVersion = "$scala213"
            |}
            |""".stripMargin)
      Seq(file)
    }.taskValue,
    scriptedLaunchOpts ++= Seq("-Xmx2G", s"-Dplugin.version=${version.value}"),
    scriptedBufferLog := false,
    // scripted のテストは、同じバージョンの core と exports を ~/.ivy2/local から読む
    scriptedDependencies := scriptedDependencies.dependsOn(core / publishLocal, exports / publishLocal).value,
  )
