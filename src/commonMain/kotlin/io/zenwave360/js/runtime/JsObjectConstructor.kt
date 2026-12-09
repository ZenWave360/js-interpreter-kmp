// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * The `Object` constructor and its static methods (§20.1). Call and construct forms are identical
 * (§20.1.1.1 with no `newTarget`). Static methods are [JsBuiltinMethod]s with spec `name` / `length`,
 * `{writable, configurable}` attributes; `prototype` is all-false.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsObjectConstructor.java. `Object.groupBy` over
 * [GroupByImpl] (J.011).
 * QUIRK Q247 (fixed): `Object.is()` with fewer than two arguments is `Object.is(undefined, undefined)`;
 * `Object.create`, `setPrototypeOf` and `defineProperty` validate their arguments (TypeError) instead
 * of ignoring them; descriptors follow ValidateAndApplyPropertyDescriptor (§10.1.6.3).
 */
internal class JsObjectConstructor : JsFunction() {

    init {
        name = "Object"
        length = 1
        method("keys", 1, ::keys)
        method("values", 1, ::values)
        method("entries", 1, ::entries)
        method("assign", 2, ::assign)
        method("fromEntries", 1, ::fromEntries)
        method("is", 2) { _, args -> Terms.sameValue(arg(args, 0), arg(args, 1)) }
        method("create", 2, ::create)
        method("getPrototypeOf", 1, ::getPrototypeOf)
        method("setPrototypeOf", 2, ::setPrototypeOf)
        method("hasOwn", 2, ::hasOwn)
        method("getOwnPropertyNames", 1, ::getOwnPropertyNames)
        method("groupBy", 2) { ctx, args ->
            GroupByImpl.toNullProtoObject(GroupByImpl.run(arg(args, 0), arg(args, 1), true, ctx))
        }
        method("getOwnPropertySymbols", 1, ::getOwnPropertySymbols)
        method("getOwnPropertyDescriptor", 2, ::getOwnPropertyDescriptor)
        method("getOwnPropertyDescriptors", 1, ::getOwnPropertyDescriptors)
        method("defineProperty", 3, ::defineProperty)
        method("defineProperties", 2, ::defineProperties)
        method("isExtensible", 1) { _, args -> (arg(args, 0) as? ObjectLike)?.isExtensible ?: false }
        method("preventExtensions", 1) { _, args -> arg(args, 0).also { (it as? ObjectLike)?.setExtensible(false) } }
        method("isSealed", 1) { _, args -> (arg(args, 0) as? ObjectLike)?.isSealed ?: true }
        method("seal", 1) { _, args -> arg(args, 0).also { (it as? ObjectLike)?.setSealed(true) } }
        method("isFrozen", 1) { _, args -> (arg(args, 0) as? ObjectLike)?.isFrozen ?: true }
        method("freeze", 1) { _, args -> arg(args, 0).also { (it as? ObjectLike)?.setFrozen(true) } }
        defineOwn("prototype", JsObjectPrototype, Attrs.INTRINSIC)
    }

    private fun method(name: String, length: Int, fn: JsCallable) {
        defineOwn(name, JsBuiltinMethod(name, length, fn), METHOD_ATTRS)
    }

    /** §20.1.1.1: `null` / `undefined` give a fresh object, anything else ToObject. */
    override fun call(context: Context, args: Array<Any?>): Any? {
        val v = arg(args, 0)
        if (v == null || v === JsUndefined) return JsObject()
        if (v is ObjectLike) return v
        return Terms.toObjectLike(v) ?: JsObject()
    }

    override fun isConstructable(): Boolean = true

    // ---- enumeration

    private fun keys(context: Context, args: Array<Any?>): Any? {
        val o = OwnProps.toObject(arg(args, 0))
        val out = ArrayList<Any?>()
        for (kv in Terms.toIterable(o, null)) out.add(kv.key)
        return JsArray(out)
    }

