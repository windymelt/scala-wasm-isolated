# scala-wasm-isolated

scala-wasm-isolated は、Scala 3 のブロックをコンパイル時に WebAssembly にし、実行時に JVM のヒープとは別の箱 (GraalWasm) で動かすマクロ `wasmIsolated` を提供する。
利用者は、ブロック 1 回あたりの時間とメモリに上限を付けられる。scala-wasm-isolated は、上限を超えたブロックのみを止め、JVM はそのまま動き続ける。

```scala
import wasmisolated.*
import scala.concurrent.duration.*

given Limits = Limits(timeout = 500.millis, maxHeap = "32MB")

val n = 32L
val r = wasmIsolated {
  def fib(k: Long): Long = if (k < 2) k else fib(k - 1) + fib(k - 2)
  fib(n)   // 外の n は値として持ち込まれる
}
```

## 構成

scala-wasm-isolated は、次の artifact からなる。

| artifact | 対象 | 内容 |
|---|---|---|
| `dev.capslock %% scala-wasm-isolated-core` | JVM、Scala 3 (3.3 以降) | `wasmIsolated` マクロと、`main.wasm` を GraalWasm で動かす実行時ライブラリ。 |
| `dev.capslock %%% scala-wasm-isolated-exports` | Scala.js、Scala 2.13 | JVM から Wasm に配列を渡すための `@WasmExport` の窓口。 |
| `dev.capslock % sbt-scala-wasm-isolated` | sbt 1.x | ブロックを `main.wasm` にリンクする派生プロジェクトを足す sbt プラグイン。 |

利用者は、通常は sbt プラグインのみを追加する。プラグインは、ほかの 2 つの artifact と sbt-scalajs 1.23.0 を依存に加える。

## 使いかた

利用者は、`project/plugins.sbt` にプラグインを追加する。

```scala
addSbtPlugin("dev.capslock" % "sbt-scala-wasm-isolated" % "<バージョン>")
```

利用者は、`wasmIsolated` を使うプロジェクトで `WasmIsolatedPlugin` を有効にする。

```scala
lazy val app = project
  .enablePlugins(WasmIsolatedPlugin)
  .settings(
    scalaVersion := "3.10.1",
    // case class などを CBOR で受け渡す場合に、JVM と Wasm の両方でコンパイルするディレクトリ
    wasmIsolatedSharedSourceDirectories += (ThisBuild / baseDirectory).value / "shared" / "src" / "main" / "scala",
    libraryDependencies += "io.bullet" %% "borer-derivation" % "1.19.0",
    fork := true,
  )
```

プラグインは、有効にしたプロジェクト (以下 `<app>`) に対して、次の処理を行う。

- `<app>` の依存に `scala-wasm-isolated-core` を加える。
- 派生プロジェクト `<app>-wasm-blocks` と `<app>-wasm-exports` を足す。派生プロジェクトの base directory は、`<app>/target/wasm-isolated/` の下に置く。
- `<app>-wasm-exports` がリンクした `main.wasm` を、`<app>` のクラスパスの `wasm-isolated/main.wasm` に置く。

`<app>/compile` は、マクロにブロックのソースを書き出させる。`<app>/run` 及び `<app>/test` は、ブロックのコンパイルとリンクを経て `main.wasm` を取り込む。利用者が実行するコマンドは、通常の sbt のコマンドと同じである。

### 設定キー

プラグインは、次の設定キーを定める。

| キー | 既定値 | 意味 |
|---|---|---|
| `wasmIsolatedSharedSourceDirectories` | 空。 | JVM と Wasm の両方でコンパイルするソースのディレクトリ。パスに `shared` という名前のディレクトリを含める。 |
| `wasmIsolatedScalaVersion` | `3.7.4` | ブロックをコンパイルする Scala.js 側の Scala 3 のバージョン。 |
| `wasmIsolatedLibraryDependencies` | `borer-core` 及び `borer-derivation` 1.19.0。 | ブロックが使うライブラリ。プラグインは、`%%` で書いた依存を Scala.js 用の artifact (`_sjs1_3`) に解決する。 |
| `wasmIsolatedBlocksDirectory` | `<app>/target/wasm-blocks` | マクロがブロックのソースを書き出すディレクトリ。 |
| `wasmIsolatedLinkedWasm` | (タスク) | ブロックをリンクした `main.wasm`。 |

