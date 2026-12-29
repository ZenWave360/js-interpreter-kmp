// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.TokenType

/**
 * Property access, assignment, compound / logical / inc-dec update and `delete` over parse-tree
 * reference nodes (`REF_EXPR`, `REF_DOT_EXPR`, `REF_BRACKET_EXPR`) and over runtime values.
 *
 * Targets are engine objects ([ObjectLike]), host `Map` / `List` (live views), strings and other
 * primitives. Abrupt completions of user code surface via `context.isStopped()` after each evaluation.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/PropertyAccess.java. Dropped: the external
 * bridge (`ExternalAccess`, J.017 owns host access), `super` references (`SUPER_EXPR`, receiver-aware
 * lookup) and private names (class syntax out), `byte[]` (Uint8Array excluded), the `ContextListener`
 * property events (excluded) and with them the `trackingNode` parameters.
 */
internal object PropertyAccess {

    /**
     * An empty object used only to reach `Object.prototype` when a host map has no such key. Shared: it
     * holds no state, `getMember` reads the chain and never mutates, and it never reaches script code.
     */
    private val PROTOTYPE_PROBE = JsObject()

    /**
     * Sentinel returned when an optional-chaining step short-circuits. Propagates up through chain
     * steps (REF_DOT_EXPR, REF_BRACKET_EXPR, FN_CALL_EXPR, FN_TAGGED_TEMPLATE_EXPR) and is converted
     * to `undefined` at the chain root by the interpreter. Distinct from [JsUndefined] so a real
     * undefined from a non-`?.` step is not mistaken for a short-circuit.
     */
    val SHORT_CIRCUITED: Any = object {
        override fun toString(): String = "<<short-circuited>>"
    }

    /**
     * True if [node] is the outermost step of its optional chain, i.e. its parent is not a chain step
     * that has [node] as its first child. The chain root is where [SHORT_CIRCUITED] becomes `undefined`.
     */
    fun isChainRoot(node: Node): Boolean {
        val parent = node.parent ?: return true
        if (parent.type == NodeType.REF_DOT_EXPR ||
            parent.type == NodeType.REF_BRACKET_EXPR ||
            parent.type == NodeType.FN_CALL_EXPR ||
            parent.type == NodeType.FN_TAGGED_TEMPLATE_EXPR
        ) {
            return parent.size == 0 || parent.first() !== node
        }
        return true
    }

    /**
     * Decoded property-access site: [target] is the object read or written, [key] a String for dot
     * access or an arbitrary value for bracket access ([isIndex]).
     */
    private class AccessSite(val target: Any?, val key: Any?, val isIndex: Boolean)

    /**
     * Returned instead of a real site when an optional-chaining step in the target short-circuited,
     * kept distinct from `null` (abrupt completion): a short circuit makes the whole reference
     * `undefined`, so `delete` on it succeeds.
     */
    private val SHORT_CIRCUIT_SITE = AccessSite(null, null, false)

    /**
     * Resolves a REF_DOT_EXPR / REF_BRACKET_EXPR for write operations (set / compound / inc-dec /
     * delete). Returns [SHORT_CIRCUIT_SITE] when the chain short-circuited, `null` on an abrupt
     * completion (callers then no-op so the pending throw propagates unmodified). Throws TypeError for
     * the `?.()` call-only shape, which cannot be a write target.
     */
    private fun resolveWriteSite(node: Node, context: CoreContext): AccessSite? {
        if (node.type == NodeType.REF_DOT_EXPR) {
            val second = node[1]
            if (second.isToken) {
                val key = node[2]
                val target = Interpreter.eval(node.first(), context)
                if (target === SHORT_CIRCUITED) return SHORT_CIRCUIT_SITE
                if (context.isStopped()) return null
                return AccessSite(target, key.text, false)
            }
            if (second.type == NodeType.REF_BRACKET_EXPR) {
                val target = Interpreter.eval(node.first(), context)
                if (target === SHORT_CIRCUITED) return SHORT_CIRCUIT_SITE
                if (context.isStopped()) return null
                val index = Interpreter.eval(second[2], context)
                if (context.isStopped()) return null
                return AccessSite(target, index, true)
            }
            throw JsErrorException.typeError("cannot write to optional call expression")
        }
        // REF_BRACKET_EXPR
        val target = Interpreter.eval(node.first(), context)
        if (target === SHORT_CIRCUITED) return SHORT_CIRCUIT_SITE
        if (context.isStopped()) return null
        val index = Interpreter.eval(node[2], context)
        if (context.isStopped()) return null
        return AccessSite(target, index, true)
    }

    /**
     * Site for read-modify-write (compound, logical, `++` / `--`): an object key is converted to a
     * property key ONCE (QUIRK Q552 (fixed): upstream ran its `toString` for the read and again for the write).
     */
    private fun resolveUpdateSite(node: Node, context: CoreContext): AccessSite? {
        val site = resolveWriteSite(node, context) ?: return null
        if (!site.isIndex || site.key !is ObjectLike || site.key is JsSymbol) return site
        if (site.target == null || site.target === JsUndefined) {
            throw JsErrorException.typeError("Cannot read properties of ${site.target} (reading '${Terms.describe(site.key)}')")
        }
        val k = Terms.toPropertyKey(site.key, context)
        if (context.isStopped()) return null
        return AccessSite(site.target, k, true)
    }

