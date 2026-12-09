// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * JavaScript object. Own string-keyed properties live in [props] (insertion order), symbol-keyed
 * ones in [symbols]; each entry is a [PropertySlot] carrying value, attribute bits and tombstone
 * flag. Identity semantics: no structural `equals`/`hashCode`/`toString`, objects may be cyclic.
 *
 * Lookup order: own slots (tombstoned ones skip to the prototype), then
 * [resolveOwnIntrinsic] (names a subclass exposes as own without storing them), then the prototype
 * chain.
 *
 * Own keys are reported in OrdinaryOwnPropertyKeys order: array indices ascending, strings in
 * insertion order, then symbols ([ownKeys], [ownPropertyKeys], [toMap], [jsEntries]).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsObject.java. Dropped: the `Map` interface
 * and `Engine.toJava` unwrapping (Java interop, J.017), ES2022 private state (class syntax out).
 */
internal open class JsObject(
    seed: Map<String, Any?>? = null,
    proto: ObjectLike? = JsObjectPrototype,
) : ObjectLike {

    private var props: LinkedHashMap<String, PropertySlot>? = null

    /** Symbol-keyed properties by [JsSymbol] identity, kept apart from [props] so nothing that walks names reaches them. */
    private var symbols: LinkedHashMap<JsSymbol, PropertySlot>? = null

    override var prototype: ObjectLike? = proto

    private var nonExtensible = false
    private var sealed = false
    private var frozen = false

    init {
        if (!seed.isNullOrEmpty()) {
            val p = LinkedHashMap<String, PropertySlot>(seed.size)
            for ((k, v) in seed) p[k] = DataSlot(k, v)
            props = p
        }
    }

    /** Whether JS sees `typeof === "function"`. Overridden by function objects. */
    open val isJsFunction: Boolean get() = false

    /**
     * True iff this object exposes [name] as an own intrinsic (not stored in [props]). Derived from
     * [resolveOwnIntrinsic]: single source of truth.
     */
    open fun hasOwnIntrinsic(name: String): Boolean = resolveOwnIntrinsic(name) != null

    /**
     * Subclass hook for own members not stored in [props] (`length`, `name`, ...). Level-local, no
     * prototype walk; `null` = not an own intrinsic.
     */
    protected open fun resolveOwnIntrinsic(name: String): Any? = null

    /** Names this subclass exposes as own intrinsics; the discovery seam for descriptor enumeration. */
    protected open fun ownIntrinsicNames(): Iterable<String> = emptyList()

    // ---- symbol-keyed state

    fun hasSymbol(sym: JsSymbol): Boolean = ownSymbolSlot(sym) != null

    /** Own slot for a symbol key, or `null` when absent. */
    fun ownSymbolSlot(sym: JsSymbol): PropertySlot? {
        val s = symbols?.get(sym)
        return if (s == null || s.tombstoned) null else s
    }

    /**
     * Own store only (the copy seams `Object.assign` and spread want exactly this). [ctx] must be
     * the live context: an accessor's getter only runs with one.
     */
    fun getSymbol(sym: JsSymbol, ctx: CoreContext?): Any? {
        val s = ownSymbolSlot(sym) ?: return JsUndefined
        return s.read(this, ctx)
    }

    /**
     * `[[Get]]` for a symbol key: own store, then the prototype chain. Presence is the slot, never
     * the value, so a stored `null` shadows an inherited entry.
     */
    fun getSymbolMember(sym: JsSymbol, receiver: Any?, ctx: CoreContext?): Any? {
        var o: ObjectLike? = this
        while (o != null) {
            if (o is JsObject) {
                val s = o.ownSymbolSlot(sym)
                if (s != null) return s.read(receiver, ctx)
            }
            o = o.prototype
        }
        return JsUndefined
    }

    /**
     * §10.1.9.2 OrdinarySetWithOwnDescriptor for a symbol key with `this` as receiver: an inherited
     * setter runs with the receiver, an inherited non-writable data property rejects, anything else
     * creates an own default-attribute slot.
     */
    fun setSymbol(sym: JsSymbol, value: Any?, ctx: CoreContext?, strict: Boolean) {
        var o: ObjectLike? = this
        while (o != null) {
            val jo = o as? JsObject
            val s = jo?.ownSymbolSlot(sym)
            if (jo != null && s != null) {
                if (s is AccessorSlot) {
                    s.write(this, value, ctx, strict)
                    return
                }
                if (!s.isWritable) {
                    if (strict) throw JsErrorException.typeError("Cannot assign to read only property '$sym'")
                    return
                }
                if (jo === this) {
                    s.write(this, value, ctx, strict)
                    return
                }
                break // inherited writable data property: shadow it with an own slot
            }
            o = o.prototype
        }
        if (nonExtensible) {
            if (strict) throw JsErrorException.typeError("Cannot add property $sym, object is not extensible")
            return
        }
        defineOwnSymbol(sym, value, Attrs.DEFAULT)
    }

    /** Low-level data-descriptor write for a symbol key (the `Object.defineProperty` seam). */
    fun defineOwnSymbol(sym: JsSymbol, value: Any?, attrs: Int) {
        val map = symbols ?: LinkedHashMap<JsSymbol, PropertySlot>().also { symbols = it }
        val s = map[sym] as? DataSlot ?: DataSlot(sym.toString()).also { map[sym] = it }
        s.value = value
        s.attrs = attrs
        s.tombstoned = false
    }

    /** Low-level accessor-descriptor write for a symbol key. */
    fun defineOwnSymbolAccessor(sym: JsSymbol, getter: JsCallable?, setter: JsCallable?, attrs: Int) {
        val map = symbols ?: LinkedHashMap<JsSymbol, PropertySlot>().also { symbols = it }
        val s = map[sym] as? AccessorSlot ?: AccessorSlot(sym.toString()).also { map[sym] = it }
        s.getter = getter
        s.setter = setter
        s.attrs = attrs
        s.tombstoned = false
    }

    fun removeSymbol(sym: JsSymbol, strict: Boolean): Boolean {
        val s = ownSymbolSlot(sym) ?: return true
        if (!s.isConfigurable) {
            if (strict) throw JsErrorException.typeError("Cannot delete property '$sym'")
            return false
        }
        symbols!!.remove(sym)?.tombstoned = true
        return true
    }

    /** Own enumerable symbol keys (the partition CopyDataProperties and `Object.assign` copy). */
    fun ownEnumerableSymbols(): List<JsSymbol> =
        symbols?.entries?.filter { !it.value.tombstoned && it.value.isEnumerable }?.map { it.key } ?: emptyList()

    /** Attribute bits of an own symbol key; 0 when absent. */
    fun ownSymbolAttrs(sym: JsSymbol): Int = ownSymbolSlot(sym)?.attrs ?: 0

    /** Own symbol keys in insertion order (`Object.getOwnPropertySymbols`). */
    fun ownSymbols(): List<JsSymbol> =
        symbols?.entries?.filter { !it.value.tombstoned }?.map { it.key } ?: emptyList()

    // ---- reads

    override fun getMember(name: String): Any? {
        val s = props?.get(name)
        if (s != null) {
            // Tombstoned: a deleted intrinsic. Skip the stale value and the intrinsic hook.
            if (s.tombstoned) return prototype?.getMember(name)
            // Raw-value semantic: accessors have no extractable value.
            return (s as? DataSlot)?.value
        }
        if (name == PROTO) return prototype
        resolveOwnIntrinsic(name)?.let { return it }
        return prototype?.getMember(name)
    }

    override fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? {
        val s = props?.get(name)
        if (s != null) {
            if (s.tombstoned) return prototype?.getMember(name, receiver, ctx)
            return s.read(receiver, ctx)
        }
        if (name == PROTO) return prototype
        resolveOwnIntrinsic(name)?.let { return it }
        return prototype?.getMember(name, receiver, ctx)
    }

    /** Own slot for [name], or `null` when absent or tombstoned (slot identity for descriptor edits). */
    fun getOwnSlot(name: String): PropertySlot? {
        val s = props?.get(name)
        return if (s == null || s.tombstoned) null else s
    }

    /** True iff [name] is an own property: a live own slot or a subclass intrinsic. */
    override fun isOwnProperty(name: String): Boolean {
        val s = props?.get(name)
        if (s != null) return !s.tombstoned
        return hasOwnIntrinsic(name)
    }

    fun isTombstoned(name: String): Boolean = props?.get(name)?.tombstoned == true

    /** Removes the tombstone for [name]; used when a write reanimates a deleted entry. */
    fun clearTombstone(name: String) {
        val s = props?.get(name)
        if (s != null && s.tombstoned) props!!.remove(name)
    }

    /** True iff [name] has a live own slot (excludes intrinsics). */
    fun ownContainsKey(name: String): Boolean {
        val s = props?.get(name)
        return s != null && !s.tombstoned
    }

    /** Number of live own string-keyed slots. */
    val size: Int get() = props?.values?.count { !it.tombstoned } ?: 0

    // ---- writes

    override fun putMember(name: String, value: Any?) = putMember(name, value, null, false)

    override fun putMember(name: String, value: Any?, ctx: CoreContext?, strict: Boolean) {
        if (name == PROTO) {
            // QUIRK Q221 (fixed): `o.__proto__ = x` on a non-extensible object or creating a cycle
            // was accepted (the cycle hangs every later lookup).
            if (value is ObjectLike || value == null) setPrototypeChecked(value as ObjectLike?)
            return
        }
        val s = props?.get(name)
        val keyExists = s != null && !s.tombstoned
        // Existing accessor: run the setter. QUIRK Q222 (fixed): upstream rejected the write first
        // on a frozen object, though freezing leaves accessor setters callable (§10.1.9.2).
        if (keyExists && s is AccessorSlot) {
            s.write(this, value, ctx, strict)
            return
        }
        if (frozen) {
            if (strict) failReadOnly(name)
            return
        }
        // Intrinsic-backed properties count as existing for extensibility but honor their spec
        // attributes. Tombstoned slots count as missing.
        // QUIRK Q225 (fixed): a tombstoned (deleted) intrinsic still counted as intrinsic here, so
        // re-assigning it was rejected by the intrinsic's non-writable attributes.
        val intrinsic = s == null && hasOwnIntrinsic(name)
        if (nonExtensible && !keyExists && !intrinsic) {
            if (strict) failNotExtensible(name)
            return
        }
        if (keyExists && !s!!.isWritable) {
            if (strict) failReadOnly(name)
            return
        }
        if (intrinsic && (getOwnAttrs(name) and Attrs.WRITABLE) == 0) {
            if (strict) failReadOnly(name)
            return
        }
        if (s == null) {
            val map = props ?: LinkedHashMap<String, PropertySlot>().also { props = it }
            map[name] = DataSlot(name, value)
        } else {
            // Reuse the slot: clears a tombstone, preserves attrs.
            (s as DataSlot).value = value
            s.tombstoned = false
        }
    }

    /** Raw replace-or-add of a data slot (literal init, host back door): no attribute or extensibility checks. */
    fun put(name: String, value: Any?) {
        val map = props ?: LinkedHashMap<String, PropertySlot>().also { props = it }
        val s = map[name]
        if (s is DataSlot) {
            s.value = value
            s.tombstoned = false
        } else {
            map[name] = DataSlot(name, value)
        }
    }

    private fun setPrototypeChecked(proto: ObjectLike?) {
        if (proto === prototype) return
        if (nonExtensible) throw JsErrorException.typeError("#<Object> is not extensible")
        var p = proto
        while (p != null) {
            if (p === this) throw JsErrorException.typeError("Cyclic __proto__ value")
            p = p.prototype
        }
        prototype = proto
    }

    /** Attribute bits of [name]; all-true when the key was never touched by define/seal/freeze. */
    fun getAttrs(name: String): Int = props?.get(name)?.attrs ?: Attrs.DEFAULT

    /**
     * Spec attribute bits of an own property. Default reads the slot; built-in subclasses override
     * to give their intrinsics tighter attributes (declared via [hasOwnIntrinsic]).
     */
    open fun getOwnAttrs(name: String): Int = getAttrs(name)

    /** True iff non-default attributes were recorded for [name]. */
    fun hasExplicitAttrs(name: String): Boolean {
        val s = props?.get(name)
        return s != null && s.attrs != Attrs.DEFAULT
    }

    /** Stores attribute bits on [name]'s slot, creating a data slot if absent and non-default. */
    fun setAttrs(name: String, attrs: Int) {
        var s = props?.get(name)
        if (s == null) {
            if (attrs == Attrs.DEFAULT) return
            val map = props ?: LinkedHashMap<String, PropertySlot>().also { props = it }
            s = DataSlot(name)
            map[name] = s
        }
        s.attrs = attrs
    }

    fun isWritable(name: String): Boolean = (getAttrs(name) and Attrs.WRITABLE) != 0

    /** Routes through [getOwnAttrs] so subclass overrides apply. */
    fun isEnumerable(name: String): Boolean = (getOwnAttrs(name) and Attrs.ENUMERABLE) != 0

    fun isConfigurable(name: String): Boolean = (getAttrs(name) and Attrs.CONFIGURABLE) != 0

    /**
     * Data-descriptor write for `Object.defineProperty`: bypasses `[[Set]]` checks (the caller has
     * validated extensibility and configurability). Replaces a prior accessor slot.
     */
    open fun defineOwn(name: String, value: Any?, attrs: Int) {
        val map = props ?: LinkedHashMap<String, PropertySlot>().also { props = it }
        val s = map[name] as? DataSlot ?: DataSlot(name).also { map[name] = it }
        s.value = value
        s.attrs = attrs
        s.tombstoned = false
    }

    /** Installs [slot] as the own property of its name (replacing any). */
    protected fun putSlot(slot: PropertySlot) {
        val map = props ?: LinkedHashMap<String, PropertySlot>().also { props = it }
        map[slot.name] = slot
    }

    /** Accessor-descriptor write: installs or updates an [AccessorSlot], replacing a prior data slot. */
    fun defineOwnAccessor(name: String, getter: JsCallable?, setter: JsCallable?, attrs: Int) {
        val map = props ?: LinkedHashMap<String, PropertySlot>().also { props = it }
        val s = map[name] as? AccessorSlot ?: AccessorSlot(name).also { map[name] = it }
        s.getter = getter
        s.setter = setter
        s.attrs = attrs
        s.tombstoned = false
    }

    // ---- integrity levels

    override val isExtensible: Boolean get() = !nonExtensible

    override val isSealed: Boolean get() = sealed || frozen

    override val isFrozen: Boolean get() = frozen

    /** Monotonic: only `false` has an effect. */
    override fun setExtensible(extensible: Boolean) {
        if (extensible) return
        nonExtensible = true
    }

    override fun setSealed(sealed: Boolean) {
        if (!sealed) return
        nonExtensible = true
        this.sealed = true
        for (s in liveSlots()) s.attrs = s.attrs and Attrs.CONFIGURABLE.inv()
    }

    override fun setFrozen(frozen: Boolean) {
        if (!frozen) return
        nonExtensible = true
        sealed = true
        this.frozen = true
        for (s in liveSlots()) {
            s.attrs = s.attrs and Attrs.CONFIGURABLE.inv()
            // writable is N/A for accessors
            if (s is DataSlot) s.attrs = s.attrs and Attrs.WRITABLE.inv()
        }
    }

    private fun liveSlots(): List<PropertySlot> {
        val out = ArrayList<PropertySlot>()
        props?.values?.forEach { if (!it.tombstoned) out.add(it) }
        symbols?.values?.forEach { if (!it.tombstoned) out.add(it) }
        return out
    }

    // ---- delete

    override fun removeMember(name: String) = removeMember(name, null, false)

    override fun removeMember(name: String, ctx: CoreContext?, strict: Boolean) {
        val s = props?.get(name)
        if (s != null && s.tombstoned) return
        val intrinsic = hasOwnIntrinsic(name)
        if (s == null && !intrinsic) return
        // Slot attrs win when present, else the intrinsic's own defaults. Sealed/frozen cleared the
        // configurable bit on every slot already.
        val attrs = if (s != null) s.attrs else getOwnAttrs(name)
        if ((attrs and Attrs.CONFIGURABLE) == 0) {
            if (strict) failNotConfigurable(name)
            return
        }
        if (intrinsic) {
            // Tombstone, else the intrinsic would shine through after `delete`; a later assignment
            // clears it in putMember.
            val map = props ?: LinkedHashMap<String, PropertySlot>().also { props = it }
            val ds = s as? DataSlot ?: DataSlot(name).also { map[name] = it }
            ds.value = null
            ds.attrs = Attrs.DEFAULT
            ds.tombstoned = true
        } else {
            // QUIRK Q224 (fixed): flag the removed slot so a running jsEntries iterator that already
            // holds it skips it; upstream still yielded deleted properties.
            props!!.remove(name)?.tombstoned = true
        }
    }

    // ---- enumeration

    /** Live own string keys in OrdinaryOwnPropertyKeys order (no symbols, no intrinsics). */
    fun ownKeys(): List<String> {
        val p = props
        if (p == null || p.isEmpty()) return emptyList()
        val keys = ArrayList<String>(p.size)
        for (s in p.values) if (!s.tombstoned) keys.add(s.name)
        return orderedOwnKeys(keys)
    }

    /**
     * [ownKeys] plus the subclass intrinsics (`length`, `name`, `prototype`, ...) that are not stored
     * (`Object.getOwnPropertyNames` seam); intrinsics first.
     */
    fun allOwnKeys(): List<String> {
        val stored = ownKeys()
        var out: ArrayList<String>? = null
        for (n in ownIntrinsicNames()) {
            if (props?.containsKey(n) == true || !hasOwnIntrinsic(n)) continue
            (out ?: ArrayList<String>().also { out = it }).add(n)
        }
        val o = out ?: return stored
        o.addAll(stored)
        return o
    }

    /** Own keys, spec order: string keys then symbols. Elements are `String` or [JsSymbol]. */
    fun ownPropertyKeys(): List<Any> {
        val out = ArrayList<Any>(ownKeys())
        out.addAll(ownSymbols())
        return out
    }

    /**
     * Own data snapshot in key order (QUIRK Q220: upstream reported insertion order, not
     * OrdinaryOwnPropertyKeys order). Accessors surface as `null`; spec iteration that must run
     * getters uses [jsEntries].
     */
    override fun toMap(): Map<String, Any?> {
        val p = props
        if (p == null || p.isEmpty()) return emptyMap()
        val view = LinkedHashMap<String, Any?>(p.size)
        for (k in ownKeys()) view[k] = (p[k] as? DataSlot)?.value
        return view
    }

    /** Raw own value (accessors and absent keys: `null`). */
    fun get(name: String): Any? {
        val s = props?.get(name)
        return if (s == null || s.tombstoned) null else (s as? DataSlot)?.value
    }

    /** Raw-value iteration for host inspection (accessors yield `null`). */
    fun jsEntries(): Iterable<KeyValue> = jsEntries(null)

    /**
     * Enumerable own string entries in OrdinaryOwnPropertyKeys order (the back end of
     * `Object.keys/values/entries/assign` and for-in). With [ctx], accessors run their getters;
     * without, they yield `null`. Values are read at yield time, and enumerability / tombstones are
     * re-checked then, so mutations by callbacks during iteration are observed.
     */
    open fun jsEntries(ctx: CoreContext?): Iterable<KeyValue> = Iterable {
        object : Iterator<KeyValue> {
            val source = orderedSlotsForIteration().iterator()
            var index = 0
            var peeked: PropertySlot? = null

            fun advance(): Boolean {
                while (source.hasNext()) {
                    val s = source.next()
                    if (s.tombstoned) continue
                    if (!isEnumerable(s.name)) continue
                    peeked = s
                    return true
                }
                peeked = null
                return false
            }

            override fun hasNext(): Boolean = peeked != null || advance()

            override fun next(): KeyValue {
                if (peeked == null && !advance()) throw NoSuchElementException()
                val s = peeked!!
                peeked = null
                val v = if (ctx != null) s.read(this@JsObject, ctx) else (s as? DataSlot)?.value
                return KeyValue(this@JsObject, index++, s.name, v)
            }
        }
    }

    private fun orderedSlotsForIteration(): List<PropertySlot> {
        val p = props
        if (p == null || p.isEmpty()) return emptyList()
        val live = p.values.filter { !it.tombstoned }
        val order = orderedOwnKeys(live.map { it.name })
        if (order.size < 2) return live
        val byName = HashMap<String, PropertySlot>(live.size)
        for (s in live) byName[s.name] = s
        return order.map { byName.getValue(it) }
    }

    companion object {
        const val WRITABLE: Int = Attrs.WRITABLE
        const val ENUMERABLE: Int = Attrs.ENUMERABLE
        const val CONFIGURABLE: Int = Attrs.CONFIGURABLE
        const val ATTRS_DEFAULT: Int = Attrs.DEFAULT

        private const val PROTO = "__proto__"

        /** Strict-mode `[[Set]]` rejection: assigning a non-writable / frozen property. */
        fun failReadOnly(name: String): Nothing =
            throw JsErrorException.typeError("Cannot assign to read only property '$name'")

        /** Strict-mode `[[Set]]` rejection: adding a key to a non-extensible object. */
        fun failNotExtensible(name: String): Nothing =
            throw JsErrorException.typeError("Cannot add property $name, object is not extensible")

        /** Strict-mode `[[Delete]]` rejection: removing a non-configurable property. */
        fun failNotConfigurable(name: String): Nothing =
            throw JsErrorException.typeError("Cannot delete property '$name' of [object Object]")

        /** `new JsBuiltinMethod(name, length, delegate)` for built-in switch cases. */
        fun method(methodName: String, length: Int, delegate: JsCallable): JsBuiltinMethod =
            JsBuiltinMethod(methodName, length, delegate)
    }
}