## 利用例

`example/` は、scala-wasm-isolated を使うアプリの例 (別のビルド) である。動かしかたと実測の結果は、[example/README.md](example/README.md) に記録した。

## 開発

ライブラリとプラグインは、ルートのビルドでコンパイルする。`plugin/scripted` は、`core` と `exports` を `publishLocal` してから、`sbt-plugin/src/sbt-test/` のテスト用ビルドでブロックの実行を確かめる。

```sh
sbt compile
sbt plugin/scripted
```

バージョンは、sbt-dynver が git のタグから決める。sbt-ci-release は、`v` で始まるタグの push を受けて Maven Central (Central Portal) に公開する。公開には、CI に `PGP_PASSPHRASE`、`PGP_SECRET`、`SONATYPE_USERNAME` 及び `SONATYPE_PASSWORD` を設定する必要がある。

JDK 21 及び JDK 24.0.1 で確かめた。GraalVM の JDK は不要である。GraalWasm は Maven の依存として入る。

## しくみ

| 段階 | 誰が | 何をする |
|---|---|---|
| コンパイル時 | マクロ (`core/src/main/scala/wasmisolated/wasmIsolated.scala`) | ブロックの外から使っている変数を調べる。数値・数値の配列・borer の Encoder と Decoder がある型の値以外、外のメソッド・`this`・外の変数への代入・外の配列の要素の書き換えはエラーにする。ソースを 2 つ書き出し、呼び出しを `WasmRuntime.call("blk_<hash>", limits, n)` に置き換える |
| ビルド (1) | プラグインが足す `<app>-wasm-blocks` プロジェクト (Scala.js 1.23.0、Scala 3.7.4) | `<app>/target/wasm-blocks/blocks/` の、ブロックを Scala 3 のまま `def run(n: Long): Long` にしたソースをコンパイルする |
| ビルド (2) | プラグインが足す `<app>-wasm-exports` プロジェクト (Scala.js 1.23.0、Scala 2.13.18、`-Ytasty-reader`) | `<app>/target/wasm-blocks/exports/` の、`@WasmExport` を付けて (1) を呼ぶだけの窓口をコンパイルし、`ModuleKind.WasmModule` で `main.wasm` にリンクする。プラグインは、これを `<app>` の resources の `wasm-isolated/main.wasm` に置く |
| 実行時 | `WasmRuntime` (GraalVM Polyglot 25.6.5.1) | `main.wasm` を別ヒープ (`SandboxPolicy.ISOLATED`) で動かす。時間切れは `Context.interrupt`、メモリは `sandbox.MaxHeapMemory` で止める。止めたインスタンスは捨てて作り直す |

配列は、`exports/src/main/scala/wasmisolated/exports/Alloc.scala` の `wasmIsolated_alloc_Int` などで Wasm 側に配列を作ってもらい、`WasmRuntime` が要素を書き込んでから引数に渡す (GraalWasm には JVM の `int[]` をそのまま渡せないため)。返ってきた Wasm の配列は `Value.as(int[].class)` で JVM の配列に写す。利用する人からは、普通の `Array[Int]` を渡して受け取るだけに見える。

```scala
def evens(xs: Array[Int]): Array[Int] =
  wasmIsolated:
    xs.filter(_ % 2 == 0).map(_ * 10)

evens(Array(1, 2, 3, 4, 5, 6))  // Array(20, 40, 60)
```

