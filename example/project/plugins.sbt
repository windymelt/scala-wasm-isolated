// Uses sbt-scala-wasm-isolated published with publishLocal from the root build (see README)
addSbtPlugin("dev.capslock" % "sbt-scala-wasm-isolated" % sys.props.getOrElse("wasmIsolated.version", "0.1.0-SNAPSHOT"))