    /**
     * The Reference of a member-expression destructuring target, evaluated BEFORE the iterator step /
     * property read it receives (§13.15.5.5 step 1); [writeResolvedTarget] completes the PutValue.
     */
    fun resolveAssignmentTarget(node: Node, context: CoreContext): Any? = resolveWriteSite(node, context)

    fun writeResolvedTarget(site: Any?, value: Any?, context: CoreContext) {
        if (site is AccessSite && site !== SHORT_CIRCUIT_SITE) siteWrite(site, value, context)
    }

    private fun siteRead(site: AccessSite, context: CoreContext): Any? =
        if (site.isIndex) getByIndex(site.target, site.key, false, context, false)
        else getByName(site.target, site.key as String, false, context, false)

    private fun siteWrite(site: AccessSite, value: Any?, context: CoreContext) {
        if (site.isIndex) setByIndex(site.target, site.key, value, context)
        else setByName(site.target, site.key as String, value, context)
    }

    // ---- simple get / set --------------------------------------------------------------------

    /** Reads the value of a reference node. */
    fun get(node: Node, context: CoreContext): Any? = when (node.type) {
        NodeType.REF_EXPR -> getRefExpr(node, context)
        NodeType.REF_DOT_EXPR -> resolveRefDot(node, context, functionCall = false, wantReceiver = false)
        NodeType.REF_BRACKET_EXPR -> getRefBracketExpr(node, context, false)
        NodeType.LIT_EXPR -> Interpreter.eval(node, context)
        NodeType.PAREN_EXPR -> Interpreter.eval(node[1], context)
        NodeType.FN_CALL_EXPR -> Interpreter.eval(node, context)
        else -> throw JsErrorException.typeError("cannot get from: $node")
    }

    /**
     * Gets a callable for method invocation, publishing its receiver (`this`) through
     * `CoreContext.callReceiver`: read it immediately after this returns, before any further
     * evaluation. For `obj.method()` the receiver is `obj`; for direct calls `foo()` it is `null`.
     */
    fun getCallable(node: Node, context: CoreContext): Any? = when (node.type) {
        NodeType.REF_EXPR -> {
            val c = getRefExpr(node, context)
            context.callReceiver = null
            c
        }
        NodeType.REF_DOT_EXPR -> resolveRefDot(node, context, functionCall = true, wantReceiver = true)
        NodeType.REF_BRACKET_EXPR -> getCallableRefBracketExpr(node, context)
        // Per spec the Reference Record of a PAREN_EXPR is the inner expression's: `(a.b)()` and
        // `(a?.b)()` keep `a` as `this`.
        NodeType.PAREN_EXPR -> getCallableParenInner(node, context)
        // QUIRK Q245 (fixed): upstream threw "is not a function" for any other callee shape before
        // evaluating it, so `null?.()` (optional call on a literal) threw instead of short-circuiting.
        // The callee is evaluated; a non-callable value is rejected by the caller.
        else -> {
            val c = Interpreter.eval(node, context)
            context.callReceiver = null
            c
        }
    }

    /** Sets a property or variable from an already evaluated [value]. */
    fun set(node: Node, context: CoreContext, value: Any?) {
        when (node.type) {
            NodeType.REF_EXPR -> {
                val slot = node.slot
                val frame = context.frame
                if (slot >= 0 && frame != null && frame[slot] !== SlotTable.UNDECLARED) {
                    context.updateSlot(slot, value)
                } else {
                    context.update(node.text, value)
                }
            }
            NodeType.REF_DOT_EXPR, NodeType.REF_BRACKET_EXPR -> {
                val site = resolveWriteSite(node, context)
                if (site == null || site === SHORT_CIRCUIT_SITE) return
                siteWrite(site, value, context)
            }
            else -> throw JsErrorException.typeError("cannot set on: $node")
        }
    }

    // ---- assignment and compound operations --------------------------------------------------

    /**
     * Simple assignment (`=`) in spec §13.15.2 order: the LHS Reference (base object and computed key)
     * is evaluated BEFORE the RHS, and an abrupt completion at either step skips the write. Returns the
     * assigned value.
     */
    fun assign(node: Node, context: CoreContext, rhsNode: Node): Any? = when (node.type) {
        NodeType.REF_EXPR -> {
            // An identifier Reference resolves without side effects; an unresolvable name only
            // throws at PutValue time, after the RHS has been evaluated.
            val value = Interpreter.eval(rhsNode, context)
            if (!context.isStopped()) set(node, context, value)
            value
        }
        NodeType.REF_DOT_EXPR, NodeType.REF_BRACKET_EXPR -> {
            val site = resolveWriteSite(node, context)
            if (context.isStopped()) {
                UNDEFINED
            } else {
                val value = Interpreter.eval(rhsNode, context)
                if (site != null && site !== SHORT_CIRCUIT_SITE && !context.isStopped()) siteWrite(site, value, context)
                value
            }
        }
        else -> throw JsErrorException.typeError("cannot set on: $node")
    }

