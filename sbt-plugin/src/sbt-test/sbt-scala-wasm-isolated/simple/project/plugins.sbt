sys.props.get("plugin.version") match {
  case Some(v) => addSbtPlugin("dev.capslock" % "sbt-scala-wasm-isolated" % v)
  case None => sys.error("plugin.version を -D で渡してください")
}
