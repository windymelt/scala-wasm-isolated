# scala-wasm-isolated

scala-wasm-isolated provides `wasmIsolated`, a macro that compiles a Scala 3 block to WebAssembly at compile time and runs it at run time in a sandbox separate from the program's own heap: GraalWasm on the JVM, and Wasmtime on Scala Native.
You can put time and memory limits on each run of a block. scala-wasm-isolated stops only the block that exceeds its limits, and the program keeps running.

```scala
import dev.capslock.wasmisolated.*
import scala.concurrent.duration.*

given Limits = Limits(timeout = 500.millis, maxHeap = "32MB")

val n = 32L
val r = wasmIsolated {
  def fib(k: Long): Long = if (k < 2) k else fib(k - 1) + fib(k - 2)
  fib(n)   // the outer n is captured as a value
}
```

## Artifacts

scala-wasm-isolated consists of the following artifacts.

| Artifact | Target | Contents |
|---|---|---|
| `dev.capslock %%% scala-wasm-isolated-core` | JVM and Scala Native 0.5, Scala 3 (3.3.9 or later) | The `wasmIsolated` macro and the runtime that runs `main.wasm`: on GraalWasm on the JVM, and on Wasmtime on Scala Native. |
| `dev.capslock %%% scala-wasm-isolated-exports` | Scala.js, Scala 2.13 | `@WasmExport` entry points for passing arrays from the JVM to Wasm. |
| `dev.capslock % sbt-scala-wasm-isolated` | sbt 1.x (1.9.0 or later) and sbt 2.x | An sbt plugin that adds derived projects that link the blocks into `main.wasm`. |

Usually you add only the sbt plugin. The plugin adds the other two artifacts and sbt-scalajs 1.23.0 as dependencies.

## Usage

Add the plugin to `project/plugins.sbt`.

```scala
addSbtPlugin("dev.capslock" % "sbt-scala-wasm-isolated" % "<version>")
```

Enable `WasmIsolatedPlugin` on the project that uses `wasmIsolated`.

```scala
lazy val app = project
  .enablePlugins(WasmIsolatedPlugin)
  .settings(
    scalaVersion := "3.10.1",
    // Directories compiled for both the JVM and Wasm, for passing case classes and other values as CBOR
    wasmIsolatedSharedSourceDirectories += (ThisBuild / baseDirectory).value / "shared" / "src" / "main" / "scala",
    libraryDependencies += "io.bullet" %% "borer-derivation" % "1.19.0",
    fork := true,
  )
```

For the project where it is enabled (`<app>` below), the plugin does the following:

- Adds `scala-wasm-isolated-core` to the dependencies of `<app>`.
- Adds the derived projects `<app>-wasm-blocks` and `<app>-wasm-exports`, with their base directories under `<app>/target/wasm-isolated/`.
- Puts the `main.wasm` linked by `<app>-wasm-exports` at `wasm-isolated/main.wasm` on the classpath of `<app>`.

`<app>/compile` makes the macro write the sources of the blocks. `<app>/run` and `<app>/test` compile and link the blocks and pick up `main.wasm`. You use the usual sbt commands.

### Settings

The plugin defines the following settings.

| Key | Default | Description |
|---|---|---|
| `wasmIsolatedSharedSourceDirectories` | Empty. | Source directories compiled for both the JVM and Wasm. Their paths must contain a directory named `shared`. |
| `wasmIsolatedScalaVersion` | `3.7.4` | Scala 3 version used to compile the blocks with Scala.js. |
| `wasmIsolatedLibraryDependencies` | `borer-core` and `borer-derivation` 1.19.0. | Libraries used by the blocks. The plugin resolves dependencies written with `%%` to their Scala.js artifacts (`_sjs1_3`). |
| `wasmIsolatedBlocksDirectory` | `<app>/target/wasm-blocks` | Directory where the macro writes the sources of the blocks. |
| `wasmIsolatedLinkedWasm` | (task) | The `main.wasm` linked from the blocks. |

### Scala Native

