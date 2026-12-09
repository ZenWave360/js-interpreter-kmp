// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Base class for built-in prototype objects. The singleton is an immutable template shared by all
 * engines; every mutable part lives per [Engine]:
 *  - [builtins]: install-time members set by the subclass constructor via [install] /
 *    [installAccessor] / [installConstructor] / [installObject]; never mutated afterwards. Function
 *    objects, accessor slots and object members are stored as immutable refs (name, length, Kotlin
 *    body) and materialized once per engine ([Engine.intrinsic]).
 *  - per-[Engine] user props ([userProps]): user writes (`Array.prototype.foo = ...`), kept on the
 *    current engine so one engine's prototype pollution is invisible to others. They win over
 *    [builtins]; a tombstoned slot shadows a deleted built-in.
 *
 * Method identity (`Foo.prototype.bar === Foo.prototype.bar`) holds per engine. Outside any engine
 * (host inspection) reads materialize fresh, uncached objects and writes are rejected: no mutable
 * state is shared between engines or threads.
 *
 * QUIRK Q532 (fixed): upstream cached the lazily created built-in method objects on the shared
 * singleton prototypes (plus a process-global "any user props" flag and an engineless overlay), so
 * mutating a built-in function object (`delete RegExp.prototype.exec.length`) leaked to every engine,
 * and engines on different threads shared mutable objects unsynchronized.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Prototype.java. Deviations: no thread-local
 * engine / `volatile` flags (common code; see the `Engine` stub, J.009).
 */
internal abstract class Prototype(private val parent: Prototype?) : ObjectLike {

    /** Install-time built-in members: [MethodRef], [AccessorRef], [ObjectRef], [ConstructorRef] or immutable values. */
    private val builtins = LinkedHashMap<String, Any?>()

    override val prototype: ObjectLike? get() = parent

    /** The engine (realm) a member access runs in. */
    private fun realm(ctx: CoreContext?): Engine? = Engine.current ?: ctx?.engine

    /** [engine]'s user-property overlay for this prototype, `null` when none. */
    private fun userProps(engine: Engine?): LinkedHashMap<String, PropertySlot>? = engine?.protoUserProps(this, false)

    /** Same as [userProps] but creates the overlay on demand; a write needs an engine. */
    private fun userPropsForWrite(engine: Engine?): LinkedHashMap<String, PropertySlot> {
        checkNotNull(engine) { "built-in prototype $this modified outside a JS engine" }
        return engine.protoUserProps(this, true)!!
    }

    override fun putMember(name: String, value: Any?) = putMember(name, value, null, false)

