package dev.capslock.wasmisolated.sbtplugin

import sbt.Keys._
import sbt._

import scala.scalanative.sbtplugin.ScalaNativePlugin
import scala.scalanative.sbtplugin.ScalaNativePlugin.autoImport._


/** Settings for a Scala Native project that uses wasmIsolated. Enabled automatically together with
 *  WasmIsolatedPlugin and ScalaNativePlugin.
 *
 *  On Scala Native, the runtime runs main.wasm on Wasmtime through its C API. The plugin uses the Scala Native
 *  artifact of scala-wasm-isolated-core and embeds main.wasm in the executable. The executable links libwasmtime.
 */
object WasmIsolatedNativePlugin extends AutoPlugin {
  override def requires = WasmIsolatedPlugin && ScalaNativePlugin
  override def trigger = allRequirements

  object autoImport {
    val wasmIsolatedWasmtimeLibraryDirectory = settingKey[Option[File]](
      "Directory that contains libwasmtime (the lib directory of Wasmtime's C API release). " +
        "When set, the executable is linked against it and finds it at run time. When unset, the linker searches its default paths"
    )
  }
  import autoImport._

  override def projectSettings: Seq[Setting[?]] =
    Seq(
      wasmIsolatedWasmtimeLibraryDirectory := None,
      libraryDependencies := libraryDependencies.value.map { m =>
        if (m.organization == BuildInfo.organization
          && m.name == "scala-wasm-isolated-core") ScalaNativeCompat.forNative(m)
        else m
      },
      nativeConfig := {
        val config = nativeConfig.value.withEmbedResources(true) // main.wasm is read as a resource
        wasmIsolatedWasmtimeLibraryDirectory.value match {
          case Some(dir) =>
            val path = dir.getAbsolutePath
            config.withLinkingOptions(config.linkingOptions ++ Seq(s"-L$path", s"-Wl,-rpath,$path"))
          case None => config
        }
      },
    )
}
