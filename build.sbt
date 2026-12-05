// Libraries and sbt plugin of scala-wasm-isolated
//
//   core      (JVM, Scala 3)        : the wasmIsolated macro and the runtime that runs main.wasm on GraalWasm
//   exports   (Scala.js, Scala 2.13): @WasmExport entry points for passing arrays between the JVM and Wasm (Alloc, Batch)
//   packing/  (source only)         : packing of arrays into Array[Long], compiled by both core and exports
//   plugin    (sbt 1.x and 2.x)     : adds derived projects that link the blocks into main.wasm to the user's project
//
// An example application is in example/ (a separate build).

inThisBuild(List(
  organization := "dev.capslock",
  homepage := Some(uri("https://github.com/windymelt/scala-wasm-isolated")),
  licenses := List("BSD-3-Clause" -> uri("https://spdx.org/licenses/BSD-3-Clause.html")),
  developers := List(Developer("windymelt", "Windymelt", "windymelt@capslock.dev", uri("https://github.com/windymelt"))),
  scmInfo := Some(ScmInfo(
    uri("https://github.com/windymelt/scala-wasm-isolated"),
    "scm:git:https://github.com/windymelt/scala-wasm-isolated.git",
    Some("scm:git:git@github.com:windymelt/scala-wasm-isolated.git"),
  )),
  versionScheme := Some("early-semver"),
  // scalafix (OrganizeImports) needs SemanticDB and unused-import warnings
  semanticdbEnabled := true,
  semanticdbVersion := scalafixSemanticdb.revision, // used only by the Scala 2 projects
))

/** scalafix's OrganizeImports removes the imports that the compiler reports as unused */
lazy val unusedImports = Seq(
  scalacOptions += (if (scalaBinaryVersion.value == "2.12") "-Ywarn-unused:imports" else "-Wunused:imports"),
  scalafixConfig := {
    if (scalaBinaryVersion.value == "3") None
    else Some((ThisBuild / baseDirectory).value / ".scalafix-scala2.conf")
  },
)

/** Scala 3 version for compiling core. Compiling with the LTS lets users on any Scala 3 from the LTS onward use it */
val scala3Lts = "3.3.9"
/** Default Scala 3 version for compiling the blocks with Scala.js. From 3.8 on, the standard library is scala-library 3.x, which the 2.13 entry points cannot read, so this stays on 3.7 */
val scala3ForWasm = "3.7.4"
/** Scala 2.13 version that processes @WasmExport */
val scala213 = "2.13.18"
/** Packing of arrays into Array[Long], compiled by both core and exports (see LongPacking) */
lazy val packingSources = Compile / unmanagedSourceDirectories +=
  (ThisBuild / baseDirectory).value / "packing" / "src" / "main" / "scala"

/** Scala versions of sbt 2.x and sbt 1.x, which compile the plugin */
val scala3ForSbt2 = "3.9.0"
val scala212 = "2.12.20"
val graalVersion = "25.6.5.1"
/** CBOR codec. Published for both the JVM and Scala.js, and built with Scala 3.3 */
val borerVersion = "1.19.0"

lazy val root = project.in(file("."))
  .aggregate(core, exports)
  .aggregate(plugin.projectRefs*)
  .settings(
    name := "scala-wasm-isolated-root",
    publish / skip := true,
  )

/** The macro and the runtime */
lazy val core = project
  .settings(unusedImports)
  .settings(
    name := "scala-wasm-isolated-core",
    scalaVersion := scala3Lts,
    packingSources,
    libraryDependencies ++= Seq(
      "org.graalvm.polyglot" % "polyglot" % graalVersion,
      // GraalWasm itself. These are the jars that the POM-only artifacts org.graalvm.polyglot:wasm and
      // wasm-isolate-community list. sbt writes POM-only dependencies into <dependencyManagement> of the
      // published POM, so users would not get them; depend on the jars directly instead.
      "org.graalvm.wasm" % "wasm-language" % graalVersion,
      "org.graalvm.truffle" % "truffle-runtime" % graalVersion,
      // Native images of GraalWasm, required for a separate heap (SandboxPolicy.ISOLATED and UNTRUSTED).
      // GraalVM loads the one for the platform it runs on
      "org.graalvm.wasm" % "wasm-isolate-linux-amd64-community" % graalVersion,
      "org.graalvm.wasm" % "wasm-isolate-linux-aarch64-community" % graalVersion,
      "org.graalvm.wasm" % "wasm-isolate-darwin-aarch64-community" % graalVersion,
      "org.graalvm.wasm" % "wasm-isolate-windows-amd64-community" % graalVersion,
      // Values that are neither numbers nor arrays of numbers cross the boundary as CBOR bytes
      "io.bullet" %% "borer-core" % borerVersion,
      "org.scalameta" %% "munit-scalacheck" % "1.3.1" % Test,
    ),
  )

/** Entry points on the Wasm side. Written in Scala 2.13, because Scala 3 does not process @WasmExport */
lazy val exports = project
  .enablePlugins(ScalaJSPlugin)
  .settings(unusedImports)
  .settings(
    name := "scala-wasm-isolated-exports",
    scalaVersion := scala213,
    packingSources,
  )

/** The sbt plugin. Cross-built for sbt 1.x (Scala 2.12) and sbt 2.x (Scala 3) */
lazy val plugin = projectMatrix.in(file("sbt-plugin"))
  .enablePlugins(SbtPlugin)
  .jvmPlatform(scalaVersions = Seq(scala3ForSbt2, scala212))
  .settings(unusedImports)
  .settings(
    name := "sbt-scala-wasm-isolated",
    // On sbt 2.x the import of sbtcompat.PluginCompat._ is unused, but the sbt 1.x build needs it
    scalacOptions -= "-Wunused:imports",
    // Lets Scala 2.12 read the Scala 3 syntax that both builds share, such as the wildcard type `?`
    scalacOptions ++= (if (scalaBinaryVersion.value == "2.12") Seq("-Xsource:3") else Nil),
    scalafixConfig := {
      if (scalaBinaryVersion.value == "3") Some((ThisBuild / baseDirectory).value / ".scalafix-sbt2-plugin.conf")
      else scalafixConfig.value
    },
    addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0"),
    addSbtPlugin("com.github.sbt" % "sbt2-compat" % "0.2.0"),
    // The oldest sbt versions the plugin supports (sbt2-compat requires sbt 1.9.0 or later)
    pluginCrossBuild / sbtVersion := (scalaBinaryVersion.value match {
      case "2.12" => "1.9.0"
      case _      => "2.1.2"
    }),
    // The scripted tests run on the current sbt of each major version
    scriptedSbt := (scalaBinaryVersion.value match {
      case "2.12" => "1.11.7"
      case _      => "2.1.2"
    }),
    // Embed at build time the versions of the dependencies that the plugin adds to the user's project
    Compile / sourceGenerators += Def.task {
      val file = (Compile / sourceManaged).value / "dev" / "capslock" / "wasmisolated" / "sbtplugin" / "BuildInfo.scala"
      IO.write(file,
        s"""|package dev.capslock.wasmisolated.sbtplugin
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
    // The scripted tests read core and exports of the same version from ~/.ivy2/local
    scriptedDependencies := scriptedDependencies.dependsOn(core / publishLocal, exports / publishLocal).value,
  )
