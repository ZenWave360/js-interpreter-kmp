// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * `Function.prototype` (§20.2.3): `call`, `apply`, `bind`, `toString`; inherited by every function.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsFunctionPrototype.java.
 * QUIRK Q249 (fixed): `apply` took only a host `List` argument (array-likes were dropped silently, a
 * non-object threw nothing); a bound function ignored `new` and had `isConstructable` always true;
 * `toString` of a non-function receiver answered `"[object Function]"` instead of throwing.
 */
internal object JsFunctionPrototype : Prototype(JsObjectPrototype), JsCallable {

    /** QUIRK Q545 (fixed): `Function.prototype` is itself a function accepting any arguments, returning undefined (§20.2.3). */
    override fun call(context: Context, args: Array<Any?>): Any? = JsUndefined

    init {
        install("call", 1, JsCallable(::callMethod))
        install("apply", 2, JsCallable(::applyMethod))
        install("bind", 1, JsCallable(::bindMethod))
        install("toString", 0, JsCallable(::toStringMethod))
        install("length", 0)
        install("name", "")
        installConstructor("Function")
        // QUIRK Q539 (fixed): AddRestrictedFunctionProperties (§10.2.4): no function has own `caller` /
        // `arguments`; reading or writing them throws
        // §20.2.3.6 Function.prototype[@@hasInstance]: OrdinaryHasInstance(this, V)
        install("@@hasInstance", "[Symbol.hasInstance]", 1, JsCallable { c, a ->
            val cc = c as? CoreContext ?: CoreContext(c.engine.root)
            Interpreter.ordinaryHasInstance(c.thisObject, if (a.isEmpty()) JsUndefined else a[0], cc)
        })
        installThrowTypeErrorAccessor("caller")
        installThrowTypeErrorAccessor("arguments")
    }

    override fun toString(): String = "Function.prototype"

    /** `length` / `name` are `{writable: false, configurable: true}` (§20.2.4). */
    override fun defaultAttrs(name: String): Int =
        if (name == "length" || name == "name") Attrs.CONFIGURABLE else if (name == "@@hasInstance") 0 else super.defaultAttrs(name)

    private fun callMethod(context: Context, args: Array<Any?>): Any? {
        val target = context.thisObject as? JsCallable
            ?: throw JsErrorException.typeError("Function.prototype.call called on non-callable")
        val thisArg = if (args.isNotEmpty()) args[0] else JsUndefined
        val rest = if (args.size > 1) args.copyOfRange(1, args.size) else arrayOf()
        return invoke(target, context, thisArg, rest)
    }

    private fun applyMethod(context: Context, args: Array<Any?>): Any? {
        val target = context.thisObject as? JsCallable
            ?: throw JsErrorException.typeError("Function.prototype.apply called on non-callable")
        val thisArg = if (args.isNotEmpty()) args[0] else JsUndefined
        val list = if (args.size > 1) argList(args[1], context as? CoreContext) ?: return JsUndefined else arrayOf()
        return invoke(target, context, thisArg, list)
    }

    /** §7.3.19 CreateListFromArrayLike; `null`/`undefined` give no arguments, non-objects throw. `null` result: a getter threw. */
    private fun argList(v: Any?, cc: CoreContext?): Array<Any?>? {
        if (v == null || v === JsUndefined) return arrayOf()
        if (v is JsArray && !v.isSparse) return Array(v.list.size) { JsArray.unwrapHole(v.list[it]) }
        if (v is List<*>) return v.toTypedArray()
        val ol = v as? ObjectLike ?: throw JsErrorException.typeError("CreateListFromArrayLike called on non-object")
        val len = Terms.toNumberCoerce(ol.getMember("length", ol, cc), cc).toDouble()
        if (cc != null && cc.isError()) return null
        val n = if (len.isNaN() || len <= 0) 0 else minOf(len, 4294967295.0).toInt()
        val out = arrayOfNulls<Any?>(n)
        for (i in 0 until n) {
            out[i] = ol.getMember(i.toString(), ol, cc) ?: if (ol.isOwnProperty(i.toString()) || hasInChain(ol, i.toString())) null else JsUndefined
            if (cc != null && cc.isError()) return null
        }
        return out
    }