数値でも数値の配列でもない値は、[borer](https://github.com/sirthias/borer) で CBOR のバイト列にして `Array[Byte]` として渡す。マクロは JVM 側で `Encoder` と `Decoder` があるかを調べ、Wasm 側のブロックの前後に `Cbor.decode` と `Cbor.encode` を足す。`String`、`List`、`Option`、`Map` は borer が最初から扱える。case class は `derives Codec` を付け、JVM と Wasm の両方でコンパイルするディレクトリ (`wasmIsolatedSharedSourceDirectories`) に置く。

```scala
// example/shared/src/main/scala/shop/Order.scala
final case class Item(name: String, unitPrice: Int, quantity: Int) derives Codec
final case class Order(customer: String, items: List[Item], coupon: Option[String]) derives Codec
final case class Receipt(lines: List[String], total: Int, discount: Int) derives Codec

// example/demo/src/main/scala/Demo.scala
def checkout(order: Order): Receipt =
  wasmIsolated:
    import shop.Receipt // ブロックの中は呼び出し側の import を引き継がない
    val lines = order.items.map(i => s"${i.name} x${i.quantity} = ${i.unitPrice * i.quantity}")
    val subtotal = order.items.map(i => i.unitPrice * i.quantity).sum
    val discount = if order.coupon.contains("BEER10") then subtotal / 10 else 0
    Receipt(lines, subtotal - discount, discount)
```

このとき生成されるブロック:

```scala
object Blk_d4fc2c6084df:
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

ブロックの名前はソースと引数の型のハッシュなので、同じ中身のブロックは 1 つの関数にまとまる。

窓口だけを Scala 2.13 で書くのは、Scala 3 のコンパイラが `@WasmExport` を処理せず、出力が空になるため ([scalajs-wasm-module-exercise の docs/HANDOFF.md](https://github.com/windymelt/scalajs-wasm-module-exercise/blob/main/docs/HANDOFF.md))。ブロック自体は Scala 3 でコンパイルするので、`if ... then`、`while ... do`、`wasmIsolated:` に続く字下げの構文、ブロックの中の `enum` や `extension` も使える (example の `sbt "demo/runMain bench.syntax"`)。

生成されるソースの例:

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
  def run(n: Long): Long = wasmisolated.blocks.Blk_1a33082bde25.run(n)
}
```

## 制約

- ブロックの中の Scala は、既定で 3.7.4 でコンパイルされる (`wasmIsolatedScalaVersion`)。Scala.js 側の Scala 3 は、標準ライブラリの都合で 3.7 系より新しくできない (3.8 以降は `scala-library 3.x` になり、2.13 の窓口から読めない)。
- ブロックのソースは文字列のまま写すので、呼び出し側の `import` は引き継がない。ブロックの中で使うものはブロックの中で `import` する。
- 持ち込めるのは `Int` / `Long` / `Float` / `Double` の値、`Array[Byte]` から `Array[Double]` までの数値の配列、borer の `Encoder` と `Decoder` がある型の値。返せるのはそれと `Unit`。
- CBOR で渡す型と、ブロックの中から使う外の定義は、パスに `shared` というディレクトリを含むソースに置く (マクロはそれで「Wasm 側にもある」と判断している)。ほかの場所の型でもマクロは通るが、`<app>-wasm-blocks` のコンパイルでエラーになる。プラグインは、`wasmIsolatedSharedSourceDirectories` のディレクトリを JVM と Wasm の両方のソースに加える。
- CBOR で渡す値は、境界を越えるたびに encode、写し、decode が起きる。大きな構造を何度も渡す使い方には向かない。
- 配列は Wasm の中へ写しが渡る。外の配列を `xs(i) = v` で書き換えるとコンパイルエラーにしているが、`xs.sortInPlace()` のようなメソッドでの書き換えは見逃す (書き換えても外の配列は変わらない)。
- 配列の写しは 1 要素あたり約 1 µs かかる。時間の上限には含めていない (止めるのはブロックの計算だけ)。メモリは Wasm 側のヒープの上限に含まれる。8 バイトずつ `Long` に詰めて要素数を減らすと速くなるかは、まだ確かめていない。
- `Math.sin` や `println` など JS に頼る標準ライブラリはリンクエラーになる。エラーは生成された `Blk_<hash>` から辿れる。
- ブロックを消したり書き換えたりしても、古い生成ファイルは `<app>/clean` するまで残る。ふだんは使われない関数が増えるだけだが、古いブロックが Wasm にリンクできないもの (正規表現など) を使っていると、リンクエラーになる (実際に起きた)。そのときは `sbt <app>/clean` する。
- マクロは、ブロックのソースの書き出し先を「呼び出し側のソースの `src` の隣の `target/wasm-blocks`」と決め打ちしている。`-Xmacro-settings` を読む API が、Scala 3.10.1 でも experimental であるためである。プラグインの `wasmIsolatedBlocksDirectory` は、既定でこの書き出し先と同じ `<app>/target/wasm-blocks` を指す。
- ブロック 1 回ごとに別スレッドのタイマーを登録している。呼び出しが細かいと、これが固定費の大半になる。
