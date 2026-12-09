// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * `Object.prototype` (§20.1.3): root of every prototype chain (its own prototype is `null`).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsObjectPrototype.java.
 * QUIRK Q248 (fixed): `valueOf` returned a primitive receiver unboxed (spec: ToObject(this)), `toString`
 * was an unwrapped lambda (no `name` / `length`, not a function object), `toLocaleString` ignored
 * errors thrown by the receiver's `toString`.
 * `Date` / `RegExp` / `Map` / `Set` tags: `@@toStringTag` of their prototypes (J.014-J.016).
 */
internal object JsObjectPrototype : Prototype(null) {

    /**
     * The default `Object.prototype.toString` body: `"[object <Tag>]"` where `<Tag>` is `@@toStringTag`
     * when a string, else the built-in tag of the receiver. Pretty-printers compare the delegate of the
     * installed method against this by identity to detect a user-overridden `toString`.
     */
    val DEFAULT_TO_STRING: JsCallable = JsCallable { context, _ ->
        val o = context.thisObject
        if (o is ObjectLike) {
            val tag = o.getMember("@@toStringTag", o, context as? CoreContext)
            if (tag is String) return@JsCallable "[object $tag]"
        }
        "[object ${builtinTag(o)}]"
    }

    init {
        install("toString", 0, DEFAULT_TO_STRING)
        install("valueOf", 0, JsCallable { context, _ ->
            val t = context.thisObject
            OwnProps.toObject(t)
        })
        install("hasOwnProperty", 1, JsCallable(::hasOwnProperty))
        install("isPrototypeOf", 1, JsCallable(::isPrototypeOf))
        install("propertyIsEnumerable", 1, JsCallable(::propertyIsEnumerable))
        install("toLocaleString", 0, JsCallable(::toLocaleString))
        // Annex B.2.2 legacy accessor methods
        install("__defineGetter__", 2, JsCallable { c, a -> defineAccessor(c, a, true) })
        install("__defineSetter__", 2, JsCallable { c, a -> defineAccessor(c, a, false) })
        install("__lookupGetter__", 1, JsCallable { c, a -> lookupAccessor(c, a, true) })
        install("__lookupSetter__", 1, JsCallable { c, a -> lookupAccessor(c, a, false) })
        installConstructor("Object")
        // QUIRK Q546 (fixed): Annex B.2.2.1 `Object.prototype.__proto__` is an accessor (upstream: a
        // hidden special case of property access, invisible to getOwnPropertyDescriptor)
        installAccessor("__proto__", JsCallable { c, _ ->
            (OwnProps.toObject(c.thisObject) as? ObjectLike)?.prototype
        }, JsCallable { c, a ->
            val o = c.thisObject
            Terms.requireObjectCoercible(o, "Object.prototype.__proto__")
            val proto = if (a.isEmpty()) JsUndefined else a[0]
            if ((proto == null || proto is ObjectLike) && o is ObjectLike) {
                if (o is JsObject || o is JsArray) {
                    o.putMember("__proto__", proto) // checked: non-extensible, cyclic -> TypeError
                } else if (o.prototype !== proto) {
                    throw JsErrorException.typeError("Cannot set prototype of this object")
                }
            }
            JsUndefined
        }, Attrs.CONFIGURABLE)
    }

    override fun toString(): String = "Object.prototype"

    private fun builtinTag(o: Any?): String = when {
        o == null -> "Null"
        o === JsUndefined -> "Undefined"
        o is JsArray || o is List<*> -> "Array"
        o is JsError -> "Error"
        o is JsArguments -> "Arguments"
        o is JsRegex -> "RegExp"
        o is JsDate -> "Date"
        o is JsSymbol -> "Symbol"
        o is JsBoolean || o is Boolean || o === JsBooleanPrototype -> "Boolean"
        o is JsString || o is String || o === JsStringPrototype -> "String"
        o is JsNumber || o is Number || o === JsNumberPrototype -> "Number"
        o is JsFunction || o === JsFunctionPrototype -> "Function"
        o is JsObject && o.isJsFunction -> "Function"
        o !is ObjectLike && o is JsCallable -> "Function"
        else -> "Object"
    }

    private fun arg(args: Array<Any?>, i: Int): Any? = if (i < args.size) args[i] else JsUndefined

