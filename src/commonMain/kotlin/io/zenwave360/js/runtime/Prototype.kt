// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Base class for built-in prototype objects. Two-tier storage:
 *  - [builtins]: install-time members set by the subclass constructor via [install] /
 *    [installAccessor] / [installConstructor]; never mutated afterwards.
 *  - per-[Engine] user props ([userProps]): user writes (`Array.prototype.foo = ...`), kept on the
 *    current engine so one engine's prototype pollution is invisible to others. They win over
 *    [builtins]; a tombstoned slot shadows a deleted built-in.
 *
 * Method identity (`Foo.prototype.bar === Foo.prototype.bar`) holds because each lookup returns the
 * same lazily wrapped [JsBuiltinMethod].
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Prototype.java. Deviations: no thread-local
 * engine / `volatile` flags (common code; see the `Engine` stub, J.009), lazy wrappers use
 * `lazy` instead of hand-rolled double-checked locking.
 */
internal abstract class Prototype(private val parent: Prototype?) : ObjectLike {

    /** Install-time built-in members: [LazyRef], [ConstructorRef], [AccessorSlot] or plain values. */
    private val builtins = LinkedHashMap<String, Any?>()

    /** Engineless fallback for user-prop writes issued outside any JS execution. */
    private var orphanUserProps: LinkedHashMap<String, PropertySlot>? = null

    override val prototype: ObjectLike? get() = parent

    /** The current engine's user-property overlay for this prototype, `null` when none. */
    private fun userProps(): LinkedHashMap<String, PropertySlot>? {
        if (!anyUserProps) return null
        val engine = Engine.current
        if (engine != null) return engine.protoUserProps(this, false)
        return orphanUserProps
    }

    /** Same as [userProps] but creates the overlay on demand. */
    private fun userPropsForWrite(): LinkedHashMap<String, PropertySlot> {
        anyUserProps = true
        val engine = Engine.current
        if (engine != null) return engine.protoUserProps(this, true)!!
        return orphanUserProps ?: LinkedHashMap<String, PropertySlot>().also { orphanUserProps = it }
    }

    override fun putMember(name: String, value: Any?) = putMember(name, value, null, false)

    /**
     * QUIRK Q223 (fixed): upstream overwrote the slot with a plain data slot, ignoring non-writable
     * attributes (user-defined or built-in) and replacing accessors instead of running the setter.
     */
    override fun putMember(name: String, value: Any?, ctx: CoreContext?, strict: Boolean) {
        val existing = userProps()?.get(name)?.takeIf { !it.tombstoned }
        if (existing is AccessorSlot) {
            existing.write(this, value, ctx, strict)
            return
        }
        if (existing != null && !existing.isWritable) {
            if (strict) JsObject.failReadOnly(name)
            return
        }
        if (existing == null) {
            val builtin = builtins[name]
            if (builtin is AccessorSlot) {
                builtin.write(this, value, ctx, strict)
                return
            }
            val userSlot = userProps()?.get(name)
            if (userSlot == null && builtins.containsKey(name) && (defaultAttrs(name) and Attrs.WRITABLE) == 0) {
                if (strict) JsObject.failReadOnly(name)
                return
            }
        }
        val props = userPropsForWrite()
        if (isCanonicalNumericKey(name)) markNumericPolluted()
        val slot = props[name]
        if (slot is DataSlot) {
            slot.value = value
            slot.tombstoned = false
        } else {
            props[name] = DataSlot(name, value)
        }
    }

    override fun removeMember(name: String) {
        val userProps = userProps()
        val existing = userProps?.get(name)
        if (existing != null && existing.tombstoned) return
        val inUser = existing != null
        // Even with a user slot, the built-in underneath would re-emerge on a plain drop: tombstone.
        val shadowsBuiltin = builtins.containsKey(name)
        if (!inUser && !shadowsBuiltin) return
        if (shadowsBuiltin && (getOwnAttrs(name) and Attrs.CONFIGURABLE) == 0) return
        if (shadowsBuiltin) {
            if (existing is DataSlot) {
                existing.value = null
                existing.tombstoned = true
            } else {
                val ts = DataSlot(name)
                ts.tombstoned = true
                userPropsForWrite()[name] = ts
            }
        } else {
            userProps!!.remove(name)
        }
    }

