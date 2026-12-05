package wasmisolated.sbtplugin

import sbt._
import sbt.Keys._

import org.scalajs.linker.interface.ModuleKind
import org.scalajs.sbtplugin.{ScalaJSCrossVersion, ScalaJSPlugin}
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport._

/**
 * wasmIsolated を使うプロジェクトで有効にするプラグイン。
 *
 * 有効にしたプロジェクト (ここでは app と呼ぶ) に、次の 2 つの派生プロジェクトを足す。
 *
 *   - app-wasm-blocks  (Scala.js、Scala 3): マクロが書き出したブロックを Scala 3 のままコンパイルする
 *   - app-wasm-exports (Scala.js、Scala 2.13): ブロックを @WasmExport で外に出す窓口をコンパイルし、main.wasm にリンクする
 *
 * app には scala-wasm-isolated-core を依存に足し、リンクした main.wasm をクラスパスの wasm-isolated/main.wasm に置く。
 */
object WasmIsolatedPlugin extends AutoPlugin {
  override def requires = plugins.JvmPlugin
  override def trigger = noTrigger

  object autoImport {
    val wasmIsolatedSharedSourceDirectories = settingKey[Seq[File]](
      "JVM と Wasm の両方でコンパイルするソースのディレクトリ。パスに shared という名前のディレクトリを含める")
    val wasmIsolatedScalaVersion = settingKey[String]("ブロックをコンパイルする Scala.js 側の Scala 3 のバージョン")
    val wasmIsolatedLibraryDependencies = settingKey[Seq[ModuleID]](
      "ブロックが使うライブラリ。%% で書いたものは Scala.js 用の artifact に解決する")
    val wasmIsolatedBlocksDirectory = settingKey[File]("マクロがブロックのソースを書き出すディレクトリ")
    val wasmIsolatedLinkedWasm = taskKey[File]("ブロックをリンクした main.wasm")
  }
  import autoImport._

  def blocksProjectId(appId: String): String = s"$appId-wasm-blocks"
  def exportsProjectId(appId: String): String = s"$appId-wasm-exports"

  override def projectSettings: Seq[Setting[_]] = Seq(
    libraryDependencies += BuildInfo.organization %% "scala-wasm-isolated-core" % BuildInfo.version,
    wasmIsolatedSharedSourceDirectories := Nil,
    wasmIsolatedScalaVersion := BuildInfo.blocksScalaVersion,
    wasmIsolatedLibraryDependencies := Seq(
      "io.bullet" %% "borer-core" % BuildInfo.borerVersion,
      "io.bullet" %% "borer-derivation" % BuildInfo.borerVersion,
    ),
    // マクロは、呼び出し側のソースの祖先にある src ディレクトリの隣の target/wasm-blocks に書き出す
    wasmIsolatedBlocksDirectory := baseDirectory.value / "target" / "wasm-blocks",
    Compile / unmanagedSourceDirectories ++= wasmIsolatedSharedSourceDirectories.value,
    wasmIsolatedLinkedWasm := Def.taskDyn {
      val exportsRef = LocalProject(exportsProjectId(thisProject.value.id))
      Def.task {
        (exportsRef / Compile / fullLinkJS).value
        (exportsRef / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value / "main.wasm"
      }
    }.value,
    Compile / resourceGenerators += Def.task {
      val dst = (Compile / resourceManaged).value / "wasm-isolated" / "main.wasm"
      IO.copyFile(wasmIsolatedLinkedWasm.value, dst)
      Seq(dst)
    }.taskValue,
  )

  /** %% で書いた依存を、Scala.js 用の artifact (_sjs1_<Scala のバージョン>) に解決する */
  private def forScalaJS(m: ModuleID): ModuleID = m.crossVersion match {
    case b: librarymanagement.Binary if b.prefix.isEmpty => m.cross(ScalaJSCrossVersion.binary)
    case _ => m
  }

  override def derivedProjects(proj: ProjectDefinition[_]): Seq[Project] = {
    val app = LocalProject(proj.id)
    val base = proj.base / "target" / "wasm-isolated"

    val blocks = Project(blocksProjectId(proj.id), base / "blocks")
      .enablePlugins(ScalaJSPlugin)
      .settings(
        scalaVersion := (app / wasmIsolatedScalaVersion).value,
        scalacOptions += "-Wconf:any:s", // 生成したソースの警告は、利用者には直せない
        libraryDependencies ++= (app / wasmIsolatedLibraryDependencies).value.map(forScalaJS),
        Compile / unmanagedSourceDirectories ++= (app / wasmIsolatedSharedSourceDirectories).value,
        Compile / sourceGenerators += Def.task {
          (app / Compile / compile).value // app をコンパイルすると、マクロがソースを書き出す
          ((app / wasmIsolatedBlocksDirectory).value / "blocks" ** "*.scala").get
        }.taskValue,
        publish / skip := true,
      )

    val exports = Project(exportsProjectId(proj.id), base / "exports")
      .enablePlugins(ScalaJSPlugin)
      .dependsOn(blocks)
      .settings(
        scalaVersion := BuildInfo.exportsScalaVersion,
        scalacOptions += "-Ytasty-reader", // Scala 3 でコンパイルしたブロックを読む
        libraryDependencies += (BuildInfo.organization % "scala-wasm-isolated-exports" % BuildInfo.version)
          .cross(ScalaJSCrossVersion.binary),
        scalaJSLinkerConfig ~= (_.withESFeatures(_.withUseWebAssembly(true)).withModuleKind(ModuleKind.WasmModule)),
        Compile / sourceGenerators += Def.task {
          (app / Compile / compile).value
          ((app / wasmIsolatedBlocksDirectory).value / "exports" ** "*.scala").get
        }.taskValue,
        publish / skip := true,
      )

    Seq(blocks, exports)
  }
}
