// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Top-level `this` / `globalThis`: a facade over the engine's single [BindingsStore]. Values, attribute
 * bits and tombstones live on each name's [BindingSlot]; the inherited own-property storage is only
 * used for accessors installed by `Object.defineProperty(globalThis, ...)` (binding slots are data
 * only). Hidden entries (lazy built-ins, host root bindings) are visible here. A tombstone keeps a
 * deleted built-in from being lazily re-created.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsGlobalThis.java (`Map` interface dropped with
 * Java interop, D38).
 */
internal class JsGlobalThis(private val root: ContextRoot) : JsObject() {

    private val bindings: BindingsStore get() = root.bindings

    override fun getMember(name: String): Any? {
        if (name == "__proto__") return prototype
        val b = bindings
        if (b.isTombstoned(name)) return prototype?.getMember(name)
        if (b.hasMember(name)) return b.getMember(name)
        // lazily realizes (and caches as hidden) a built-in
        if (root.hasKey(name)) return root.get(name)
        super.getMember(name)?.let { return it }
        return null
    }

    override fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? {
        if (name == "__proto__") return prototype
        val b = bindings
        if (b.isTombstoned(name)) return prototype?.getMember(name, receiver, ctx)
        if (b.hasMember(name)) return b.getMember(name)
        if (root.hasKey(name)) return root.get(name)
        return super.getMember(name, receiver, ctx)
    }

    override fun isOwnProperty(name: String): Boolean {
        val b = bindings
        if (b.isTombstoned(name)) return false
        if (b.hasMember(name) || root.hasKey(name)) return true
        return super.isOwnProperty(name)
    }

    override fun putMember(name: String, value: Any?, ctx: CoreContext?, strict: Boolean) {
        if (name == "__proto__") {
            super.putMember(name, value, ctx, strict)
            return
        }
        // a non-writable global (defineProperty) drops the write; TypeError in strict mode
        val s = bindings.getSlot(name)
        if (s != null && s.attrsExplicit && (s.attrs and Attrs.WRITABLE) == 0) {
            if (strict) failReadOnly(name)
            return
        }
        // an accessor installed by defineProperty runs its setter
        val own = getOwnSlot(name)
        if (s == null && own is AccessorSlot) {
            super.putMember(name, value, ctx, strict)
            return
        }
        bindings.clearTombstone(name)
        bindings.putMember(name, value)
    }

    /** `Object.defineProperty(globalThis, name, {value})`: value and attributes land on the binding slot. */
    override fun defineOwn(name: String, value: Any?, attrs: Int) {
        val b = bindings
        b.clearTombstone(name)
        b.putMember(name, value)
        val s = b.getSlot(name)!!
        s.attrs = attrs
        s.attrsExplicit = true
    }

    override fun removeMember(name: String, ctx: CoreContext?, strict: Boolean) {
        val b = bindings
        val s = b.getSlot(name)
        if (s == null) {
            // a built-in not realized yet: tombstone so the next read does not resurrect it
            if (root.hasKey(name)) {
                b.tombstone(name)
            } else {
                super.removeMember(name, ctx, strict)
            }
            return
        }
        if (s.tombstoned) return
        val attrs = if (s.attrsExplicit) s.attrs else Attrs.WRITABLE or Attrs.CONFIGURABLE
        if ((attrs and Attrs.CONFIGURABLE) == 0) {
            if (strict) failNotConfigurable(name)
            return
        }
        // a deleted user global is gone (an implicit global stayed as a null tombstone: `typeof` "object")
        if (root.isBuiltinGlobal(name)) b.tombstone(name) else b.remove(name)
    }

    /**
     * Explicit (defineProperty) attributes, else the §19.1 global default: writable + configurable, not
     * enumerable, for built-ins (the value properties `NaN`, `Infinity`, `undefined` get explicit
     * all-false attributes when realized, see [ContextRoot.resolveOrInit]); user globals are enumerable.
     * QUIRK Q244 (fixed): upstream reported every non-explicit global as non-enumerable (`for (k in
     * this)` missed top-level vars) and `NaN` / `Infinity` / `undefined` as writable + configurable.
     */
    override fun getOwnAttrs(name: String): Int {
        if (name in ContextRoot.VALUE_PROPERTIES && !bindings.hasMember(name) && root.hasKey(name)) return 0
        val s = bindings.getSlot(name)
        if (s != null && !s.tombstoned && s.attrsExplicit) return s.attrs
        if ((s != null && !s.tombstoned) || root.hasKey(name)) {
            // user globals (top-level var / implicit) are enumerable; built-ins are not
            return if (s != null && !s.hidden) Attrs.DEFAULT else Attrs.WRITABLE or Attrs.CONFIGURABLE
        }
        return super.getOwnAttrs(name)
    }

    /**
     * Enumerable own entries: the store (tombstones skipped, enumerability re-checked), then accessor
     * properties held in the inherited storage.
     */
    override fun jsEntries(ctx: CoreContext?): Iterable<KeyValue> {
        val out = ArrayList<KeyValue>()
        for ((k, v) in bindings.getRawMap()) {
            if (bindings.isTombstoned(k) || !isEnumerable(k)) continue
            out.add(KeyValue(this, out.size, k, v))
        }
        for (kv in super.jsEntries(ctx)) out.add(KeyValue(this, out.size, kv.key, kv.value))
        return out
    }

    /** Raw view of the store (visible + hidden), plus accessor entries from the inherited storage. */
    override fun toMap(): Map<String, Any?> {
        val merged = LinkedHashMap<String, Any?>()
        for ((k, v) in bindings.getRawMap()) if (!bindings.isTombstoned(k)) merged[k] = v
        merged.putAll(super.toMap())
        return merged
    }

    override fun toString(): String = "[object global]"
}
