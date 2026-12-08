// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Anything JS can read and write properties on. Member reads return `null` for absent keys (and
 * for JS `null`); [JsUndefined] is a distinct value.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/ObjectLike.java.
 */
internal interface ObjectLike {

    /**
     * Raw-value accessor: the stored data value, or `null` for accessor descriptors. For internal
     * and host-inspection callers and `super.getMember` chains. JS-semantic reads that must run
     * getters use the receiver-aware overload.
     */
    fun getMember(name: String): Any?

    /**
     * JS-semantic read: data descriptors yield the value, accessors run the getter with
     * [receiver] as `this` (the object the read started on, which differs from `this` while walking
     * a prototype chain). Default delegates to [getMember].
     */
    fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? = getMember(name)

    fun putMember(name: String, value: Any?)

    /**
     * Strict-aware `[[Set]]` (ES 10.1.9.2): a rejected write (frozen, non-extensible new key,
     * non-writable data property, get-only accessor) is a silent no-op when sloppy and a TypeError
     * when [strict]. Default delegates to the lenient [putMember].
     */
    fun putMember(name: String, value: Any?, ctx: CoreContext?, strict: Boolean) = putMember(name, value)

    fun removeMember(name: String)

    /**
     * Strict-aware `[[Delete]]`: a non-configurable own property is a silent no-op when sloppy and a
     * TypeError when [strict]. Default delegates to [removeMember].
     */
    fun removeMember(name: String, ctx: CoreContext?, strict: Boolean) = removeMember(name)

    /** Own-property view for host inspection (raw values, accessors as `null`). */
    fun toMap(): Map<String, Any?>

    /** The prototype for chain walking; `null` = end of chain. */
    val prototype: ObjectLike? get() = null

    /** True iff [name] is an own property (not inherited, not absent). */
    fun isOwnProperty(name: String): Boolean = toMap().containsKey(name)

    // Extensibility. Defaults model an object without state as perpetually extensible. Integrity
    // levels are monotonic: setters only honor the more constrained direction.

    val isExtensible: Boolean get() = true

    val isSealed: Boolean get() = false

    val isFrozen: Boolean get() = false

    fun setExtensible(extensible: Boolean) {}

    fun setSealed(sealed: Boolean) {}

    fun setFrozen(frozen: Boolean) {}
}