    /**
     * Compound assignment (`op=`) in spec §13.15 order: resolve the LHS Reference, GetValue it, and only
     * then evaluate the RHS; an abrupt completion at each step skips the rest. Returns the new value.
     */
    fun compound(node: Node, context: CoreContext, operator: TokenType, rhsNode: Node): Any? {
        when (node.type) {
            NodeType.REF_EXPR -> {
                // Slot fast path, in the same spec order as the name tail: read the LHS (a TDZ read
                // throws before any RHS side effect), THEN evaluate the RHS.
                val slot = node.slot
                val frame = context.frame
                if (slot >= 0 && frame != null && frame[slot] !== SlotTable.UNDECLARED) {
                    val oldValue = frame[slot]
                    if (oldValue === SlotTable.TDZ) throw SlotTable.tdzError(node.text)
                    val operand = Interpreter.eval(rhsNode, context)
                    if (context.isStopped()) return UNDEFINED
                    val newValue = applyOperator(oldValue, operator, operand, context)
                    context.updateSlot(slot, newValue)
                    return newValue
                }
                return compoundRefByName(node, context, operator, rhsNode)
            }
            NodeType.REF_DOT_EXPR, NodeType.REF_BRACKET_EXPR -> {
                val site = resolveUpdateSite(node, context)
                if (site == null || site === SHORT_CIRCUIT_SITE || context.isStopped()) return UNDEFINED
                val oldValue = siteRead(site, context)
                if (context.isStopped()) return UNDEFINED
                val operand = Interpreter.eval(rhsNode, context)
                if (context.isStopped()) return UNDEFINED
                val newValue = applyOperator(oldValue, operator, operand, context)
                if (context.isStopped()) return UNDEFINED
                siteWrite(site, newValue, context)
                return newValue
            }
            else -> throw JsErrorException.typeError("cannot apply compound assignment to: $node")
        }
    }

    /**
     * Logical assignment (`||=`, `&&=`, `??=`) with short-circuit semantics. The LHS reference is
     * resolved once (`base[key()] ||= rhs` calls `key()` once); the RHS is evaluated only when the
     * operator's condition requires it.
     */
    fun logicalCompound(node: Node, context: CoreContext, operator: TokenType, rhsNode: Node): Any? {
        when (node.type) {
            NodeType.REF_EXPR -> {
                val slot = node.slot
                val frame = context.frame
                if (slot >= 0 && frame != null && frame[slot] !== SlotTable.UNDECLARED) {
                    val oldValue = frame[slot]
                    if (oldValue === SlotTable.TDZ) throw SlotTable.tdzError(node.text)
                    if (!shouldLogicalAssign(operator, oldValue)) return oldValue
                    val newValue = Interpreter.eval(rhsNode, context)
                    if (context.isStopped()) return null
                    context.updateSlot(slot, newValue)
                    return newValue
                }
                val name = node.text
                val oldValue = readName(name, context)
                if (!shouldLogicalAssign(operator, oldValue)) return oldValue
                val newValue = Interpreter.eval(rhsNode, context)
                if (context.isStopped()) return null
                context.update(name, newValue)
                return newValue
            }
            NodeType.REF_DOT_EXPR, NodeType.REF_BRACKET_EXPR -> {
                val site = resolveUpdateSite(node, context)
                if (site == null || site === SHORT_CIRCUIT_SITE) return UNDEFINED
                // A JS-level throw in the target/index eval surfaces as isStopped(): bail first so the
                // in-flight throw, not our own TypeError, is what the catch sees.
                if (context.isStopped()) return null
                // RequireObjectCoercible fires before ToPropertyKey on the index.
                if (site.target == null || site.target === UNDEFINED) {
                    throw JsErrorException.typeError(
                        "cannot read properties of " + (if (site.target == null) "null" else "undefined"),
                    )
                }
                val oldValue = siteRead(site, context)
                if (context.isStopped()) return null
                if (!shouldLogicalAssign(operator, oldValue)) return oldValue
                val newValue = Interpreter.eval(rhsNode, context)
                if (context.isStopped()) return null
                siteWrite(site, newValue, context)
                return newValue
            }
            else -> throw JsErrorException.typeError("cannot apply logical-assignment to: $node")
        }
    }

    /** GetValue of an identifier reference: an unresolvable name is a ReferenceError (§6.2.5.5). */
    private fun readName(name: String, context: CoreContext): Any? {
        val v = context.getOrNotFound(name)
        // QUIRK Q534 (fixed): upstream read an unresolvable name as undefined in compound / logical
        // assignment (`x += 1` created a global NaN instead of throwing)
        if (v === CoreContext.NOT_FOUND) throw JsErrorException.referenceError("$name is not defined")
        return v
    }

