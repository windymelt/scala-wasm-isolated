package dev.capslock.wasmisolated.sbtplugin

import sbt._


/** sbt 2.x: %% already appends the platform suffix (_sjs1) in a Scala.js project, so the module stays as it is */
private[sbtplugin] object ScalaJSCompat {
  def forScalaJS(m: ModuleID): ModuleID = m
}