    private fun values(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val o = OwnProps.toObject(arg(args, 0))
        val out = ArrayList<Any?>()
        for (kv in Terms.toIterable(o, cc)) {
            if (cc != null && cc.isError()) return JsUndefined
            out.add(kv.value)
        }
        return JsArray(out)
    }

    private fun entries(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val o = OwnProps.toObject(arg(args, 0))
        val out = ArrayList<Any?>()
        for (kv in Terms.toIterable(o, cc)) {
            if (cc != null && cc.isError()) return JsUndefined
            out.add(JsArray(arrayListOf(kv.key, kv.value)))
        }
        return JsArray(out)
    }

    /**
     * §20.1.2.1: the target is mutated and returned; each write is `Set(to, key, value, true)`, so
     * target setters fire and a rejected write throws. String keys first, then symbols.
     */
    private fun assign(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        // a string target is boxed (ToObject): `Object.assign('a')` returns a String object
        val target = OwnProps.toObject(arg(args, 0)).let { if (it is String) Terms.toObjectLike(it) ?: it else it }
        for (i in 1 until args.size) {
            val src = args[i]
            if (src == null || src === JsUndefined) continue
            val from = OwnProps.toObject(src)
            for (kv in Terms.toIterable(from, cc)) {
                if (cc != null && cc.isError()) return JsUndefined
                OwnProps.setStrict(target, kv.key, kv.value, cc)
            }
            if (from is JsObject) {
                for (sym in from.ownEnumerableSymbols()) {
                    val v = from.getSymbol(sym, cc)
                    if (cc != null && cc.isError()) return JsUndefined
                    if (target is JsObject) target.setSymbol(sym, v, cc, true)
                }
            }
        }
        return target
    }

    /** §20.1.2.7: AddEntriesFromIterable over any iterable of entry objects. */
    private fun fromEntries(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val source = arg(args, 0)
        if (source == null || source === JsUndefined) throw JsErrorException.typeError("Cannot convert undefined or null to object")
        val result = JsObject()
        val iter = IterUtils.getIterator(source, context)
        while (iter.hasNext()) {
            val entry = iter.next()
            if (cc != null && cc.isError()) return JsUndefined
            val key: Any?
            val value: Any?
            when (entry) {
                is JsArray -> {
                    key = if (entry.size > 0) JsArray.unwrapHole(entry.list[0]) else JsUndefined
                    value = if (entry.size > 1) JsArray.unwrapHole(entry.list[1]) else JsUndefined
                }
                is List<*> -> {
                    key = if (entry.isNotEmpty()) entry[0] else JsUndefined
                    value = if (entry.size > 1) entry[1] else JsUndefined
                }
                is ObjectLike -> {
                    key = entry.getMember("0", entry, cc)
                    value = entry.getMember("1", entry, cc)
                    if (cc != null && cc.isError()) return JsUndefined
                }
                else -> throw JsErrorException.typeError("Iterator value ${Terms.describe(entry)} is not an entry object")
            }
            val sym = JsSymbol.keyedBy(key)
            if (sym != null) {
                result.defineOwnSymbol(sym, value, Attrs.DEFAULT)
            } else {
                val k = Terms.toPropertyKey(key, cc)
                if (cc != null && cc.isError()) return JsUndefined
                result.put(k, value) // CreateDataProperty: `__proto__` is an own key, not a prototype write
            }
        }
        return result
    }

    // ---- prototypes

    private fun create(context: Context, args: Array<Any?>): Any? {
        val proto = arg(args, 0)
        if (proto != null && proto !is ObjectLike) throw JsErrorException.typeError("Object prototype may only be an Object or null")
        val obj = JsObject(null, proto as ObjectLike?)
        val props = arg(args, 1)
        if (props !== JsUndefined) defineProperties(context, arrayOf(obj, props))
        return obj
    }