    private fun compoundRefByName(node: Node, context: CoreContext, operator: TokenType, rhsNode: Node): Any? {
        val name = node.text
        val oldValue = readName(name, context)
        if (context.isStopped()) return UNDEFINED
        val operand = Interpreter.eval(rhsNode, context)
        if (context.isStopped()) return UNDEFINED
        val newValue = applyOperator(oldValue, operator, operand, context)
        context.update(name, newValue)
        return newValue
    }

    private fun shouldLogicalAssign(operator: TokenType, lhsValue: Any?): Boolean = when (operator) {
        TokenType.PIPE_PIPE_EQ -> !Terms.isTruthy(lhsValue)
        TokenType.AMP_AMP_EQ -> Terms.isTruthy(lhsValue)
        TokenType.QUES_QUES_EQ -> lhsValue == null || lhsValue === UNDEFINED
        else -> throw IllegalStateException("unexpected logical-assignment operator: $operator")
    }

    private fun applyOperator(oldValue: Any?, operator: TokenType, operand: Any?, context: CoreContext): Any? =
        when (operator) {
            TokenType.PLUS_EQ -> Terms.add(oldValue, operand, context)
            TokenType.MINUS_EQ -> Terms.min(oldValue, operand, context)
            TokenType.STAR_EQ -> Terms.mul(oldValue, operand, context)
            TokenType.SLASH_EQ -> Terms.div(oldValue, operand, context)
            TokenType.PERCENT_EQ -> Terms.mod(oldValue, operand, context)
            TokenType.STAR_STAR_EQ -> Terms.exp(oldValue, operand, context)
            TokenType.GT_GT_EQ -> Terms.bitShiftRight(oldValue, operand, context)
            TokenType.LT_LT_EQ -> Terms.bitShiftLeft(oldValue, operand, context)
            TokenType.GT_GT_GT_EQ -> Terms.bitShiftRightUnsigned(oldValue, operand, context)
            TokenType.AMP_EQ -> Terms.bitAnd(oldValue, operand, context)
            TokenType.PIPE_EQ -> Terms.bitOr(oldValue, operand, context)
            TokenType.CARET_EQ -> Terms.bitXor(oldValue, operand, context)
            else -> throw IllegalStateException("unexpected operator: $operator")
        }

    // ---- increment / decrement ---------------------------------------------------------------

    /**
     * `++` / `--` core: ToNumeric the old value, add/subtract 1, hand the new value to [write];
     * returns the new value ([pre]) or the old numeric value.
     * QUIRK Q239 (fixed): upstream applied `+`/`-` to the raw operand, so `"5"++` concatenated ("51")
     * and postfix returned the unconverted old value.
     */
    private inline fun incDec(old: Any?, isIncrement: Boolean, pre: Boolean, context: CoreContext, write: (Any?) -> Unit): Any? {
        val oldNum: Any? = Terms.toNumeric(old, context)
        if (context.isError()) return UNDEFINED
        val newValue = if (isIncrement) Terms.add(oldNum, 1, context) else Terms.min(oldNum, 1, context)
        write(newValue)
        return if (pre) newValue else oldNum
    }

    /** Post-increment/decrement: returns the old (numeric) value, updates the variable. */
    fun postIncDec(node: Node, context: CoreContext, isIncrement: Boolean): Any? = incDecNode(node, context, isIncrement, false)

    /** Pre-increment/decrement: updates the variable, returns the new value. */
    fun preIncDec(node: Node, context: CoreContext, isIncrement: Boolean): Any? = incDecNode(node, context, isIncrement, true)

    /** `((x))` -> `x`: a parenthesized simple assignment target is the inner Reference. */
    fun unwrapParens(node: Node): Node {
        var n = node
        while (true) {
            n = when {
                n.type == NodeType.PAREN_EXPR && n.size == 3 -> n[1]
                (n.type == NodeType.EXPR || n.type == NodeType.EXPR_LIST) && n.size == 1 && !n.first().isToken -> n.first()
                else -> return if (n.type == NodeType.REF_EXPR || n.type == NodeType.REF_DOT_EXPR || n.type == NodeType.REF_BRACKET_EXPR) n else node
            }
        }
    }

    private fun incDecNode(node0: Node, context: CoreContext, isIncrement: Boolean, pre: Boolean): Any? = incDecTarget(unwrapParens(node0), context, isIncrement, pre)

    private fun incDecTarget(node: Node, context: CoreContext, isIncrement: Boolean, pre: Boolean): Any? = when (node.type) {
        NodeType.REF_EXPR -> {
            val slot = node.slot
            val frame = context.frame
            if (slot >= 0 && frame != null && frame[slot] !== SlotTable.UNDECLARED) {
                val oldValue = frame[slot]
                if (oldValue === SlotTable.TDZ) throw SlotTable.tdzError(node.text)
                incDec(oldValue, isIncrement, pre, context) { context.updateSlot(slot, it) }
            } else {
                val name = node.text
                incDec(readName(name, context), isIncrement, pre, context) { context.update(name, it) }
            }
        }
        NodeType.REF_DOT_EXPR, NodeType.REF_BRACKET_EXPR -> {
            val site = resolveUpdateSite(node, context)
            if (site == null || site === SHORT_CIRCUIT_SITE) {
                UNDEFINED
            } else {
                val old = siteRead(site, context)
                incDec(old, isIncrement, pre, context) { siteWrite(site, it, context) }
            }
        }
        // `(x)++` where x is wrapped: a literal result cannot be modified
        NodeType.LIT_EXPR -> if (pre) throw JsErrorException.typeError("cannot apply pre inc/dec to: $node") else Interpreter.eval(node, context)
        else -> throw JsErrorException.typeError("cannot apply ${if (pre) "pre" else "post"} inc/dec to: $node")
    }

