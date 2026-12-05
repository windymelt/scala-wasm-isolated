package bench

import scala.compiletime.testing.typeCheckErrors
import dev.capslock.wasmisolated.*

def helper(x: Int): Int = x + 1


/** A type with neither a borer Encoder nor a Decoder */
final class Secret(val value: Int)

/** Shows the compile errors reported by the macro (sbt "demo/runMain bench.errors") */
@main def errors(): Unit =
  val rnd = new java.util.Random(1)
  val secret = Secret(42)
  var total = 0
  val buf = Array(1, 2, 3)
  val cases = Seq(
    "Outer Java object" -> typeCheckErrors("wasmIsolated { rnd.nextInt() }"),
    "Type without a codec" -> typeCheckErrors("wasmIsolated { secret.value }"),
    "Outer method" -> typeCheckErrors("wasmIsolated { helper(1) }"),
    "Assignment to an outer variable" -> typeCheckErrors("wasmIsolated { total = 1; total }"),
    "Update of an outer array" -> typeCheckErrors("wasmIsolated { buf(0) = 9; buf(0) }"),
    "this" -> typeCheckErrors("class A { def f(): Int = wasmIsolated { this.hashCode() } }"),
    "Result type without a codec" -> typeCheckErrors("wasmIsolated { new java.util.Random(1) }"),
  )
  for (label, errs) <- cases do
    println(s"$label: ${errs.map(_.message.linesIterator.next()).mkString(" / ")}")