    private fun getPrototypeOf(context: Context, args: Array<Any?>): Any? =
        (OwnProps.toObject(arg(args, 0)).let { if (it is String) Terms.toObjectLike(it) else it } as? ObjectLike)?.prototype

    private fun setPrototypeOf(context: Context, args: Array<Any?>): Any? {
        val o = arg(args, 0)
        Terms.requireObjectCoercible(o, "Object.setPrototypeOf")
        val proto = arg(args, 1)
        if (proto != null && proto !is ObjectLike) throw JsErrorException.typeError("Object prototype may only be an Object or null")
        if (o !is ObjectLike) return o
        if (o is JsObject || o is JsArray) {
            o.putMember("__proto__", proto) // checked: non-extensible, cyclic -> TypeError
        } else if (o.prototype !== proto) {
            throw JsErrorException.typeError("Cannot set prototype of this object")
        }
        return o
    }

    // ---- own properties

    private fun hasOwn(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val o = OwnProps.toObject(arg(args, 0))
        val key = arg(args, 1)
        val sym = JsSymbol.keyedBy(key)
        if (sym != null) return o is JsObject && o.hasSymbol(sym)
        val k = Terms.toPropertyKey(key, cc)
        if (cc != null && cc.isError()) return JsUndefined
        return OwnProps.hasOwn(o, k)
    }

    private fun getOwnPropertyNames(context: Context, args: Array<Any?>): Any? {
        OwnProps.toObject(arg(args, 0))
        return JsArray(ArrayList<Any?>(OwnProps.ownKeys(arg(args, 0))))
    }

    private fun getOwnPropertySymbols(context: Context, args: Array<Any?>): Any? {
        val o = OwnProps.toObject(arg(args, 0))
        return JsArray(if (o is JsObject) ArrayList<Any?>(o.ownSymbols()) else ArrayList())
    }

    private fun getOwnPropertyDescriptor(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val o = OwnProps.toObject(arg(args, 0))
        val key = arg(args, 1)
        val sym = JsSymbol.keyedBy(key)
        val own = if (sym != null) {
            OwnProps.ownOfSymbol(o, sym)
        } else {
            val k = Terms.toPropertyKey(key, cc)
            if (cc != null && cc.isError()) return JsUndefined
            OwnProps.getOwn(o, k)
        }
        return if (own == null) JsUndefined else OwnProps.descriptorObject(own)
    }

    private fun getOwnPropertyDescriptors(context: Context, args: Array<Any?>): Any? {
        val o = OwnProps.toObject(arg(args, 0))
        val target = o
        val result = JsObject()
        for (k in OwnProps.ownKeys(target)) {
            val own = OwnProps.getOwn(target, k) ?: continue
            result.put(k, OwnProps.descriptorObject(own))
        }
        if (o is JsObject) {
            for (sym in o.ownSymbols()) {
                val own = OwnProps.ownOfSymbol(o, sym) ?: continue
                result.defineOwnSymbol(sym, OwnProps.descriptorObject(own), Attrs.DEFAULT)
            }
        }
        return result
    }

    private fun defineProperty(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val target = arg(args, 0)
        if (!OwnProps.isObject(target)) throw JsErrorException.typeError("Object.defineProperty called on non-object")
        val key = arg(args, 1)
        val sym = JsSymbol.keyedBy(key)
        val k = if (sym != null) null else Terms.toPropertyKey(key, cc)
        if (cc != null && cc.isError()) return JsUndefined
        val desc = OwnProps.toDescriptor(arg(args, 2), cc) ?: return JsUndefined
        OwnProps.define(target, sym, k, desc, cc)
        return target
    }