    // ---- delete ------------------------------------------------------------------------------

    /** Deletes a property. Returns `true` on success. */
    // QUIRK Q535 (fixed): upstream `delete` returned false for every identifier and every non-reference
    // operand (without evaluating it), and false (no TypeError) for a null / undefined base (§13.5.1.2)
    fun delete(node: Node, context: CoreContext): Boolean = when (node.type) {
        NodeType.REF_EXPR -> deleteIdentifier(node, context)
        NodeType.PAREN_EXPR -> delete(node[1], context) // `delete (x)`: parentheses keep the Reference
        NodeType.EXPR, NodeType.EXPR_LIST -> if (node.size == 1) delete(node.first(), context) else evalNonReference(node, context)
        NodeType.REF_DOT_EXPR, NodeType.REF_BRACKET_EXPR -> {
            val site = try {
                resolveWriteSite(node, context)
            } catch (e: JsErrorException) {
                return false // delete on the `?.()` shape: legacy behavior is false
            }
            when {
                // a short-circuited chain leaves no reference to delete: a successful delete
                site === SHORT_CIRCUIT_SITE -> true
                site == null -> false
                else -> {
                    if (site.target == null || site.target === UNDEFINED) {
                        throw JsErrorException.typeError("Cannot convert undefined or null to object")
                    }
                    val sym = JsSymbol.keyedBy(site.key)
                    if (sym != null) {
                        site.target !is JsObject || site.target.removeSymbol(sym, context.strict)
                    } else {
                        Terms.toPropertyKey(site.key, context).let { if (context.isError()) false else deleteByKey(site.target, it, context) }
                    }
                }
            }
        }
        else -> evalNonReference(node, context)
    }

    /** `delete <expression that is not a Reference>`: evaluated, then true. */
    private fun evalNonReference(node: Node, context: CoreContext): Boolean {
        Interpreter.eval(node, context)
        return true
    }

    /**
     * Sloppy `delete name` (strict is an early SyntaxError): unresolvable -> true; a declarative binding
     * (function var / param / let / const, frame slot) -> false; a global object property -> its delete.
     */
    private fun deleteIdentifier(node: Node, context: CoreContext): Boolean {
        val name = node.text
        if (name == "this") return true
        val slot = node.slot
        val frame = context.frame
        if (slot >= 0 && frame != null && frame[slot] !== SlotTable.UNDECLARED) return false
        if (context.callArgs != null && name == "arguments" && context.argumentsForRead() != null) return false
        val s = context.resolve(name)
        if (s == null) {
            if (context.globalObjectSlot(name) == null) return true
        } else if (s.scope != null) {
            return false
        } else if (context.root.engine.bindings.getSlot(name) !== s) {
            return false
        }
        val global = context.root.thisObject as JsObject
        if ((global.getOwnAttrs(name) and Attrs.CONFIGURABLE) == 0) return false
        global.removeMember(name, context, false)
        return true
    }

    private fun deleteByKey(target: Any?, key: String, context: CoreContext): Boolean {
        if (target is ObjectLike) {
            // §13.5.1.2: sloppy delete of a non-configurable own property is false (strict TypeError
            // fires inside removeMember)
            if (!context.strict && target is JsObject && target.isOwnProperty(key) &&
                (target.getOwnAttrs(key) and Attrs.CONFIGURABLE) == 0
            ) {
                return false
            }
            // an array's `length` is non-configurable (§10.4.2)
            if (target is JsArray && key == "length") {
                if (context.strict) throw JsErrorException.typeError("Cannot delete property 'length' of [object Array]")
                return false
            }
            target.removeMember(key, context, context.strict)
            return true
        }
        if (target is Map<*, *>) {
            @Suppress("UNCHECKED_CAST")
            (target as MutableMap<String, Any?>).remove(key)
            return true
        }
        // §13.5.1.2: a primitive base is ToObject'd into a temp wrapper, so the delete succeeds,
        // except a string's own non-configurable index/length
        if (target is String) {
            if (key == "length") return false
            val idx = parseArrayIndex(key)
            return idx < 0 || idx >= target.length
        }
        return target is Number || target is Boolean
    }

    // ---- reads -------------------------------------------------------------------------------