    /**
     * QUIRK Q223 (fixed): upstream overwrote the slot with a plain data slot, ignoring non-writable
     * attributes (user-defined or built-in) and replacing accessors instead of running the setter.
     */
    override fun putMember(name: String, value: Any?, ctx: CoreContext?, strict: Boolean) {
        val engine = realm(ctx)
        val user = userProps(engine)
        val existing = user?.get(name)?.takeIf { !it.tombstoned }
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
            if (builtin is AccessorRef) {
                builtin.resolve(engine).write(this, value, ctx, strict)
                return
            }
            val userSlot = user?.get(name)
            if (userSlot == null && builtins.containsKey(name) && (defaultAttrs(name) and Attrs.WRITABLE) == 0) {
                if (strict) JsObject.failReadOnly(name)
                return
            }
        }
        val props = userPropsForWrite(engine)
        if (isCanonicalNumericKey(name)) engine!!.numericPropPolluted = true
        val slot = props[name]
        if (slot is DataSlot) {
            slot.value = value
            slot.tombstoned = false
        } else {
            props[name] = DataSlot(name, value)
        }
    }

    override fun removeMember(name: String) {
        val engine = Engine.current
        val userProps = userProps(engine)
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
                userPropsForWrite(engine)[name] = ts
            }
        } else {
            userProps!!.remove(name)
        }
    }

    override fun toMap(): Map<String, Any?> {
        val userProps = userProps(Engine.current)
        if (userProps == null || userProps.isEmpty()) return emptyMap()
        val keys = ArrayList<String>(userProps.size)
        for (s in userProps.values) if (!s.tombstoned) keys.add(s.name)
        val view = LinkedHashMap<String, Any?>(keys.size)
        for (k in orderedOwnKeys(keys)) view[k] = (userProps[k] as? DataSlot)?.value
        return view
    }

    final override fun getMember(name: String): Any? {
        val engine = Engine.current
        val s = userProps(engine)?.get(name)
        if (s != null) {
            if (s.tombstoned) return parent?.getMember(name)
            return (s as? DataSlot)?.value
        }
        val b = builtins[name]
        if (b is AccessorRef) return null // raw read: accessors yield null (ObjectLike contract)
        if (b != null) return resolveBuiltin(b, engine)
        return parent?.getMember(name)
    }

    override fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? {
        val engine = realm(ctx)
        val s = userProps(engine)?.get(name)
        if (s != null) {
            if (s.tombstoned) return parent?.getMember(name, receiver, ctx)
            return s.read(receiver, ctx)
        }
        val b = builtins[name]
        // Built-in accessor: getter sees the user receiver.
        if (b is AccessorRef) return b.resolve(engine).read(receiver, ctx)
        if (b != null) return resolveBuiltin(b, engine)
        return parent?.getMember(name, receiver, ctx)
    }

    /** [engine]'s built-in (install-time) member [name], ignoring user overrides (an intrinsic such as %Array.prototype.values%). */
    fun intrinsicMember(name: String, engine: Engine?): Any? = builtins[name]?.let { resolveBuiltin(it, engine) }

    /** [engine]'s object for install-time member [b] (fresh and uncached without an engine). */
    private fun resolveBuiltin(b: Any, engine: Engine?): Any? = when (b) {
        is MethodRef -> b.resolve(engine)
        is ObjectRef -> if (engine == null) b.factory() else engine.intrinsic(b, b.factory)
        is AccessorRef -> b.resolve(engine)
        // Constructor instances are per engine: resolve on every access, never cache.
        is ConstructorRef -> engine?.builtinConstructor(b.globalName)
        else -> b
    }

    /**
     * Data-descriptor write into the per-engine user props, keeping [attrs] (the
     * `Object.defineProperty` seam: [putMember] carries no attributes).
     */
    fun defineOwn(name: String, value: Any?, attrs: Int) {
        val engine = Engine.current
        val props = userPropsForWrite(engine)
        if (isCanonicalNumericKey(name)) engine!!.numericPropPolluted = true
        val s = props[name] as? DataSlot ?: DataSlot(name).also { props[name] = it }
        s.value = value
        s.attrs = attrs
        s.tombstoned = false
    }

    /** Accessor-descriptor write into the per-engine user props. */
    fun defineOwnAccessor(name: String, getter: JsCallable?, setter: JsCallable?, attrs: Int) {
        val engine = Engine.current
        val props = userPropsForWrite(engine)
        if (isCanonicalNumericKey(name)) engine!!.numericPropPolluted = true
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
        val engine = Engine.current
        val s = userProps(engine)?.get(name)
        if (s != null) return if (s.tombstoned) null else s
        return (builtins[name] as? AccessorRef)?.resolve(engine)
    }

    /** Installs a built-in method; its [JsBuiltinMethod] is created per engine on first access. */
    protected fun install(name: String, length: Int, delegate: JsCallable) {
        builtins[name] = MethodRef(name, length, delegate)
    }

    /** [install] under [key] with a distinct function `name` (well-known symbol methods: `@@match` named `[Symbol.match]`). */
    protected fun install(key: String, functionName: String, length: Int, delegate: JsCallable) {
        builtins[key] = MethodRef(functionName, length, delegate)
    }

    /** Installs [name] as the same function object as the already installed [existing] (`toGMTString` = `toUTCString`). */
    protected fun installAlias(name: String, existing: String) {
        builtins[name] = builtins[existing]
    }

    /**
     * Installs an immutable built-in data member (string, number, boolean). Functions use [install]
     * with a body, objects [installObject] (per-engine instances), `constructor` back-references
     * [installConstructor].
     */
    protected fun install(name: String, value: Any?) {
        require(value == null || value is String || value is Number || value is Boolean) {
            "mutable built-in member '$name' must be created per engine"
        }
        builtins[name] = value
    }

    /** Installs a built-in object member created once per engine by [factory] (`Array.prototype[@@unscopables]`). */
    protected fun installObject(name: String, factory: () -> JsObject) {
        builtins[name] = ObjectRef(factory)
    }

    /**
     * Installs a built-in accessor descriptor (e.g. `RegExp.prototype.source`, `Map.prototype.size`):
     * [getter] / [setter] become per-engine functions named `get <name>` / `set <name>`.
     */
    protected fun installAccessor(name: String, getter: JsCallable?, setter: JsCallable?, attrs: Int) {
        builtins[name] = AccessorRef(
            name,
            getter?.let { MethodRef("get $name", 0, it) },
            setter?.let { MethodRef("set $name", 1, it) },
            attrs,
        )
    }

    /** Installs the `constructor` back-reference to the built-in registered as [globalName] in each engine. */
    /** `caller` / `arguments` style accessor whose getter and setter are both %ThrowTypeError% (§10.2.4.1). */
    protected fun installThrowTypeErrorAccessor(name: String) {
        builtins[name] = AccessorRef(name, THROW_TYPE_ERROR, THROW_TYPE_ERROR, Attrs.CONFIGURABLE)
    }

    protected fun installConstructor(globalName: String) {
        builtins["constructor"] = ConstructorRef(globalName)
    }

    /**
     * Attribute bits of an own property: user slot attrs; an install-time accessor's attrs; else
     * [defaultAttrs].
     */
    fun getOwnAttrs(name: String): Int {
        val s = userProps(Engine.current)?.get(name)
        if (s != null && !s.tombstoned) return s.attrs
        val builtin = builtins[name]
        if (builtin is AccessorRef) return builtin.attrs
        return defaultAttrs(name)
    }

    /** Class default for install-time members: writable + configurable (spec for built-in methods). */
    protected open fun defaultAttrs(name: String): Int = Attrs.WRITABLE or Attrs.CONFIGURABLE

    /** True iff [name] is own on this prototype (user-added or built-in); does not walk the chain. */
    override fun isOwnProperty(name: String): Boolean {
        val s = userProps(Engine.current)?.get(name)
        if (s != null) return !s.tombstoned
        return builtins.containsKey(name)
    }

    /**
     * Own string keys in OrdinaryOwnPropertyKeys order: install-time built-ins (minus deleted ones)
     * plus user-added props (`Object.getOwnPropertyNames` seam; [toMap] only lists user props).
     */
    fun ownKeys(): List<String> {
        val user = userProps(Engine.current)
        val keys = ArrayList<String>(builtins.size + (user?.size ?: 0))
        for (k in builtins.keys) if (user?.get(k)?.tombstoned != true) keys.add(k)
        if (user != null) for (s in user.values) if (!s.tombstoned && !builtins.containsKey(s.name)) keys.add(s.name)
        return orderedOwnKeys(keys)
    }

    /** Immutable recipe of a built-in method; its function object is created once per engine. */
    private class MethodRef(val name: String, val length: Int, val delegate: JsCallable) {
        fun create(): JsBuiltinMethod = JsBuiltinMethod(name, length, delegate)

        fun resolve(engine: Engine?): JsBuiltinMethod =
            if (engine == null) create() else engine.intrinsic(this, ::create) as JsBuiltinMethod
    }

    /** Immutable recipe of a built-in accessor; its slot and getter / setter functions are per engine. */
    private class AccessorRef(val name: String, val getter: MethodRef?, val setter: MethodRef?, val attrs: Int) {
        private fun create(engine: Engine?): AccessorSlot {
            val s = AccessorSlot(name, getter?.resolve(engine), setter?.resolve(engine))
            s.attrs = attrs
            return s
        }

        fun resolve(engine: Engine?): AccessorSlot =
            if (engine == null) create(null) else engine.intrinsic(this) { create(engine) } as AccessorSlot
    }

    /** A built-in object member, created once per engine. */
    private class ObjectRef(val factory: () -> JsObject)

    /** Marker for the `constructor` cross-reference, resolved per engine. */
    private class ConstructorRef(val globalName: String)

    companion object {
        /** %ThrowTypeError% (§10.2.4.1): one function per engine. */
        private val THROW_TYPE_ERROR = MethodRef("", 0) { _, _ ->
            throw JsErrorException.typeError(
                "'caller', 'callee', and 'arguments' properties may not be accessed on strict mode functions or the arguments objects for calls to them",
            )
        }

        /** This engine's %ThrowTypeError%. */
        fun throwTypeError(engine: Engine?): JsBuiltinMethod = THROW_TYPE_ERROR.resolve(engine)

        /**
         * True iff user code installed a canonical numeric key on a built-in prototype in the
         * current engine; lets array iteration helpers skip the HasProperty proto-walk.
         */
        fun isNumericPropPolluted(): Boolean = Engine.current?.numericPropPolluted == true

        /** Canonical decimal integer of up to 10 digits (`"0"`, not `"01"`, `"+1"`, `"-1"`, `"1.0"`). */
        private fun isCanonicalNumericKey(name: String): Boolean {
            val n = name.length
            if (n == 0 || n > 10) return false
            for (c in name) if (c < '0' || c > '9') return false
            return n == 1 || name[0] != '0'
        }
    }
}
