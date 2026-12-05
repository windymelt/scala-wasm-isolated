package dev.capslock.wasmisolated.sbtplugin

import org.scalajs.linker.interface.ModuleKind
import org.scalajs.sbtplugin.ScalaJSPlugin
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport._
import sbt.Keys._
import sbt._
import sbtcompat.PluginCompat._ // Def.uncached on sbt 1.x (sbt 2.x has it natively)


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

  override def projectSettings: Seq[Setting[?]] =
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
      // These tasks have side effects (linking, copying and running the macro), so sbt 2 must not restore them from its cache
      wasmIsolatedLinkedWasm := Def.taskDyn {
        val exportsRef = LocalProject(exportsProjectId(thisProject.value.id))
        Def.task {
          Def.uncached {
            (exportsRef / Compile / fullLinkJS).value
            (exportsRef / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value / "main.wasm"
          }
        }
      }.value,
      Compile / resourceGenerators += Def.task {
        Def.uncached {
          val dst = (Compile / resourceManaged).value / "wasm-isolated" / "main.wasm"
          IO.copyFile(wasmIsolatedLinkedWasm.value, dst)
          Seq(dst)
        }
      }.taskValue,
    )

  override def derivedProjects(proj: ProjectDefinition[?]): Seq[Project] = {
    val app = LocalProject(proj.id)
    val base = proj.base / "target" / "wasm-isolated"

    val blocks = Project(blocksProjectId(proj.id), base / "blocks")
      .enablePlugins(ScalaJSPlugin)
      .settings(
        scalaVersion := (app / wasmIsolatedScalaVersion).value,
        scalacOptions += "-Wconf:any:s", // Users cannot fix warnings in generated sources
        // Resolves %% to the Scala.js artifacts (_sjs1_<Scala binary version>)
        libraryDependencies ++= (app / wasmIsolatedLibraryDependencies).value.map(ScalaJSCompat.forScalaJS),
        Compile / unmanagedSourceDirectories ++= (app / wasmIsolatedSharedSourceDirectories).value,
        Compile / sourceGenerators += Def.task {
          Def.uncached {
            (app / Compile / compile).value // Compiling app makes the macro write the sources
            ((app / wasmIsolatedBlocksDirectory).value / "blocks" ** "*.scala").get()
          }
        }.taskValue,
        publish / skip := true,
      )

    val exports = Project(exportsProjectId(proj.id), base / "exports")
      .enablePlugins(ScalaJSPlugin)
      .dependsOn(ClasspathDependency(LocalProject(blocks.id), None))
      .settings(
        scalaVersion := BuildInfo.exportsScalaVersion,
        scalacOptions += "-Ytasty-reader", // Reads the blocks compiled with Scala 3
        libraryDependencies += ScalaJSCompat.forScalaJS(
          BuildInfo.organization %% "scala-wasm-isolated-exports" % BuildInfo.version
        ),
        scalaJSLinkerConfig ~= (_.withESFeatures(_.withUseWebAssembly(true)).withModuleKind(ModuleKind.WasmModule)),
        Compile / sourceGenerators += Def.task {
          Def.uncached {
            (app / Compile / compile).value
            ((app / wasmIsolatedBlocksDirectory).value / "exports" ** "*.scala").get()
          }
        }.taskValue,
        publish / skip := true,
      )

    Seq(blocks, exports)
  }
}