    private fun getRefExpr(node: Node, context: CoreContext): Any? {
        val slot = node.slot
        if (slot >= 0) {
            val frame = context.frame
            if (frame != null) {
                val v = frame[slot]
                if (v !== SlotTable.UNDECLARED) {
                    if (v === SlotTable.TDZ) throw SlotTable.tdzError(node.text)
                    return v
                }
            }
        }
        val name = node.text
        val result = context.getOrNotFound(name)
        if (result === CoreContext.NOT_FOUND) throw JsErrorException.referenceError("$name is not defined")
        return result
    }

    /**
     * Shared REF_DOT_EXPR resolution for the value-only and call-site paths: every AST shape (named
     * dot, optional dot, optional bracket, optional call) and the `?.` short-circuit propagation.
     * With [wantReceiver] the resolved LHS object is written to `CoreContext.callReceiver` AFTER the
     * projection returns, so a getter running a nested same-context call cannot leave a stale receiver.
     * QUIRK Q237 (fixed): upstream rewrapped any exception of the base expression in a
     * `RuntimeException("expression: ...")`, losing the JS error (name, value) before a script `catch`.
     * QUIRK Q554 (fixed): upstream read the member of a base (or with an index) that had thrown, so
     * `bad().x` failed with a TypeError on null instead of the error of `bad()`.
     */
    private fun resolveRefDot(node: Node, context: CoreContext, functionCall: Boolean, wantReceiver: Boolean): Any? {
        val name: String?
        val obj: Any?
        val optional: Boolean
        if (node[1].type == NodeType.TOKEN) {
            optional = node[1].token.type == TokenType.QUES_DOT
            name = node[2].text
            obj = Interpreter.eval(node.first(), context)
            // Propagate short-circuit from a deeper ?. step; a local ?. fires here.
            if (obj === SHORT_CIRCUITED) return SHORT_CIRCUITED
            if (context.isError()) return UNDEFINED
            if (optional && (obj == null || obj === UNDEFINED)) return SHORT_CIRCUITED
        } else {
            optional = true
            if (node[1].type == NodeType.REF_BRACKET_EXPR) {
                val base = Interpreter.eval(node.first(), context)
                if (base === SHORT_CIRCUITED) return SHORT_CIRCUITED
                if (context.isError()) return UNDEFINED
                // ?.[expr] fires here: the index is not evaluated when short-circuiting
                if (base == null || base === UNDEFINED) return SHORT_CIRCUITED
                val index = Interpreter.eval(node[1][2], context)
                if (context.isError()) return UNDEFINED
                val v = getByIndex(base, index, false, context, functionCall)
                if (wantReceiver) context.callReceiver = base
                return v
            }
            obj = Interpreter.eval(node.first(), context)
            if (obj === SHORT_CIRCUITED) return SHORT_CIRCUITED
            if (context.isError()) return UNDEFINED
            name = null
        }
        val target = if (functionCall) (Terms.toJsValue(obj) ?: obj) else obj
        if (name == null) {
            // ?.() / bare-object passthrough: receiver stays null, the dot did not project a property
            if (wantReceiver) context.callReceiver = null
            return target
        }
        val v = getByName(target, name, optional, context, functionCall)
        if (wantReceiver) context.callReceiver = target
        return v
    }

    private fun getRefBracketExpr(node: Node, context: CoreContext, functionCall: Boolean): Any? {
        val obj = Interpreter.eval(node.first(), context)
        if (obj === SHORT_CIRCUITED) return SHORT_CIRCUITED
        if (context.isError()) return UNDEFINED
        val index = Interpreter.eval(node[2], context)
        if (context.isError()) return UNDEFINED
        return getByIndex(obj, index, false, context, functionCall)
    }

    // Unwraps PAREN_EXPR -> [(, EXPR_LIST[EXPR[<inner>]], )] to preserve the inner reference for
    // receiver binding. Only single-expression parens qualify (comma operators drop the reference).
    // Parens also terminate the optional chain: a short-circuit inside surfaces as undefined, so the
    // outer call gets a "not a function" TypeError.
    private fun getCallableParenInner(node: Node, context: CoreContext): Any? {
        val body = if (node.size > 1) node[1] else null
        var inner: Node? = null
        if (body != null && body.type == NodeType.EXPR_LIST && body.size == 1) {
            val onlyExpr = body.first()
            if (onlyExpr.type == NodeType.EXPR && onlyExpr.size == 1) inner = onlyExpr.first()
        }
        if (inner != null && (
                inner.type == NodeType.REF_DOT_EXPR ||
                    inner.type == NodeType.REF_BRACKET_EXPR ||
                    inner.type == NodeType.PAREN_EXPR
                )
        ) {
            val result = getCallable(inner, context)
            if (result === SHORT_CIRCUITED) {
                context.callReceiver = null
                return UNDEFINED
            }
            return result // inner getCallable already set callReceiver
        }
        val result = Interpreter.eval(node[1], context)
        context.callReceiver = null
        return result
    }

    private fun getCallableRefBracketExpr(node: Node, context: CoreContext): Any? {
        val obj = Interpreter.eval(node.first(), context)
        if (obj === SHORT_CIRCUITED) return SHORT_CIRCUITED
        if (context.isError()) return UNDEFINED
        val index = Interpreter.eval(node[2], context)
        if (context.isError()) return UNDEFINED
        val result = getByIndex(obj, index, false, context, true)
        context.callReceiver = obj
        return result
    }

