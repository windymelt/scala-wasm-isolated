// ルートで publishLocal した sbt-wasm-isolated を使う (README を参照)
addSbtPlugin("dev.capslock" % "sbt-wasm-isolated" % sys.props.getOrElse("wasmIsolated.version", "0.1.0-SNAPSHOT"))
