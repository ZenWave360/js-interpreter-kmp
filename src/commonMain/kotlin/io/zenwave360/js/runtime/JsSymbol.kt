// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * A symbol value: identity plus an optional description. Compared by identity (no `equals`).
 * Two kinds, stored differently on purpose:
 *  - minted (`Symbol(desc)`): no string key; addresses the symbol store of [JsObject], so every
 *    string-key surface (`Object.keys`, `for...in`, JSON) skips it by construction;
 *  - well-known (`Symbol.iterator` and friends): a string-keyed stand-in (`"@@iterator"`) because the
 *    engine's iteration, ToPrimitive and toStringTag dispatch is built on those strings. It coerces to
 *    that key ([toString]) and stays visible to string-key surfaces (upstream deviation, kept).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsSymbol.java. Not a `JsObject` here (no
 * `Symbol.prototype`, no registry `Symbol.for`: out of scope as upstream).
 */
internal class JsSymbol(
    val description: String?,
    /** Non-null only for a well-known symbol: the engine-internal string key it coerces to. */
    val wellKnownKey: String? = null,
) {
    override fun toString(): String = wellKnownKey ?: "Symbol(${description ?: ""})"

    companion object {
        /** The well-known symbols, in the order installed on the `Symbol` global. */
        val WELL_KNOWN: List<String> = listOf(
            "iterator", "asyncIterator", "toPrimitive", "toStringTag", "hasInstance",
            "isConcatSpreadable", "species", "match", "matchAll", "replace",
            "search", "split", "unscopables",
        )

        fun keyOf(wellKnownName: String): String = "@@$wellKnownName"

        /** `Symbol(desc)`: a fresh identity. */
        fun mint(description: String?): JsSymbol = JsSymbol(description)

        /** A well-known symbol over its spec key. */
        fun wellKnown(name: String): JsSymbol = JsSymbol(keyOf(name), keyOf(name))

        /**
         * The symbol that addresses a symbol-keyed store, `null` when [key] is not one (a well-known
         * symbol routes to its string key instead). The single seam every property site uses.
         */
        fun keyedBy(key: Any?): JsSymbol? = if (key is JsSymbol && key.wellKnownKey == null) key else null
    }
}

/**
 * The `Symbol` global: callable (`Symbol(desc)` mints), not constructable, with the well-known symbols
 * as own properties. Minimal as upstream's `SymbolStandIn`: no registry, no `Symbol.prototype`.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/ContextRoot.java (`SymbolStandIn`).
 */
internal class JsSymbolConstructor : JsFunction() {

    init {
        name = "Symbol"
        length = 0
        for (n in JsSymbol.WELL_KNOWN) defineOwn(n, JsSymbol.wellKnown(n), Attrs.INTRINSIC)
    }

    override fun isConstructable(): Boolean = false

    override fun call(context: Context, args: Array<Any?>): Any? {
        val d = if (args.isEmpty()) JsUndefined else args[0]
        val cc = context as? CoreContext
        val desc = if (d === JsUndefined) "" else Terms.toStringCoerce(if (d is ObjectLike) Terms.toPrimitive(d, "string", cc) else d, cc)
        return JsSymbol.mint(desc)
    }
}