    override fun toMap(): Map<String, Any?> {
        val userProps = userProps()
        if (userProps == null || userProps.isEmpty()) return emptyMap()
        val keys = ArrayList<String>(userProps.size)
        for (s in userProps.values) if (!s.tombstoned) keys.add(s.name)
        val view = LinkedHashMap<String, Any?>(keys.size)
        for (k in orderedOwnKeys(keys)) view[k] = (userProps[k] as? DataSlot)?.value
        return view
    }

    final override fun getMember(name: String): Any? {
        val s = userProps()?.get(name)
        if (s != null) {
            if (s.tombstoned) return parent?.getMember(name)
            return (s as? DataSlot)?.value
        }
        resolveBuiltin(name, null)?.let { return it }
        return parent?.getMember(name)
    }

    override fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? {
        val s = userProps()?.get(name)
        if (s != null) {
            if (s.tombstoned) return parent?.getMember(name, receiver, ctx)
            return s.read(receiver, ctx)
        }
        val builtin = resolveBuiltin(name, ctx)
        // Built-in accessor: getter sees the user receiver.
        if (builtin is AccessorSlot) return builtin.read(receiver, ctx)
        if (builtin != null) return builtin
        return parent?.getMember(name, receiver, ctx)
    }

    private fun resolveBuiltin(name: String, ctx: CoreContext?): Any? =
        when (val result = builtins[name]) {
            is LazyRef -> result.resolve()
            // Constructor instances are per engine: resolve on every access, never cache.
            is ConstructorRef -> (ctx?.engine ?: Engine.current)?.builtinConstructor(result.globalName)
            else -> result
        }

    /**
     * Data-descriptor write into the per-engine user props, keeping [attrs] (the
     * `Object.defineProperty` seam: [putMember] carries no attributes).
     */
    fun defineOwn(name: String, value: Any?, attrs: Int) {
        val props = userPropsForWrite()
        if (isCanonicalNumericKey(name)) markNumericPolluted()
        val s = props[name] as? DataSlot ?: DataSlot(name).also { props[name] = it }
        s.value = value
        s.attrs = attrs
        s.tombstoned = false
    }

    /** Accessor-descriptor write into the per-engine user props. */
    fun defineOwnAccessor(name: String, getter: JsCallable?, setter: JsCallable?, attrs: Int) {
        val props = userPropsForWrite()
        if (isCanonicalNumericKey(name)) markNumericPolluted()
        val s = props[name] as? AccessorSlot ?: AccessorSlot(name).also { props[name] = it }
        s.getter = getter
        s.setter = setter
        s.attrs = attrs
        s.tombstoned = false
    }

    /**
     * Own slot at [name] (data or accessor): a user slot, else an install-time accessor; `null` when
     * absent or tombstoned. Same shape as [JsObject.getOwnSlot].
     */
    fun getOwnSlot(name: String): PropertySlot? {
        val s = userProps()?.get(name)
        if (s != null) return if (s.tombstoned) null else s
        return builtins[name] as? AccessorSlot
    }

    /** Installs a built-in method; the [JsBuiltinMethod] wrapper is allocated on first access. */
    protected fun install(name: String, length: Int, delegate: JsCallable) {
        builtins[name] = LazyRef { JsBuiltinMethod(name, length, delegate) }
    }

    /** [install] under [key] with a distinct function `name` (well-known symbol methods: `@@match` named `[Symbol.match]`). */
    protected fun install(key: String, functionName: String, length: Int, delegate: JsCallable) {
        builtins[key] = LazyRef { JsBuiltinMethod(functionName, length, delegate) }
    }