    /** §20.1.2.3.1 ObjectDefineProperties: all descriptors are read before any is applied. */
    private fun defineProperties(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val target = arg(args, 0)
        if (!OwnProps.isObject(target)) throw JsErrorException.typeError("Object.defineProperties called on non-object")
        val props = OwnProps.toObject(arg(args, 1))
        val pending = ArrayList<Triple<JsSymbol?, String?, OwnProps.Desc>>()
        for (k in OwnProps.ownKeys(props)) {
            val own = OwnProps.getOwn(props, k) ?: continue
            if ((own.attrs and Attrs.ENUMERABLE) == 0) continue
            val d = if (props is ObjectLike) props.getMember(k, props, cc) else OwnProps.ownValue(props, k)
            if (cc != null && cc.isError()) return JsUndefined
            pending.add(Triple(null, k, OwnProps.toDescriptor(d, cc) ?: return JsUndefined))
        }
        if (props is JsObject) {
            for (sym in props.ownSymbols()) {
                if (!props.ownSymbolSlot(sym)!!.isEnumerable) continue
                val d = props.getSymbol(sym, cc)
                if (cc != null && cc.isError()) return JsUndefined
                pending.add(Triple(sym, null, OwnProps.toDescriptor(d, cc) ?: return JsUndefined))
            }
        }
        for ((sym, k, d) in pending) OwnProps.define(target, sym, k, d, cc)
        return target
    }

    private companion object {
        const val METHOD_ATTRS = Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC

        fun arg(args: Array<Any?>, i: Int): Any? = if (i < args.size) args[i] else JsUndefined
    }
}

/**
 * Own-property access across the storage shapes ([JsObject], [Prototype], [JsArray], boxed strings,
 * host maps/lists): the shared back end of `Object.*` and `Object.prototype.*`.
 */
internal object OwnProps {

    /** An own property as seen by `[[GetOwnProperty]]`: accessor slot or data value, plus attribute bits. */
    class Own(val accessor: AccessorSlot?, val value: Any?, val attrs: Int)

    /** A parsed property descriptor (§6.2.6): absent fields are `null` / `has* == false`. */
    class Desc {
        var enumerable: Boolean? = null
        var configurable: Boolean? = null
        var writable: Boolean? = null
        var hasValue = false
        var value: Any? = JsUndefined
        var hasGet = false
        var getter: JsCallable? = null
        var hasSet = false
        var setter: JsCallable? = null

        val isAccessor: Boolean get() = hasGet || hasSet
        val isData: Boolean get() = hasValue || writable != null
    }

    fun isObject(v: Any?): Boolean = v is ObjectLike || v is Map<*, *> || v is List<*>

    /** ToObject (§7.1.18): TypeError on null/undefined; primitives box; unknown host values get a plain object. */
    fun toObject(v: Any?): Any {
        if (v == null || v === JsUndefined) throw JsErrorException.typeError("Cannot convert undefined or null to object")
        if (v is ObjectLike || v is Map<*, *> || v is List<*>) return v
        if (v is String) return v // reads of a string primitive are handled by the callers
        return Terms.toObjectLike(v) ?: JsObject()
    }

    // ---- keys and slots

    fun ownKeys(o: Any?): List<String> = when (o) {
        is String -> List(o.length) { it.toString() } + "length"
        is JsObject -> o.allOwnKeys()
        is JsArray -> o.ownKeysList()
        is Prototype -> o.ownKeys()
        is ObjectLike -> orderedOwnKeys(o.toMap().keys.toList())
        is Map<*, *> -> orderedOwnKeys(o.keys.map { Terms.toPropertyKey(it) })
        is List<*> -> List(o.size) { it.toString() } + "length"
        else -> emptyList()
    }

    fun hasOwn(o: Any?, key: String): Boolean = when (o) {
        is String -> key == "length" || parseArrayIndex(key).let { it >= 0 && it < o.length }
        is JsArray -> key == "length" || o.isOwnProperty(key)
        is ObjectLike -> o.isOwnProperty(key)
        is Map<*, *> -> o.containsKey(key)
        is List<*> -> key == "length" || parseArrayIndex(key).let { it >= 0 && it < o.size }
        else -> false
    }

