package dev.capslock.wasmisolated.sbtplugin

import org.scalajs.sbtplugin.ScalaJSCrossVersion
import sbt._


/** sbt 1.x: %% appends only the Scala binary version, so the Scala.js suffix (_sjs1) is added here */
private[sbtplugin] object ScalaJSCompat {
  def forScalaJS(m: ModuleID): ModuleID =
    m.crossVersion match {
      case b: librarymanagement.Binary if b.prefix.isEmpty => m.cross(ScalaJSCrossVersion.binary)
      case _                                               => m
    }
}