On Scala Native, scala-wasm-isolated runs `main.wasm` on [Wasmtime](https://wasmtime.dev/) through its C API. Wasmtime 48.0.11 has been tested.

To use it, enable `ScalaNativePlugin` (sbt-scala-native 0.5) together with `WasmIsolatedPlugin`. The plugin then also enables `WasmIsolatedNativePlugin`, which does the following:

- Uses the Scala Native artifact of `scala-wasm-isolated-core` (`_native0.5_3`).
- Embeds `main.wasm` in the executable (`nativeConfig.embedResources`).
- Links the executable against `libwasmtime`.

The user provides `libwasmtime`. Download the C API release for the platform (for example, `wasmtime-v48.0.11-x86_64-linux-c-api.tar.xz` from [the Wasmtime releases](https://github.com/bytecodealliance/wasmtime/releases)) and set its `lib` directory in `wasmIsolatedWasmtimeLibraryDirectory`. The plugin passes the directory to the linker and records it in the executable as the run-time search path (`-rpath`). Without the setting, the linker and the dynamic loader search their default paths.

```scala
lazy val app = project
  .enablePlugins(ScalaNativePlugin, WasmIsolatedPlugin)
  .settings(
    scalaVersion := "3.10.1",
    wasmIsolatedWasmtimeLibraryDirectory := Some(file("/opt/wasmtime-v48.0.11-x86_64-linux-c-api/lib")),
  )
```

| Key | Default | Description |
|---|---|---|
| `wasmIsolatedWasmtimeLibraryDirectory` | `None` | The directory that contains `libwasmtime`. |

## Example

`example/` is an example application using scala-wasm-isolated (a separate build). See [example/README.md](example/README.md) for how to run it and for measurement results.

## Development

The root build uses sbt 2.x. It compiles the libraries and the plugin. It cross-builds `core` for the JVM (the project `core`) and Scala Native (the project `coreNative`), and the plugin for sbt 2.x (the project `plugin`, Scala 3) and sbt 1.x (the project `plugin2_12`, Scala 2.12). The scripted tests run `publishLocal` for `core` and `exports`, then run blocks in the test builds under `sbt-plugin/src/sbt-test/`: `simple` on the JVM and `native` on Scala Native. `plugin/scripted` runs the test builds on sbt 2.1.2, and `plugin2_12/scripted` runs them on sbt 1.11.7.

The Scala Native builds need clang and the Wasmtime C API. Set the environment variable `WASMTIME_LIB_DIR` to the `lib` directory of the C API release; the build passes it to the `native` test build.

```sh
sbt "compile; test"
WASMTIME_LIB_DIR=/path/to/wasmtime-v48.0.11-x86_64-linux-c-api/lib sbt "plugin/scripted; plugin2_12/scripted"
```

sbt 2.x reuses a running sbt server, which keeps the environment it started with. If the server started without `WASMTIME_LIB_DIR`, stop it with `sbt shutdown` first.

[scruff](https://github.com/eed3si9n/scruff) formats and lints the Scala sources, including those under `example/`. scalafix organizes the imports of the root build. CI fails if either one would change a file.

```sh
scruff format && sbt scalafixAll                           # rewrite the files
scruff format --check && scruff check && sbt 'scalafixAll --check'
```

CI (`.github/workflows/ci.yml`) runs these checks, then installs the Wasmtime C API and compiles and runs the tests and both scripted tests on JDK 21 and JDK 25.

sbt-dynver derives the version from git tags. On a push to `main`, sbt-ci-release publishes a snapshot. On a push of a signed tag starting with `v`, it publishes that version to Maven Central (Central Portal) and then creates a GitHub Release with generated release notes. Publishing requires the CI secrets `PGP_PASSPHRASE`, `PGP_SECRET`, `SONATYPE_USERNAME` and `SONATYPE_PASSWORD`.

Tested on JDK 21 and JDK 24.0.1. A GraalVM JDK is not required; GraalWasm comes in as a Maven dependency.

## How it works

| Stage | Who | What |
|---|---|---|
| Compile time | The macro (`core/src/main/scala/dev/capslock/wasmisolated/wasmIsolated.scala`) | Inspects the variables the block uses from outside. It reports errors for values other than numbers, arrays of numbers and values whose types have a borer Encoder and Decoder, and for outer methods, `this`, assignments to outer variables and updates to elements of outer arrays. It writes two sources and replaces the block with a call to `WasmRuntime.call("blk_<hash>", limits, n)`. |
| Build (1) | The `<app>-wasm-blocks` project added by the plugin (Scala.js 1.23.0, Scala 3.7.4) | Compiles the sources in `<app>/target/wasm-blocks/blocks/`, where each block is a Scala 3 function such as `def run(n: Long): Long`. |
| Build (2) | The `<app>-wasm-exports` project added by the plugin (Scala.js 1.23.0, Scala 2.13.18, `-Ytasty-reader`) | Compiles the entry points in `<app>/target/wasm-blocks/exports/`, which only call (1) and carry `@WasmExport`, and links them into `main.wasm` with `ModuleKind.WasmModule`. The plugin puts it at `wasm-isolated/main.wasm` in the resources of `<app>`. |
| Run time (JVM) | `WasmRuntime` (GraalVM Polyglot 25.6.5.1) | Runs `main.wasm` on a separate heap (`SandboxPolicy.ISOLATED`). It stops timeouts with `Context.interrupt` and memory exhaustion with `sandbox.MaxHeapMemory`. It discards a stopped instance and creates a new one. |
| Run time (Scala Native) | `WasmRuntime` (Wasmtime C API) | Runs `main.wasm` in a Wasmtime store with the GC and exception-handling proposals enabled. It stops timeouts with epoch interruption (a thread advances the epoch every 10 ms) and memory exhaustion with the store's memory limit, which also covers the GC heap. It discards a stopped store and creates a new one. |

For arrays, `WasmRuntime` first has Wasm create an array with `wasmIsolated_alloc_Int` and friends in `exports/src/main/scala/dev/capslock/wasmisolated/exports/Alloc.scala`, writes the elements, and then passes it as an argument, because GraalWasm cannot take a JVM `int[]` directly. It copies a returned Wasm array into a JVM array with `Value.as(int[].class)`. To the user, it looks like passing and receiving an ordinary `Array[Int]`.

```scala
def evens(xs: Array[Int]): Array[Int] =
  wasmIsolated:
    xs.filter(_ % 2 == 0).map(_ * 10)

evens(Array(1, 2, 3, 4, 5, 6))  // Array(20, 40, 60)
```

Values that are neither numbers nor arrays of numbers are encoded as CBOR with [borer](https://github.com/sirthias/borer) and passed as `Array[Byte]`. The macro checks on the JVM side that an `Encoder` and a `Decoder` exist, and adds `Cbor.decode` and `Cbor.encode` around the block on the Wasm side. borer handles `String`, `List`, `Option` and `Map` out of the box. For a case class, add `derives Codec` and put it in a directory compiled for both the JVM and Wasm (`wasmIsolatedSharedSourceDirectories`).

```scala
// example/shared/src/main/scala/shop/Order.scala
final case class Item(name: String, unitPrice: Int, quantity: Int) derives Codec
final case class Order(customer: String, items: List[Item], coupon: Option[String]) derives Codec
final case class Receipt(lines: List[String], total: Int, discount: Int) derives Codec

// example/demo/src/main/scala/Demo.scala
def checkout(order: Order): Receipt =
  wasmIsolated:
    import shop.Receipt // The block does not inherit the caller's imports
    val lines = order.items.map(i => s"${i.name} x${i.quantity} = ${i.unitPrice * i.quantity}")
    val subtotal = order.items.map(i => i.unitPrice * i.quantity).sum
    val discount = if order.coupon.contains("BEER10") then subtotal / 10 else 0
    Receipt(lines, subtotal - discount, discount)
```

The generated block:

```scala
object Blk_<hash>:
  def run(order__cbor: Array[Byte]): Array[Byte] = {
    val order: shop.Order = io.bullet.borer.Cbor.decode(order__cbor).to[shop.Order].value
    val result__cbor: shop.Receipt = {
      import shop.Receipt
      ...
      Receipt(lines, subtotal - discount, discount)
    }
    io.bullet.borer.Cbor.encode(result__cbor).toByteArray
  }
```

The name of a block is a hash of its source and parameter types, so blocks with the same content share one function.

Only the entry points are written in Scala 2.13, because the Scala 3 compiler does not process `@WasmExport` and produces empty output ([docs/HANDOFF.md in scalajs-wasm-module-exercise](https://github.com/windymelt/scalajs-wasm-module-exercise/blob/main/docs/HANDOFF.md)). The blocks themselves are compiled with Scala 3, so they can use `if ... then`, `while ... do`, the indented syntax after `wasmIsolated:`, and `enum` and `extension` inside the block (`sbt "demo/runMain bench.syntax"` in the example).

An example of the generated sources:

```scala
// blocks/blk_1a33082bde25.scala (Scala 3)
object Blk_1a33082bde25:
  def run(n: Long): Long = {
    def fib(k: Long): Long = if k < 2 then k else fib(k - 1) + fib(k - 2)
    fib(n)
  }

// exports/blk_1a33082bde25.scala (Scala 2.13)
object Blk_1a33082bde25 {
  @WasmExport("blk_1a33082bde25")
  def run(n: Long): Long = dev.capslock.wasmisolated.blocks.Blk_1a33082bde25.run(n)
}
```

## Limitations

- The Scala code in blocks is compiled with Scala 3.7.4 by default (`wasmIsolatedScalaVersion`). The Scala 3 on the Scala.js side cannot be newer than 3.7 because of the standard library: from 3.8 on, it is `scala-library 3.x`, which the 2.13 entry points cannot read.
- The macro copies the source of the block as text, so the block does not inherit the caller's `import`s. Import what you use inside the block.
- A block can capture `Int` / `Long` / `Float` / `Double` values, arrays of numbers from `Array[Byte]` to `Array[Double]`, and values whose types have a borer `Encoder` and `Decoder`. It can return those and `Unit`.
- Put the types passed as CBOR, and the outer definitions used from blocks, in sources whose paths contain a directory named `shared`. The macro uses this to decide that a definition also exists on the Wasm side. Types elsewhere pass the macro but fail to compile in `<app>-wasm-blocks`. The plugin adds the directories in `wasmIsolatedSharedSourceDirectories` to the sources of both the JVM and Wasm.
- Values passed as CBOR are encoded, copied and decoded every time they cross the boundary. This does not suit passing large structures many times.
- Arrays are copied into Wasm. The macro reports an error for updating an outer array with `xs(i) = v`, but misses updates through methods such as `xs.sortInPlace()` (which would not change the outer array anyway).
- Each value that crosses the boundary between the JVM and the separate heap takes about 1 µs. To reduce the number of values, arrays of `Byte`, `Short`, `Int` and `Float` cross as `Array[Long]`, with 8, 4, 2 and 2 elements packed into each `Long`. Arrays of `Long` and `Double` cross one element at a time. With this packing, passing a 368,928-byte `Array[Byte]` took 44-76 ms instead of 293-353 ms, and passing a 1,000,000-element `Array[Int]` took 444-668 ms instead of 808-1,046 ms (2026-12-06, 18-core machine, GraalVM CE 25.6.5.1, ISOLATED). The copy does not count toward the timeout (the timeout stops only the computation of the block). The memory does count toward the heap limit on the Wasm side.
- Standard library features that depend on JavaScript, such as `Math.sin` and `println`, cause link errors. You can trace such an error from the generated `Blk_<hash>`.
- After you delete or change a block, the old generated files remain until `<app>/clean`. Usually this only adds unused functions, but if an old block uses something that cannot be linked into Wasm (such as regular expressions), linking fails (this actually happened). In that case, run `sbt <app>/clean`.
- The macro hard-codes the output directory of the block sources as `target/wasm-blocks` next to the `src` directory of the calling source, because the API for reading `-Xmacro-settings` is still experimental in Scala 3.10.1. The plugin's `wasmIsolatedBlocksDirectory` points to the same `<app>/target/wasm-blocks` by default.
- On the JVM, each run of a block registers a timer on another thread. With fine-grained calls, this accounts for most of the fixed cost.
- On Scala Native, the time limit is checked in steps of 10 ms, so a block can run up to about 10 ms longer than `timeout`. Arrays cross the boundary one element at a time, without the packing used on the JVM.
- On Scala Native, the prebuilt Wasmtime C API collects garbage with reference counting (DRC), which does not reclaim cycles of objects. A block that builds cyclic structures, such as a graph with links in both directions, leaks their memory until scala-wasm-isolated discards the store, which it does only when a run fails or the limits change. Such a block can reach the memory limit after many runs. The blocks in `example/` leave no cyclic garbage.