    fun ownValue(o: Any?, key: String): Any? = when (o) {
        is String -> if (key == "length") o.length else o[parseArrayIndex(key).toInt()].toString()
        is ObjectLike -> o.getMember(key)
        is Map<*, *> -> o[key]
        is List<*> -> if (key == "length") o.size else o[parseArrayIndex(key).toInt()]
        else -> JsUndefined
    }

    private fun attrsOf(o: Any?, key: String): Int = when (o) {
        is String -> if (key == "length") 0 else Attrs.ENUMERABLE
        is JsObject -> o.getOwnAttrs(key)
        is Prototype -> o.getOwnAttrs(key)
        is JsArray -> o.getOwnAttrs(key)
        is List<*> -> if (key == "length") Attrs.WRITABLE else Attrs.DEFAULT
        else -> Attrs.DEFAULT
    }

    fun getOwn(o: Any?, key: String): Own? {
        when (val slot = PropertyAccess.ownSlot(o, key)) {
            is AccessorSlot -> return Own(slot, null, slot.attrs and ATTR_MASK)
            is DataSlot -> return Own(null, slot.value, slot.attrs and ATTR_MASK)
            else -> {}
        }
        if (!hasOwn(o, key)) return null
        return Own(null, ownValue(o, key), attrsOf(o, key) and ATTR_MASK)
    }

    fun ownOfSymbol(o: Any?, sym: JsSymbol): Own? {
        val slot = (o as? JsObject)?.ownSymbolSlot(sym) ?: return null
        return if (slot is AccessorSlot) Own(slot, null, slot.attrs and ATTR_MASK) else Own(null, (slot as DataSlot).value, slot.attrs and ATTR_MASK)
    }

    /** `{value, writable, enumerable, configurable}` or `{get, set, enumerable, configurable}`. */
    fun descriptorObject(own: Own): JsObject {
        val d = LinkedHashMap<String, Any?>()
        val acc = own.accessor
        if (acc != null) {
            d["get"] = acc.getter ?: JsUndefined
            d["set"] = acc.setter ?: JsUndefined
        } else {
            d["value"] = own.value
            d["writable"] = (own.attrs and Attrs.WRITABLE) != 0
        }
        d["enumerable"] = (own.attrs and Attrs.ENUMERABLE) != 0
        d["configurable"] = (own.attrs and Attrs.CONFIGURABLE) != 0
        return JsObject(d)
    }

    /** `Set(o, key, value, true)`: an inherited setter runs, a rejected write throws. */
    @Suppress("UNCHECKED_CAST")
    fun setStrict(o: Any?, key: String, value: Any?, cc: CoreContext?) {
        when (o) {
            is ObjectLike -> {
                var cur: ObjectLike? = o
                while (cur != null) {
                    val s = PropertyAccess.ownSlot(cur, key)
                    if (s is AccessorSlot) {
                        s.write(o, value, cc, true)
                        return
                    }
                    if (s != null) break
                    cur = cur.prototype
                }
                o.putMember(key, value, cc, true)
            }
            is MutableMap<*, *> -> (o as MutableMap<String, Any?>)[key] = value
            else -> {}
        }
    }

    // ---- descriptors

