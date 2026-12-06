package dev.capslock.wasmisolated

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.security.MessageDigest
import scala.quoted.*

/** Compiles the block to WebAssembly and runs it in a sandbox separate from the application's heap
 *  (GraalWasm on the JVM, Wasmtime on Scala Native).
 *
 *  - The block can capture numbers (Int / Long / Float / Double) and arrays of numbers (Array[Byte] to Array[Double])
 *  - It can also capture other values that have a borer Encoder and Decoder (passed as CBOR bytes).
 *    Their types must be compiled for both the JVM and Wasm (put them in sources whose path contains a directory named shared)
 *  - Arrays and CBOR values are copied into Wasm. The block cannot modify the elements of an outer array
 *  - The block is written in Scala 3 (compiled with Scala 3.7 on Scala.js)
 *  - The Limits in the context set the time and memory limits
 */
inline def wasmIsolated[T](inline body: T)(using limits: Limits): T =
  ${ WasmIsolatedMacro.impl('body, 'limits) }


private object WasmIsolatedMacro:

  def impl[T: Type](body: Expr[T], limits: Expr[Limits])(using Quotes): Expr[T] =
    import quotes.reflect.*

    val term = body.asTerm match
      case Inlined(_, _, t) => t
      case t                => t

    // Types that can cross the Wasm boundary. Scalars become i32 / i64 / f32 / f64, and arrays become Wasm GC arrays
    val scalars = List(
      "Int" -> TypeRepr.of[Int],
      "Long" -> TypeRepr.of[Long],
      "Float" -> TypeRepr.of[Float],
      "Double" -> TypeRepr.of[Double],
    )
    val arrays = List(
      "Array[Byte]" -> TypeRepr.of[Array[Byte]],
      "Array[Short]" -> TypeRepr.of[Array[Short]],
      "Array[Int]" -> TypeRepr.of[Array[Int]],
      "Array[Long]" -> TypeRepr.of[Array[Long]],
      "Array[Float]" -> TypeRepr.of[Array[Float]],
      "Array[Double]" -> TypeRepr.of[Array[Double]],
    )
    def typeName(t: TypeRepr): Option[String] = (scalars ++ arrays).collectFirst:
      case (n, r) if t.widen.dealias =:= r => n

    /** Types with a borer Encoder and Decoder cross the boundary as CBOR bytes (Array[Byte]) */
    def hasCodec(t: TypeRepr): Boolean =
      t.asType match
        case '[a] => Expr.summon[io.bullet.borer.Encoder[a]].isDefined
          && Expr.summon[io.bullet.borer.Decoder[a]].isDefined
    def typeCode(t: TypeRepr): String = t.widen.dealias.show(using Printer.TypeReprCode)

    /** How a value crosses the boundary. Plain passes the Wasm type as is; Cbor passes bytes */
    enum Pass:
      case Plain(wasmType: String)
      case Cbor(tpe: TypeRepr)
    import Pass.*

    val resultPass: Pass =
      val t = TypeRepr.of[T]
      if t =:= TypeRepr.of[Unit] then Plain("Unit")
      else typeName(t)
        .map(Plain(_))
        .orElse(Option.when(hasCodec(t))(Cbor(t.widen)))
        .getOrElse(
          report.errorAndAbort(
            s"The type of the block must be a number, an array of numbers, Unit, or a type with a borer Encoder and Decoder (found ${t.show})",
            term.pos,
          )
        )

    // ---- Definitions inside the block
    val defined = collection.mutable.Set.empty[Symbol]
    new TreeTraverser:
      override def traverseTree(tree: Tree)(owner: Symbol): Unit =
        tree match
          case d: Definition => defined += d.symbol
          case b: Bind       => defined += b.symbol
          case _             =>
        super.traverseTree(tree)(owner)
    .traverseTree(term)(Symbol.spliceOwner)

    /** Whether the symbol is defined inside the block (or is a member of such a definition) */
    def isInside(s: Symbol): Boolean = Iterator
      .iterate(s)(_.maybeOwner)
      .takeWhile(o => !o.isNoSymbol && !o.isPackageDef)
      .exists(defined)

    /** The standard library (scala.* and java.lang.*) and compiler built-ins (such as throw) also exist on Scala.js, so the block can use them */
    def isStdlib(s: Symbol): Boolean =
      val n = s.fullName
      n.startsWith("scala.")
        || n.startsWith("java.lang.")
        || n.startsWith("<special-ops>")
        || n == "scala"
        || n == "java"

    /** Whether the symbol is defined in a source compiled for both the JVM and Wasm (a path containing a directory named shared).
     *  The block can use the case classes and functions defined there
     */
    def isShared(s: Symbol): Boolean =
      val top = Iterator.iterate(s)(_.maybeOwner).takeWhile(o => !o.isNoSymbol && !o.isPackageDef).toList.lastOption
      top
        .flatMap(_.pos)
        .flatMap(_.sourceFile.getJPath)
        .exists(p => (0 until p.getNameCount).exists(i => p.getName(i).toString == "shared"))

    // ---- Collect the variables captured from outside the block, and report the ones that cannot be captured
    val captured = collection.mutable.LinkedHashMap.empty[Symbol, Pass]
    var failed = false
    def fail(msg: String, pos: Position): Unit = { report.error(msg, pos); failed = true }
    new TreeTraverser:
      override def traverseTree(tree: Tree)(owner: Symbol): Unit =
        tree match
          case t: This if !isInside(t.symbol) =>
            fail("A block cannot use this (the outer object)", t.pos)
          case Assign(lhs, _) if lhs.symbol.exists && !isInside(lhs.symbol) =>
            fail(s"A block cannot assign to the outer variable ${lhs.symbol.name}", lhs.pos)
          // xs(i) = v becomes xs.update(i, v). Wasm receives a copy, so the update would not change the outer array
          case Apply(sel @ Select(qual: Ident, "update"), _) if !isInside(qual.symbol)
            && arrays.exists((_, r) => qual.tpe.widen.dealias =:= r) =>
            fail(
              s"A block cannot update elements of the outer array ${qual.symbol.name} (Wasm receives a copy). Copy it inside the block before updating",
              sel.pos,
            )
          case id: Ident if id.symbol.isTerm
            && !id.symbol.isPackageDef
            && !isInside(id.symbol)
            && !isStdlib(id.symbol)
            && !isShared(id.symbol) =>
            val s = id.symbol
            if s.isValDef && !s.flags.is(Flags.Module) then
              val widened = id.tpe.widen
              typeName(id.tpe) match
                case Some(t)                                           => captured.getOrElseUpdate(s, Plain(t))
                case None if captured.contains(s) || hasCodec(widened) => captured.getOrElseUpdate(s, Cbor(widened))
                case None                                              =>
                  fail(
                    s"A block can capture only numbers, arrays of numbers, or values of types with a borer Encoder and Decoder: ${s.name} has type ${id.tpe.widen.show}",
                    id.pos,
                  )
            else fail(s"The outer ${s.name} is not available inside Wasm. Define it inside the block", id.pos)
          case _ =>
        end match
        super.traverseTree(tree)(owner)
      end traverseTree
    .traverseTree(term)(Symbol.spliceOwner)
    if failed then throw new scala.quoted.runtime.StopMacroExpansion

    val code = term.pos.sourceCode.getOrElse(report.errorAndAbort("Cannot read the source of the block", term.pos))

    // ---- Write two sources for Scala.js
    //   blocks/: the block as a Scala 3 function (compiled with Scala 3 on Scala.js)
    //   exports/: the @WasmExport entry point for it (written in Scala 2.13, because Scala 3 does not process @WasmExport)
    // Parameters with their Scala types (for the hash) and parameters at the Wasm boundary
    val signature = captured.map:
        case (s, Plain(t)) => s"${s.name}: $t"
        case (s, Cbor(t))  => s"${s.name}: ${typeCode(t)}"
      .toList
    def wasmName(s: Symbol): String =
      captured(s) match
        case Plain(_) => s.name
        case Cbor(_)  => s"${s.name}__cbor"
    val wasmParams = captured.map:
        case (s, Plain(t)) => s"${s.name}: $t"
        case (s, Cbor(_))  => s"${s.name}__cbor: Array[Byte]"
      .toList
    val wasmResult = resultPass match
      case Plain(t) => t
      case Cbor(_)  => "Array[Byte]"
    val resultCode = resultPass match
      case Plain(t) => t
      case Cbor(t)  => typeCode(t)

    val lines = code.linesIterator.toList
    val indent = lines.tail.filter(_.trim.nonEmpty).map(_.takeWhile(_ == ' ').length).minOption.getOrElse(0)
    def bodyText(prefix: String) = (lines.head :: lines.tail.map(_.drop(indent))).map(prefix + _).mkString("\n")
    val decodes = captured.collect { case (s, Cbor(t)) =>
      s"    val ${s.name}: ${typeCode(t)} = io.bullet.borer.Cbor.decode(${s.name}__cbor).to[${typeCode(t)}].value\n"
    }.mkString
    val runBody = resultPass match
      case Plain(_) => decodes + bodyText("    ")
      case Cbor(t)  =>
        s"""|${decodes}    val result__cbor: ${typeCode(t)} = {
            |${bodyText("      ")}
            |    }
            |    io.bullet.borer.Cbor.encode(result__cbor).toByteArray""".stripMargin
    val digest =
      MessageDigest.getInstance("SHA-256").digest(s"${signature.mkString(", ")}\n$resultCode\n$code".getBytes(UTF_8))
    val name = "blk_" + digest.take(6).map(b => f"${b & 0xff}%02x").mkString
    val obj = name.capitalize
    val origin = s"${term.pos.sourceFile.name}:${term.pos.startLine + 1}"
    val block =
      s"""|// Generated from wasmIsolated at $origin. Do not edit.
          |package dev.capslock.wasmisolated.blocks
          |
          |object $obj:
          |  def run(${wasmParams.mkString(", ")}): $wasmResult = {
          |$runBody
          |  }
          |""".stripMargin
    val exportSrc =
      s"""|// Generated from wasmIsolated at $origin. Do not edit.
          |package dev.capslock.wasmisolated.exports
          |
          |import scala.scalajs.wasm.annotation.WasmExport
          |
          |object $obj {
          |  @WasmExport("$name")
          |  def run(${wasmParams.mkString(", ")}): $wasmResult = dev.capslock.wasmisolated.blocks.$obj.run(${captured.keys.map(wasmName).mkString(", ")})
          |}
          |""".stripMargin

    // The output directory is target/wasm-blocks of the calling project (next to src of src/main/scala/...)
    val outDir = term.pos.sourceFile.getJPath
      .flatMap(p =>
        Iterator
          .unfold(Option(p.toAbsolutePath))(_.map(dir => (dir, Option(dir.getParent))))
          .find(dir => Option(dir.getFileName).exists(_.toString == "src"))
      )
      .map(_.getParent.resolve("target").resolve("wasm-blocks"))
      .getOrElse(
        report.errorAndAbort(
          "Cannot determine the output directory from the source location (put the source under a src directory)"
        )
      )
    def write(sub: String, text: String): Unit =
      val file = outDir.resolve(sub).resolve(s"$name.scala")
      Files.createDirectories(file.getParent)
      if !Files.exists(file) || Files.readString(file) != text then Files.writeString(file, text)
    write("blocks", block)
    write("exports", exportSrc)

    // ---- Replace the block with a call
    val args = Varargs(captured.toList.map:
      case (s, Plain(_)) => Ref(s).asExpr
      case (s, Cbor(t))  =>
        t.asType match
          case '[a] =>
            val enc = Expr.summon[io.bullet.borer.Encoder[a]].get
            '{ CborBridge.toBytes[a](${ Ref(s).asExprOf[a] })(using $enc) }
    )
    // WasmRuntime.Result is the platform's representation of a returned value (a GraalWasm Value on the JVM)
    val read: Expr[WasmRuntime.Result => T] = (resultPass match
      case Cbor(_) =>
        val dec = Expr.summon[io.bullet.borer.Decoder[T]].get
        '{ (v: WasmRuntime.Result) => CborBridge.fromBytes[T](WasmRuntime.readArray[Byte](v))(using $dec) }
      case Plain(returnType) => returnType match
        case "Array[Byte]"   => '{ WasmRuntime.readArray[Byte] }
        case "Array[Short]"  => '{ WasmRuntime.readArray[Short] }
        case "Array[Int]"    => '{ WasmRuntime.readArray[Int] }
        case "Array[Long]"   => '{ WasmRuntime.readArray[Long] }
        case "Array[Float]"  => '{ WasmRuntime.readArray[Float] }
        case "Array[Double]" => '{ WasmRuntime.readArray[Double] }
        case "Int"           => '{ WasmRuntime.readInt }
        case "Long"          => '{ WasmRuntime.readLong }
        case "Float"         => '{ WasmRuntime.readFloat }
        case "Double"        => '{ WasmRuntime.readDouble }
        case _               => '{ WasmRuntime.readUnit }
    ).asExprOf[WasmRuntime.Result => T]
    '{ WasmRuntime.call(${ Expr(name) }, $limits, $args*)($read) }
  end impl
end WasmIsolatedMacro
