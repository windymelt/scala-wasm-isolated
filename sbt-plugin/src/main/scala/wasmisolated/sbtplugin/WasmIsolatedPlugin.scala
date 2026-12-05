package wasmisolated.sbtplugin

import org.scalajs.linker.interface.ModuleKind
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport._
import org.scalajs.sbtplugin.{ ScalaJSCrossVersion, ScalaJSPlugin }
import sbt.Keys._
import sbt._


/** Enable this plugin on a project that uses wasmIsolated.
 *
 *  For the enabled project (called app here), the plugin adds two derived projects:
 *
 *    - app-wasm-blocks  (Scala.js, Scala 3): compiles the blocks written out by the macro, as Scala 3 code
 *    - app-wasm-exports (Scala.js, Scala 2.13): compiles the @WasmExport entry points for the blocks and links them into main.wasm
 *
 *  The plugin adds scala-wasm-isolated-core to the dependencies of app, and puts the linked main.wasm
 *  at wasm-isolated/main.wasm on its classpath.
 */
object WasmIsolatedPlugin extends AutoPlugin {
  override def requires = plugins.JvmPlugin
  override def trigger = noTrigger

  object autoImport {
    val wasmIsolatedSharedSourceDirectories = settingKey[Seq[File]](
      "Source directories compiled for both the JVM and Wasm. Their paths must contain a directory named shared"
    )

    val wasmIsolatedScalaVersion = settingKey[String]("Scala 3 version used to compile the blocks with Scala.js")

    val wasmIsolatedLibraryDependencies = settingKey[Seq[ModuleID]](
      "Libraries used by the blocks. Dependencies written with %% are resolved to their Scala.js artifacts"
    )

    val wasmIsolatedBlocksDirectory = settingKey[File]("Directory where the macro writes the sources of the blocks")
    val wasmIsolatedLinkedWasm = taskKey[File]("main.wasm linked from the blocks")
  }
  import autoImport._

  def blocksProjectId(appId: String): String = s"$appId-wasm-blocks"
  def exportsProjectId(appId: String): String = s"$appId-wasm-exports"

  override def projectSettings: Seq[Setting[_]] =
    Seq(
      libraryDependencies += BuildInfo.organization %% "scala-wasm-isolated-core" % BuildInfo.version,
      wasmIsolatedSharedSourceDirectories := Nil,
      wasmIsolatedScalaVersion := BuildInfo.blocksScalaVersion,
      wasmIsolatedLibraryDependencies := Seq(
        "io.bullet" %% "borer-core" % BuildInfo.borerVersion,
        "io.bullet" %% "borer-derivation" % BuildInfo.borerVersion,
      ),
      // The macro writes to target/wasm-blocks next to the src directory that contains the calling source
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

  /** Resolves a dependency written with %% to its Scala.js artifact (_sjs1_<Scala binary version>) */
  private def forScalaJS(m: ModuleID): ModuleID =
    m.crossVersion match {
      case b: librarymanagement.Binary if b.prefix.isEmpty => m.cross(ScalaJSCrossVersion.binary)
      case _                                               => m
    }

  override def derivedProjects(proj: ProjectDefinition[_]): Seq[Project] = {
    val app = LocalProject(proj.id)
    val base = proj.base / "target" / "wasm-isolated"

    val blocks = Project(blocksProjectId(proj.id), base / "blocks")
      .enablePlugins(ScalaJSPlugin)
      .settings(
        scalaVersion := (app / wasmIsolatedScalaVersion).value,
        scalacOptions += "-Wconf:any:s", // Users cannot fix warnings in generated sources
        libraryDependencies ++= (app / wasmIsolatedLibraryDependencies).value.map(forScalaJS),
        Compile / unmanagedSourceDirectories ++= (app / wasmIsolatedSharedSourceDirectories).value,
        Compile / sourceGenerators += Def.task {
          (app / Compile / compile).value // Compiling app makes the macro write the sources
          ((app / wasmIsolatedBlocksDirectory).value / "blocks" ** "*.scala").get
        }.taskValue,
        publish / skip := true,
      )

    val exports = Project(exportsProjectId(proj.id), base / "exports")
      .enablePlugins(ScalaJSPlugin)
      .dependsOn(blocks)
      .settings(
        scalaVersion := BuildInfo.exportsScalaVersion,
        scalacOptions += "-Ytasty-reader", // Reads the blocks compiled with Scala 3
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
