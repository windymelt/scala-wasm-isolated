package dev.capslock.wasmisolated.sbtplugin

import sbt._


/** sbt 2.x: %% already resolves to the artifact of the project's platform (Scala Native), so nothing is added */
private[sbtplugin] object ScalaNativeCompat {
  def forNative(m: ModuleID): ModuleID = m
}
