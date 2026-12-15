package dev.capslock.wasmisolated.sbtplugin

import sbt._

import scala.scalanative.sbtplugin.ScalaNativeCrossVersion


/** sbt 1.x: %% appends only the Scala binary version, so the Scala Native suffix (_native0.5) is added here */
private[sbtplugin] object ScalaNativeCompat {
  def forNative(m: ModuleID): ModuleID =
    m.crossVersion match {
      case b: librarymanagement.Binary if b.prefix.isEmpty => m.cross(ScalaNativeCrossVersion.binary)
      case _                                               => m
    }
}