    private fun hasInChain(o: ObjectLike, key: String): Boolean {
        var cur: ObjectLike? = o
        while (cur != null) {
            if (cur.isOwnProperty(key)) return true
            cur = cur.prototype
        }
        return false
    }

    /**
     * Forwarding bypasses `Interpreter.invokeCallable`: `this` is bound here (§10.2.1.2: the
     * null/undefined -> globalThis substitution is for sloppy user functions only; built-ins and strict
     * functions see the raw `thisArg`) and external callees get marshalled arguments.
     */
    internal fun invoke(target: JsCallable, context: Context, thisArg: Any?, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        if (cc != null) {
            // QUIRK Q249 (fixed): a strict function got `undefined` for a `null` thisArg
            // sloppy user functions: null/undefined -> globalThis, primitives are boxed (ToObject)
            cc.thisObject = if (target is JsFunctionNode && !target.strict) {
                val bound = Interpreter.bindThisForCall(thisArg, cc, false)
                if (bound is String || bound is Number || bound is Boolean) Terms.toObjectLike(bound) ?: bound else bound
            } else {
                thisArg
            }
        }
        return target.call(context, forward(target, args))
    }

    private fun forward(target: JsCallable, args: Array<Any?>): Array<Any?> {
        if (!target.isExternal()) return args
        val copy = args.copyOf()
        Interpreter.marshalExternalArgs(copy)
        return copy
    }

    /**
     * §20.2.3.2: a bound function carries `name` `"bound " + target.name` and `length`
     * `max(0, target.length - bound args)`. Under `new` it constructs the target.
     */
    private fun bindMethod(context: Context, args: Array<Any?>): Any? {
        val target = context.thisObject as? JsCallable
            ?: throw JsErrorException.typeError("Function.prototype.bind called on non-callable")
        val boundThis = if (args.isNotEmpty()) args[0] else JsUndefined
        val preBound = if (args.size > 1) args.copyOfRange(1, args.size) else arrayOf()
        // §20.2.3.2 steps 8-12: `length` (own, numeric) and `name` are read through [[Get]]
        val cc = context as? CoreContext
        val ol = target as? ObjectLike
        var length = 0
        if (ol != null && ol.isOwnProperty("length")) {
            val l = ol.getMember("length", ol, cc)
            if (cc != null && cc.isError()) return JsUndefined
            if (l is Number) {
                val d = l.toDouble()
                length = if (d.isNaN() || d <= preBound.size) 0 else if (d.isInfinite()) Int.MAX_VALUE else (d - preBound.size).toInt()
            }
        }
        val targetName = ol?.getMember("name", ol, cc)
        if (cc != null && cc.isError()) return JsUndefined
        return BoundFunction(target, boundThis, preBound, "bound " + (targetName as? String ?: ""), length)
    }

    internal class BoundFunction(
        val target: JsCallable,
        val boundThis: Any?,
        val preBound: Array<Any?>,
        boundName: String,
        boundLength: Int,
    ) : JsFunction() {
        init {
            name = boundName
            length = boundLength
        }

        override fun isConstructable(): Boolean = target.isConstructable()

        // a bound function has no `prototype` (§10.4.1.3)
        override fun resolveOwnIntrinsic(name: String): Any? = if (name == "prototype") null else super.resolveOwnIntrinsic(name)

        override fun ownIntrinsicNames(): Iterable<String> = super.ownIntrinsicNames().filter { it != "prototype" }

        override fun call(context: Context, args: Array<Any?>): Any? {
            val all = if (preBound.isEmpty()) args else arrayOf(*preBound, *args)
            val cc = context as? CoreContext
            if (cc != null && cc.callInfo?.constructor == true && target.isConstructable()) {
                return Interpreter.constructFromHost(target, forward(target, all), cc)
            }
            if (cc != null) cc.thisObject = boundThis
            return target.call(context, forward(target, all))
        }
    }

    private fun toStringMethod(context: Context, args: Array<Any?>): Any? {
        val fn = context.thisObject
        if (fn is JsFunction) return fn.source ?: "function ${fn.name ?: ""}() { [native code] }"
        if (fn is JsCallable) return "function () { [native code] }"
        throw JsErrorException.typeError("Function.prototype.toString requires that 'this' be a Function")
    }
}