    /** Host list view of [o] for dense access: a [JsArray]'s storage or a host `List`; `null` otherwise. */
    private fun denseList(o: Any?): List<Any?>? = when (o) {
        is List<*> -> o
        else -> null
    }

    /** `obj[index]` read. A symbol key addresses the symbol store; a dense integer index takes the list fast path. */
    fun getByIndex(obj: Any?, index: Any?, optional: Boolean, context: CoreContext, functionCall: Boolean): Any? {
        val sym = JsSymbol.keyedBy(index)
        if (sym != null) {
            // a minted symbol addresses the symbol store, never a string key
            return if (obj is JsObject) obj.getSymbolMember(sym, obj, context) else UNDEFINED
        }
        if (!functionCall && index is Number) {
            val i = denseIndex(index)
            if (i < 0) return getByName(obj, Terms.toPropertyKey(index), optional, context, functionCall)
            if (obj == null || obj === UNDEFINED) {
                if (optional) return UNDEFINED
                throw JsErrorException.typeError("cannot read properties of ${Terms.describe(obj)} (reading '[$i]')")
            }
            if (obj is JsArray) return obj.getIndexedValue(i, obj, context)
            val list = denseList(obj)
            if (list != null) {
                if (i >= list.size) return UNDEFINED
                // translate the hole sentinel so callers reading a list sourced from a sparse array never see it
                return JsArray.unwrapHole(list[i])
            }
            if (obj is String) {
                if (i >= obj.length) return UNDEFINED
                return obj.substring(i, i + 1)
            }
            // QUIRK Q238 (fixed): any other value falls to the name path (a number/boolean primitive
            // reads undefined); upstream threw "get by index [i] for non-array".
        }
        // QUIRK Q543 (fixed): an object key went through ToString without its own `toString` /
        // `valueOf` / `@@toPrimitive` (ToPropertyKey, §7.1.19); a throwing one was ignored
        if (index is ObjectLike && (obj == null || obj === UNDEFINED)) {
            // RequireObjectCoercible(base) before ToPropertyKey(key)
            if (optional) return UNDEFINED
            throw JsErrorException.typeError("cannot read properties of ${Terms.describe(obj)}")
        }
        val key = Terms.toPropertyKey(index, context)
        if (context.isError()) return UNDEFINED
        return getByName(obj, key, optional, context, functionCall)
    }

    private fun isFound(result: Any?): Boolean = result != null && result !== UNDEFINED

    /**
     * `obj.name` read: own slot, then the prototype chain, with host `Map`/`List`/primitive receivers
     * viewed as objects. Throws TypeError for null/undefined unless [optional]; never falls back to a
     * same-named scope variable.
     */
    fun getByName(obj: Any?, name: String, optional: Boolean, context: CoreContext, functionCall: Boolean): Any? {
        if (obj == null || obj === UNDEFINED) {
            if (optional) return UNDEFINED
            throw JsErrorException.typeError("cannot read properties of ${Terms.describe(obj)} (reading '$name')")
        }
        when (obj) {
            is JsArray -> return obj.getProp(name, obj, context)
            is JsObject -> {
                // single own-slot probe: the own-hit branch of 3-arg getMember is exactly slot.read
                val own = obj.getOwnSlot(name)
                if (own != null) return own.read(obj, context)
                val result = obj.getMember(name, obj, context)
                return if (isFound(result)) result else UNDEFINED
            }
            // host views (J.017): an own host null stays null
            is HostView -> return obj.jsGet(name, context)
            is ObjectLike -> {
                val result = obj.getMember(name, obj, context)
                if (isFound(result)) return result
            }
            is Map<*, *> -> {
                if (obj.containsKey(name)) return obj[name]
                // The key is not in the map, so only Object.prototype can answer (`toString`,
                // `hasOwnProperty`, ...): an empty probe reaches the same chain without copying the map.
                val result = PROTOTYPE_PROBE.getMember(name, obj, context)
                return result ?: UNDEFINED
            }
            else -> {
                val ol = Terms.toObjectLike(obj)
                if (ol != null) {
                    val result = ol.getMember(name, obj, context)
                    if (isFound(result)) return result
                }
            }
        }
        if (obj is JsCallable) {
            // a raw callable (method ref, host function): look the name up on a Function wrapper
            val callable: JsCallable = obj
            return object : JsFunction() {
                override fun call(context: Context, args: Array<Any?>): Any? = callable.call(context, args)
            }.getMember(name) ?: UNDEFINED
        }
        return UNDEFINED
    }

    /**
     * A Number index usable on the dense fast paths: an exact non-negative int. Negative, fractional
     * and beyond-int values return -1 and route through the name path (`ToPropertyKey`), where they
     * are ordinary property keys.
     */
    private fun denseIndex(n: Number): Int {
        val d = n.toDouble()
        val i = d.toInt()
        return if (i >= 0 && d == i.toDouble()) i else -1
    }

