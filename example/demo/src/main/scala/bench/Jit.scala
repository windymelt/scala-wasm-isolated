package bench

import java.io.OutputStream
import org.graalvm.polyglot.*
import org.graalvm.polyglot.io.ByteSequence

/** Runs fib(35) in main.wasm with SandboxPolicy.CONSTRAINED, that is, with GraalWasm on the JVM heap
 *  (sbt "demo/runMain bench.jit").
 *  Compare the result on OpenJDK and on GraalVM to see whether GraalWasm on the JVM heap is JIT-compiled.
 *  wasmIsolated cannot use CONSTRAINED, because Limits.maxHeap needs sandbox.MaxHeapMemory,
 *  which works only with a separate heap, so this calls main.wasm directly.
 */
@main def jit(): Unit =
  // The block of fibWasm in Measure.scala. The macro names it with a hash of its source,
  // so the name changes when the source of the block changes.
  val name = "blk_910daea24a9d"

  val resource = Option(Thread.currentThread.getContextClassLoader.getResourceAsStream("wasm-isolated/main.wasm"))
  require(resource.isDefined, "wasm-isolated/main.wasm is not on the classpath")
  val in = resource.get
  val source = try Source
    .newBuilder("wasm", ByteSequence.create(in.readAllBytes()), "main.wasm")
    .build() finally in.close()

  val context = Context.newBuilder("wasm")
    .sandbox(SandboxPolicy.CONSTRAINED)
    // Keep stderr, where the engine reports whether it can JIT-compile
    .out(OutputStream.nullOutputStream()).err(new java.io.FilterOutputStream(System.err)) // CONSTRAINED rejects System.err itself
    .build()
  try
    val member = Option(context.eval(source).newInstance().getMember("exports").getMember(name))
    require(member.isDefined, s"main.wasm has no $name")
    val f = member.get
    println(s"Java VM: ${System.getProperty("java.vm.name")} ${System.getProperty("java.vm.version")}")
    for round <- 1 to 5 do
      var t = System.nanoTime(); val a = fibJvm(35); val tj = ms(t)
      t = System.nanoTime(); val b = f.execute(Long.box(35L)).asLong(); val tw = ms(t)
      println(s"fib(35) run $round: JVM $tj / GraalWasm CONSTRAINED $tw (values $a, $b)")
  finally context.close()
end jit