    /**
     * §6.2.6.5 ToPropertyDescriptor: reads `enumerable`, `configurable`, `value`, `writable`, `get`,
     * `set` through `[[Get]]`. `null` when a getter threw (error pending on [cc]).
     */
    fun toDescriptor(d: Any?, cc: CoreContext?): Desc? {
        if (!isObject(d)) throw JsErrorException.typeError("Property description must be an object: ${Terms.describe(d)}")
        val obj = Terms.toObjectLike(d)!!
        val desc = Desc()
        fun has(name: String): Boolean {
            var o: ObjectLike? = obj
            while (o != null) {
                if (o.isOwnProperty(name)) return true
                o = o.prototype
            }
            return false
        }
        fun read(name: String): Any? = obj.getMember(name, obj, cc)
        fun failed() = cc != null && cc.isError()
        if (has("enumerable")) {
            desc.enumerable = Terms.isTruthy(read("enumerable"))
            if (failed()) return null
        }
        if (has("configurable")) {
            desc.configurable = Terms.isTruthy(read("configurable"))
            if (failed()) return null
        }
        if (has("value")) {
            desc.hasValue = true
            desc.value = read("value")
            if (failed()) return null
        }
        if (has("writable")) {
            desc.writable = Terms.isTruthy(read("writable"))
            if (failed()) return null
        }
        if (has("get")) {
            val g = read("get")
            if (failed()) return null
            if (g !== JsUndefined && g !is JsCallable) throw JsErrorException.typeError("Getter must be a function: ${Terms.describe(g)}")
            desc.hasGet = true
            desc.getter = g as? JsCallable
        }
        if (has("set")) {
            val s = read("set")
            if (failed()) return null
            if (s !== JsUndefined && s !is JsCallable) throw JsErrorException.typeError("Setter must be a function: ${Terms.describe(s)}")
            desc.hasSet = true
            desc.setter = s as? JsCallable
        }
        if (desc.isAccessor && desc.isData) {
            throw JsErrorException.typeError("Invalid property descriptor. Cannot both specify accessors and a value or writable attribute")
        }
        return desc
    }

    /** DefinePropertyOrThrow (§7.3.8) on [target] for the string key [key] or the symbol [sym]. */
    fun define(target: Any?, sym: JsSymbol?, key: String?, desc: Desc, cc: CoreContext? = null) {
        val label = sym?.toString() ?: key!!
        if (target is JsArray && sym == null) {
            if (key == "length") {
                defineArrayLength(target, desc, cc)
                return
            }
            val idx = parseArrayIndex(key!!)
            // §10.4.2.1 step 3: a new index at or past a non-writable length is rejected
            if (idx >= target.length && !target.isLengthWritable) {
                throw JsErrorException.typeError("Cannot define property $key, object is not extensible")
            }
        }
        val cur = if (sym != null) ownOfSymbol(target, sym) else getOwn(target, key!!)
        val extensible = (target as? ObjectLike)?.isExtensible ?: true
        if (sym != null && target !is JsObject) return
        validateAndApply(cur, desc, extensible, label,
            { value, attrs ->
                if (sym != null) (target as JsObject).defineOwnSymbol(sym, value, attrs) else writeData(target, key!!, value, attrs)
            },
            { g, s, attrs ->
                if (sym != null) (target as JsObject).defineOwnSymbolAccessor(sym, g, s, attrs) else writeAccessor(target, key!!, g, s, attrs)
            })
    }

    /** §10.4.2.4 ArraySetLength with a descriptor (`Object.defineProperty(arr, "length", d)`). */
    private fun defineArrayLength(arr: JsArray, desc: Desc, cc: CoreContext?) {
        fun fail(): Nothing = throw JsErrorException.typeError("Cannot redefine property: length")
        // coercion (RangeError) precedes descriptor validation (TypeError)
        val newLen = if (desc.hasValue) (arr.coerceLength(desc.value, cc) ?: return) else -1L
        if (desc.configurable == true || desc.enumerable == true || desc.isAccessor) fail()
        if (!desc.hasValue) {
            if (desc.writable == true && !arr.isLengthWritable) fail()
            if (desc.writable == false) arr.setLengthWritable(false)
            return
        }
        val old = arr.length
        if (!arr.isLengthWritable) {
            if (desc.writable == true || newLen != old) fail()
            return
        }
        val complete = arr.setLength(newLen)
        if (desc.writable == false) arr.setLengthWritable(false)
        if (!complete) fail()
    }

