// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.TokenType

/**
 * The `arguments` object (§10.4.4): an ordinary object (`[object Arguments]`, not an array) with own
 * indices, `length`, `@@iterator` (%Array.prototype.values%) and `callee`.
 *
 * Mapped (sloppy function with a simple parameter list, §10.4.4.7): index `i` below the parameter
 * count aliases the parameter binding both ways until the property is deleted, redefined as an
 * accessor or made non-writable. Unmapped (strict or non-simple parameters, §10.4.4.6): plain
 * values, and `callee` is a %ThrowTypeError% accessor.
 *
 * QUIRK Q540 (fixed): upstream (karate-js `CoreContext`) used a plain array: `Array.isArray(arguments)`
 * true, no `callee`, no aliasing between `arguments[i]` and the parameters.
 */
internal class JsArguments private constructor() : JsObject() {

    /** A data property aliasing a parameter binding ([read] / [write]) while mapped. */
    private class MappedSlot(name: String, private val read: () -> Any?, private val write: (Any?) -> Unit) : DataSlot(name) {
        private var mapped = true

        override var value: Any?
            get() = if (mapped) read() else super.value
            set(v) {
                super.value = v
                if (mapped) write(v)
            }

        override var attrs: Int
            get() = super.attrs
            set(v) {
                if (mapped && (v and Attrs.WRITABLE) == 0) {
                    super.value = read()
                    mapped = false
                }
                super.attrs = v
            }
    }

    companion object {
        private const val HIDDEN = Attrs.WRITABLE or Attrs.CONFIGURABLE

        /** The `arguments` object of the call running in [context] (a function context). */
        fun create(context: CoreContext): JsObject {
            val args = context.callArgs.orEmpty()
            val a = JsArguments()
            val fn = context.callee
            val params = if (!context.strict && fn != null) simpleParamNames(fn) else null
            for (i in args.indices) {
                val name = if (params != null && i < params.size && params.lastIndexOf(params[i]) == i) params[i] else null
                val binding = name?.let { binding(context, it) }
                if (binding != null) {
                    a.putSlot(MappedSlot(i.toString(), binding.first, binding.second))
                } else {
                    a.defineOwn(i.toString(), args[i], Attrs.DEFAULT)
                }
            }
            a.defineOwn("length", args.size, HIDDEN)
            a.defineOwn(IterUtils.SYMBOL_ITERATOR, JsArrayPrototype.intrinsicMember("values", context.root.engine), HIDDEN)
            if (params != null) {
                a.defineOwn("callee", fn, HIDDEN)
            } else {
                val thrower = Prototype.throwTypeError(context.root.engine)
                a.defineOwnAccessor("callee", thrower, thrower, 0)
            }
            return a
        }

        /** Parameter names when the list is simple (no default, rest or pattern), else `null`. */
        private fun simpleParamNames(fn: JsFunctionNode): List<String>? {
            val names = ArrayList<String>(fn.argNodes.size)
            for (argNode in fn.argNodes) {
                val first = argNode.first()
                if (!first.isToken || first.token.type != TokenType.IDENT) return null
                if (argNode.size > 1 && argNode[1].isToken && argNode[1].token.type == TokenType.EQ) return null
                names.add(first.text)
            }
            return names
        }

        /** Read / write of parameter [name] in the function [context] (frame slot or binding store). */
        private fun binding(context: CoreContext, name: String): Pair<() -> Any?, (Any?) -> Unit>? {
            val table = context.frameTable
            val frame = context.frame
            if (table != null && frame != null) {
                val idx = table.indexOf(name)
                if (idx >= 0 && frame[idx] !== SlotTable.UNDECLARED) return Pair({ frame[idx] }, { v -> frame[idx] = v })
            }
            val slot = context.bindings?.getSlot(name) ?: return null
            return Pair({ slot.value }, { v -> slot.value = v })
        }
    }
}
