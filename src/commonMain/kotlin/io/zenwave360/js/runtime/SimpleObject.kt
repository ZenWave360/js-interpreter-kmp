// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Host object exposed to JS by implementing one lookup, [jsGet]. Reads are computed on every access
 * (inherently lazy). Writes are ignored; override [jsKeys] to make the object enumerable
 * ([toMap] and `toString` use it).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/SimpleObject.java. The logger warnings for
 * unimplemented members are dropped (the defaults are the documented no-ops); `JavaCallable` is
 * replaced by [JsCallable] (J.017 owns the host bridge).
 */
internal fun interface SimpleObject : ObjectLike {

    override fun putMember(name: String, value: Any?) {}

    override fun removeMember(name: String) {}

    override fun toMap(): Map<String, Any?> = toMap(jsKeys(), this)

    /** Property names reported by [toMap]; empty by default. */
    fun jsKeys(): Collection<String> = emptyList()

    override fun getMember(name: String): Any? =
        if (name == TO_STRING) jsToString() else jsGet(name)

    fun jsGet(name: String): Any?

    /** `toString` member: the host-provided `toString` callable if any, else JSON of [toMap]. */
    fun jsToString(): JsCallable {
        try {
            val temp = jsGet(TO_STRING)
            if (temp is JsCallable) return temp
        } catch (_: Exception) {
            // fall back to the default
        }
        return JsCallable { _, _ -> toString(toMap()) }
    }

    companion object {
        const val TO_STRING: String = "toString"

        // TODO(J.013): StringUtils.formatJson is a stub until then.
        fun toString(map: Map<String, Any?>): String = StringUtils.formatJson(map)

        fun toMap(keys: Collection<String>, so: SimpleObject): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            for (key in keys) map[key] = so.jsGet(key)
            return map
        }
    }
}