    /** §20.1.3.2: ToPropertyKey(V) first, then ToObject(this); both can throw. */
    private fun hasOwnProperty(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val key = arg(args, 0)
        val sym = JsSymbol.keyedBy(key)
        val prop = if (sym != null) null else Terms.toPropertyKey(key, cc)
        if (cc != null && cc.isError()) return JsUndefined
        val o = OwnProps.toObject(context.thisObject)
        if (sym != null) return o is JsObject && o.hasSymbol(sym)
        return OwnProps.hasOwn(o, prop!!)
    }

    /** §20.1.3.3 (booleans for non-object arguments / receivers). */
    private fun isPrototypeOf(context: Context, args: Array<Any?>): Any? {
        val target = arg(args, 0) as? ObjectLike ?: return false
        val self = context.thisObject
        Terms.requireObjectCoercible(self, "Object.prototype.isPrototypeOf") // §20.1.3.3 step 2: ToObject(this)
        if (self !is ObjectLike) return false
        var cur = target.prototype
        while (cur != null) {
            if (cur === self) return true
            cur = cur.prototype
        }
        return false
    }

    /** §20.1.3.4: ToPropertyKey(V) before ToObject(this). */
    private fun propertyIsEnumerable(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val key = arg(args, 0)
        val sym = JsSymbol.keyedBy(key)
        val prop = if (sym != null) null else Terms.toPropertyKey(key, cc)
        if (cc != null && cc.isError()) return JsUndefined
        val o = OwnProps.toObject(context.thisObject)
        val own = if (sym != null) OwnProps.ownOfSymbol(o, sym) else OwnProps.getOwn(o, prop!!)
        return own != null && (own.attrs and Attrs.ENUMERABLE) != 0
    }

    /** §20.1.3.5: `this.toString()`. */
    private fun toLocaleString(context: Context, args: Array<Any?>): Any? {
        val t = context.thisObject
        Terms.requireObjectCoercible(t, "Object.prototype.toLocaleString")
        val cc = context as? CoreContext
        val ol = (t as? ObjectLike) ?: Terms.toObjectLike(t)
        val fn = ol?.getMember("toString", t, cc)
        if (cc != null && cc.isError()) return JsUndefined
        if (fn is JsCallable) return Interpreter.invokeGetter(fn, t, cc ?: return fn.call(context, arrayOf()))
        return DEFAULT_TO_STRING.call(context, args)
    }

    /** `__defineGetter__` / `__defineSetter__`: ToObject(this), IsCallable, then ToPropertyKey. */
    private fun defineAccessor(context: Context, args: Array<Any?>, isGetter: Boolean): Any? {
        val label = if (isGetter) "Object.prototype.__defineGetter__" else "Object.prototype.__defineSetter__"
        val cc = context as? CoreContext
        val o = context.thisObject
        Terms.requireObjectCoercible(o, label)
        val fn = arg(args, 1) as? JsCallable ?: throw JsErrorException.typeError("$label: Expecting function")
        val key = arg(args, 0)
        val sym = JsSymbol.keyedBy(key)
        val prop = if (sym != null) null else Terms.toPropertyKey(key, cc)
        if (cc != null && cc.isError()) return JsUndefined
        val desc = OwnProps.Desc()
        desc.enumerable = true
        desc.configurable = true
        if (isGetter) {
            desc.hasGet = true
            desc.getter = fn
        } else {
            desc.hasSet = true
            desc.setter = fn
        }
        OwnProps.define(OwnProps.toObject(o), sym, prop, desc)
        return JsUndefined
    }

    /** `__lookupGetter__` / `__lookupSetter__`: walk the chain; the first own slot decides. */
    private fun lookupAccessor(context: Context, args: Array<Any?>, isGetter: Boolean): Any? {
        val label = if (isGetter) "Object.prototype.__lookupGetter__" else "Object.prototype.__lookupSetter__"
        val cc = context as? CoreContext
        val o = context.thisObject
        Terms.requireObjectCoercible(o, label)
        val key = arg(args, 0)
        val sym = JsSymbol.keyedBy(key)
        val prop = if (sym != null) null else Terms.toPropertyKey(key, cc)
        if (cc != null && cc.isError()) return JsUndefined
        var cur: ObjectLike? = o as? ObjectLike ?: Terms.toObjectLike(o)
        while (cur != null) {
            val own = if (sym != null) OwnProps.ownOfSymbol(cur, sym) else OwnProps.getOwn(cur, prop!!)
            if (own != null) {
                val acc = own.accessor ?: return JsUndefined
                return (if (isGetter) acc.getter else acc.setter) ?: JsUndefined
            }
            cur = cur.prototype
        }
        return JsUndefined
    }
}