    @Suppress("UNCHECKED_CAST")
    private fun writeData(target: Any?, key: String, value: Any?, attrs: Int) {
        when (target) {
            is JsObject -> target.defineOwn(key, value, attrs)
            is Prototype -> target.defineOwn(key, value, attrs)
            is JsArray -> target.defineOwn(key, value, attrs)
            is ObjectLike -> target.putMember(key, value)
            is MutableMap<*, *> -> (target as MutableMap<String, Any?>)[key] = value
            else -> {}
        }
    }

    private fun writeAccessor(target: Any?, key: String, getter: JsCallable?, setter: JsCallable?, attrs: Int) {
        when (target) {
            is JsObject -> target.defineOwnAccessor(key, getter, setter, attrs)
            is Prototype -> target.defineOwnAccessor(key, getter, setter, attrs)
            is JsArray -> target.defineOwnAccessor(key, getter, setter, attrs)
            else -> throw JsErrorException.typeError("Cannot define accessor property '$key' on this object")
        }
    }

    /** §10.1.6.3 ValidateAndApplyPropertyDescriptor. */
    private fun validateAndApply(
        cur: Own?, desc: Desc, extensible: Boolean, label: String,
        writeData: (Any?, Int) -> Unit, writeAccessor: (JsCallable?, JsCallable?, Int) -> Unit,
    ) {
        fun fail(): Nothing = throw JsErrorException.typeError("Cannot redefine property: $label")
        fun bits(attrs: Int, mask: Int, on: Boolean?): Int = if (on == null) attrs else if (on) attrs or mask else attrs and mask.inv()
        if (cur == null) {
            if (!extensible) throw JsErrorException.typeError("Cannot define property $label, object is not extensible")
            var attrs = bits(bits(0, Attrs.ENUMERABLE, desc.enumerable), Attrs.CONFIGURABLE, desc.configurable)
            if (desc.isAccessor) {
                writeAccessor(desc.getter, desc.setter, attrs)
            } else {
                attrs = bits(attrs, Attrs.WRITABLE, desc.writable)
                writeData(if (desc.hasValue) desc.value else JsUndefined, attrs)
            }
            return
        }
        val curAcc = cur.accessor
        var attrs = cur.attrs
        if ((attrs and Attrs.CONFIGURABLE) == 0) {
            if (desc.configurable == true) fail()
            if (desc.enumerable != null && desc.enumerable != ((attrs and Attrs.ENUMERABLE) != 0)) fail()
            if ((desc.isAccessor || desc.isData) && desc.isAccessor != (curAcc != null)) fail()
            if (curAcc != null) {
                if (desc.hasGet && desc.getter !== curAcc.getter) fail()
                if (desc.hasSet && desc.setter !== curAcc.setter) fail()
            } else if ((attrs and Attrs.WRITABLE) == 0) {
                if (desc.writable == true) fail()
                if (desc.hasValue && !Terms.sameValue(cur.value, desc.value)) fail()
            }
        }
        attrs = bits(bits(attrs, Attrs.ENUMERABLE, desc.enumerable), Attrs.CONFIGURABLE, desc.configurable)
        if (desc.isAccessor) {
            var g = curAcc?.getter
            var s = curAcc?.setter
            if (desc.hasGet) g = desc.getter
            if (desc.hasSet) s = desc.setter
            writeAccessor(g, s, attrs and Attrs.WRITABLE.inv())
        } else if (desc.isData) {
            if (curAcc != null) attrs = attrs and Attrs.WRITABLE.inv() // accessor -> data: writable defaults false
            attrs = bits(attrs, Attrs.WRITABLE, desc.writable)
            writeData(if (desc.hasValue) desc.value else if (curAcc != null) JsUndefined else cur.value, attrs)
        } else if (curAcc != null) {
            writeAccessor(curAcc.getter, curAcc.setter, attrs)
        } else {
            writeData(cur.value, attrs)
        }
    }

    private const val ATTR_MASK = Attrs.WRITABLE or Attrs.ENUMERABLE or Attrs.CONFIGURABLE
}