    // ---- writes ------------------------------------------------------------------------------

    private fun mutableDenseList(o: Any?): MutableList<Any?>? = when (o) {
        is MutableList<*> -> {
            @Suppress("UNCHECKED_CAST")
            o as MutableList<Any?>
        }
        else -> null
    }

    /** `obj[index] = value`. */
    fun setByIndex(obj: Any?, index: Any?, value: Any?, context: CoreContext) {
        val sym = JsSymbol.keyedBy(index)
        if (sym != null) {
            if (obj is JsObject) obj.setSymbol(sym, value, context, context.strict)
            return
        }
        if (index is Number) {
            val i = denseIndex(index)
            if (i < 0) {
                setByName(obj, Terms.toPropertyKey(index), value, context)
                return
            }
            if (obj is JsArray) {
                obj.setIndexed(i, value, context)
                return
            }
            val list = mutableDenseList(obj)
            if (list != null) {
                if (i < list.size) {
                    list[i] = value
                } else {
                    // arr[i] = x for i >= length extends the array with holes (own property absent);
                    // host lists do not model holes: undefined is the closest representable value.
                    while (list.size < i) list.add(UNDEFINED)
                    list.add(value)
                }
                return
            }
        }
        val key = Terms.toPropertyKey(index, context)
        if (context.isError()) return
        setByName(obj, key, value, context)
    }

    /**
     * Spec-shape `[[Set]]`: walks the prototype chain for accessor descriptors (a setter on
     * `Array.prototype["0"]` fires when `push` stores at index 0), routes `length` through the array's
     * length assignment, otherwise `putMember`.
     * QUIRK Q238 (fixed): `null.x = v` updated a scope variable `x` (legacy fallback) and any primitive
     * base threw TypeError; now null/undefined throw TypeError and a primitive base is a silent no-op
     * (sloppy) / TypeError (strict) unless an inherited setter handles it.
     */
    fun setByName(obj: Any?, name: String, value: Any?, context: CoreContext) {
        when {
            obj == null || obj === UNDEFINED ->
                throw JsErrorException.typeError("cannot set properties of ${Terms.describe(obj)} (setting '$name')")
            obj is ObjectLike -> {
                // Spec ArraySetLength needs the context for valueOf/toString coercion.
                if (obj is JsArray && name == "length") {
                    if (!obj.isLengthWritable) {
                        if (context.strict) JsObject.failReadOnly(name)
                        return
                    }
                    val ok = obj.handleLengthAssign(value, context)
                    if (!ok && context.strict && !context.isError()) JsObject.failReadOnly(name)
                    return
                }
                // An accessor anywhere on the chain: invoke its setter via slot.write, preserving the
                // descriptor and threading the live ctx. A get-only accessor drops the write (sloppy).
                val accessor = findAccessorInChain(obj, name)
                if (accessor != null) {
                    accessor.write(obj, value, context, context.strict)
                    return
                }
                obj.putMember(name, value, context, context.strict)
            }
            obj is Map<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                (obj as MutableMap<String, Any?>)[name] = value
            }
            else -> {
                val wrapper = Terms.toObjectLike(obj)
                val accessor = if (wrapper != null) findAccessorInChain(wrapper, name) else null
                if (accessor != null) {
                    accessor.write(obj, value, context, context.strict)
                } else if (context.strict) {
                    throw JsErrorException.typeError("cannot create property '$name' on ${Terms.typeOf(obj)}")
                }
            }
        }
    }

    // ---- helpers -----------------------------------------------------------------------------

    /**
     * Walks the prototype chain for an accessor slot at [name]: the first [AccessorSlot] found, or
     * `null` (no accessor in chain; the write proceeds as a data put on the receiver). Stops at the
     * first own slot at each level, even a data slot (OrdinarySetWithOwnDescriptor).
     */
    private fun findAccessorInChain(obj: ObjectLike, name: String): AccessorSlot? {
        var current: ObjectLike? = obj
        while (current != null) {
            val s = ownSlot(current, name)
            if (s is AccessorSlot) return s
            if (s != null) return null
            current = current.prototype
        }
        return null
    }

    /**
     * True when [start] or its prototype chain owns a slot for [name]; tells a genuine miss apart from
     * a slot that holds `undefined`/`null` or a getter that returned one.
     */
    fun chainHasSlot(start: ObjectLike?, name: String): Boolean {
        var o = start
        while (o != null) {
            if (ownSlot(o, name) != null) return true
            o = o.prototype
        }
        return false
    }

    /**
     * Own-slot lookup across the slot-bearing storage shapes ([JsObject], [JsArray], [Prototype]);
     * `null` for absent / tombstoned keys and for hosts without a slot store (host maps).
     */
    fun ownSlot(obj: Any?, key: String): PropertySlot? = when (obj) {
        is JsObject -> obj.getOwnSlot(key)
        is JsArray -> obj.getOwnSlot(key)
        is Prototype -> obj.getOwnSlot(key)
        else -> null
    }

    private val UNDEFINED: JsUndefined get() = JsUndefined
}