    /** Installs [name] as the same function object as the already installed [existing] (`toGMTString` = `toUTCString`). */
    protected fun installAlias(name: String, existing: String) {
        builtins[name] = builtins[existing]
    }

    /** Installs a built-in data member. For `constructor` back-references use [installConstructor]. */
    protected fun install(name: String, value: Any?) {
        builtins[name] = value
    }

    /** Installs a built-in accessor descriptor (e.g. `RegExp.prototype.source`, `Map.prototype.size`). */
    protected fun installAccessor(name: String, getter: JsCallable?, setter: JsCallable?, attrs: Int) {
        val s = AccessorSlot(name)
        s.getter = getter
        s.setter = setter
        s.attrs = attrs
        builtins[name] = s
    }

    /** Installs the `constructor` back-reference to the built-in registered as [globalName] in each engine. */
    protected fun installConstructor(globalName: String) {
        builtins["constructor"] = ConstructorRef(globalName)
    }

    /**
     * Attribute bits of an own property: user slot attrs; an install-time accessor's attrs; else
     * [defaultAttrs].
     */
    fun getOwnAttrs(name: String): Int {
        val s = userProps()?.get(name)
        if (s != null && !s.tombstoned) return s.attrs
        val builtin = builtins[name]
        if (builtin is AccessorSlot) return builtin.attrs
        return defaultAttrs(name)
    }

    /** Class default for install-time members: writable + configurable (spec for built-in methods). */
    protected open fun defaultAttrs(name: String): Int = Attrs.WRITABLE or Attrs.CONFIGURABLE

    /** True iff [name] is own on this prototype (user-added or built-in); does not walk the chain. */
    override fun isOwnProperty(name: String): Boolean {
        val s = userProps()?.get(name)
        if (s != null) return !s.tombstoned
        return builtins.containsKey(name)
    }

    /**
     * Own string keys in OrdinaryOwnPropertyKeys order: install-time built-ins (minus deleted ones)
     * plus user-added props (`Object.getOwnPropertyNames` seam; [toMap] only lists user props).
     */
    fun ownKeys(): List<String> {
        val user = userProps()
        val keys = ArrayList<String>(builtins.size + (user?.size ?: 0))
        for (k in builtins.keys) if (user?.get(k)?.tombstoned != true) keys.add(k)
        if (user != null) for (s in user.values) if (!s.tombstoned && !builtins.containsKey(s.name)) keys.add(s.name)
        return orderedOwnKeys(keys)
    }

    /** Lazily resolved built-in; caches its own resolution so [builtins] never mutates. */
    private class LazyRef(supplier: () -> Any?) {
        private val value by lazy(supplier)
        fun resolve(): Any? = value
    }

    /** Marker for the `constructor` cross-reference, resolved per engine. */
    private class ConstructorRef(val globalName: String)

    companion object {
        /**
         * Monotonic fast-path flag: false until any engine installs a user property on any built-in
         * prototype, so lookups skip overlay resolution in the common case.
         */
        private var anyUserProps = false

        private var orphanNumericPropPolluted = false

        /**
         * True iff user code installed a canonical numeric key on a built-in prototype in the
         * current engine session; lets array iteration helpers skip the HasProperty proto-walk.
         */
        fun isNumericPropPolluted(): Boolean {
            if (orphanNumericPropPolluted) return true
            return Engine.current?.numericPropPolluted == true
        }

        private fun markNumericPolluted() {
            val engine = Engine.current
            if (engine != null) engine.numericPropPolluted = true else orphanNumericPropPolluted = true
        }

        /** Canonical decimal integer of up to 10 digits (`"0"`, not `"01"`, `"+1"`, `"-1"`, `"1.0"`). */
        private fun isCanonicalNumericKey(name: String): Boolean {
            val n = name.length
            if (n == 0 || n > 10) return false
            for (c in name) if (c < '0' || c > '9') return false
            return n == 1 || name[0] != '0'
        }
    }
}
