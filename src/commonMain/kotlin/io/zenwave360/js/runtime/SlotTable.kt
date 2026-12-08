// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.TokenType
import kotlin.concurrent.Volatile

/**
 * Per-function symbol table: maps the function-scoped locals proven safe to a dense frame index, so a
 * call frame stores them in a plain array instead of the name-keyed [BindingsStore].
 *
 * Computed lazily once per function-definition [Node] (cached on [Node.meta]; the analysis is
 * deterministic, so racing threads compute identical tables). Identifier occurrences that statically
 * resolve to a frame local get [Node.slot] stamped for the interpreter's fast paths; name-keyed paths
 * stay correct through the routing in `CoreContext.get` / `update` / `declare` / `hasKey`.
 *
 * Two classes of frame names:
 * - **function-scoped**: simple params, `var`s, function declarations, and `let`/`const` declared
 *   directly in the body block; registered in [indexOf] (name-keyed paths route to the slot);
 * - **scope-confined**: `let`/`const` declared directly in a nested block, a C-style for-init or a
 *   switch CaseBlock; slots and annotations inside the declaring subtree only, absent from [indexOf].
 *
 * A name is eligible only when it is never referenced from a nested function (closures need the
 * store's cells) and never rebound; `let`/`const` additionally need a single declaration of the name in
 * the whole function. A slot starts [UNDECLARED] (reads/writes fall back to the name-keyed chain); a
 * let/const slot holds [TDZ] from its scope's entry ([LexicalScope.instantiate]) until its declaration.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/SlotTable.java (`ENABLED` system property ->
 * [enabled] flag; no `Short.MAX_VALUE` bail: [Node.slot] is an `Int`; no class syntax).
 */
internal class SlotTable private constructor(
    val names: Array<String>,
    val kinds: ByteArray,
    /** Param index (aligned with the function's arg nodes) -> slot, or -1 when that param lives in the store. */
    val paramSlots: IntArray,
    /** Function-scoped names only. */
    private val byName: Map<String, Int>,
) {
    val size: Int get() = names.size

    fun indexOf(name: String): Int = byName[name] ?: -1

    /** True for a function-scoped slot; false for a let/const confined to a nested scope. */
    fun isFunctionScoped(slot: Int): Boolean = byName[names[slot]] == slot

    fun newFrame(): Array<Any?> = arrayOfNulls<Any?>(names.size).also { it.fill(UNDECLARED) }

    /**
     * The frame slot of each of a scope's lexically declared [scopeNames], -1 for a name kept in the
     * store; `null` when none is framed. Unambiguous by name: a framed let/const is the only declaration
     * of its name in the function. Cached per (scope node, table) by [LexicalScope].
     */
    fun lexicalSlots(scopeNames: Array<String>): IntArray? {
        var slots: IntArray? = null
        for (i in scopeNames.indices) {
            for (s in names.indices) {
                if ((kinds[s] == KIND_LET || kinds[s] == KIND_CONST) && names[s] == scopeNames[i]) {
                    if (slots == null) slots = IntArray(scopeNames.size) { -1 }
                    slots[i] = s
                    break
                }
            }
        }
        return slots
    }

    override fun toString(): String = names.indices.joinToString(", ", "SlotTable[", "]") { "${names[it]}:${kinds[it]}" }

    private class LetDecl(
        val kind: Byte,
        /** Declaring BLOCK, FOR_STMT (C-style init), SWITCH_STMT, or the body block. */
        val scopeNode: Node,
        /** The IDENT token node, annotated so the declaration writes the slot. */
        val bindingNode: Node,
    )

    /**
     * Collects declarations of the function's own scope. Nested function subtrees are not descended:
     * every IDENT below them counts as captured (can only push a name to the store side). [letScope] is
     * the node a directly declared let/const is scoped to, or `null` (-> store).
     */
    private class Walker {
        val vars = LinkedHashSet<String>()
        val fnDecls = LinkedHashSet<String>()
        val storeForced = LinkedHashSet<String>()
        val captured = LinkedHashSet<String>()
        val letConsts = LinkedHashMap<String, LetDecl>()
        val declCount = HashMap<String, Int>()

        private fun count(name: String) {
            declCount[name] = (declCount[name] ?: 0) + 1
        }

        fun walk(node: Node, letScope: Node?) {
            if (node.isToken) return
            when (node.type) {
                NodeType.FN_EXPR -> {
                    // a named FN_EXPR binds its name into the defining context (declaration or expression)
                    if (node.size > 1 && node[1].isToken && node[1].token.type == TokenType.IDENT) fnDecls.add(node[1].text)
                    collectCaptured(node)
                }
                NodeType.FN_ARROW_EXPR -> collectCaptured(node)
                // a statement is transparent for let-scope: BLOCK -> STATEMENT -> VAR_STMT
                NodeType.STATEMENT -> for (i in 0 until node.size) walk(node[i], letScope)
                NodeType.BLOCK -> for (i in 0 until node.size) walk(node[i], node)
                NodeType.FOR_STMT -> {
                    // the C-style init VAR_STMT is let-scoped to the FOR_STMT itself
                    val cStyle = node.size > 3 && node[2].type == NodeType.VAR_STMT &&
                        node[3].isToken && node[3].token.type == TokenType.SEMI
                    for (i in 0 until node.size) walk(node[i], if (cStyle && i == 2) node else null)
                }
                NodeType.VAR_STMT -> {
                    val first = node.firstToken.type
                    val isVar = first == TokenType.VAR
                    val kind = if (first == TokenType.CONST) KIND_CONST else KIND_LET
                    for (i in 0 until node.size) {
                        val child = node[i]
                        if (child.type != NodeType.VAR_DECL) continue
                        val binding = child.first()
                        if (binding.isToken && binding.token.type == TokenType.IDENT) {
                            val name = binding.text
                            count(name)
                            if (isVar) {
                                vars.add(name)
                            } else if (letScope == null) {
                                storeForced.add(name)
                            } else if (letConsts.put(name, LetDecl(kind, letScope, binding)) != null) {
                                storeForced.add(name) // declCount also catches this
                            }
                        } else {
                            // destructuring pattern: every bound name stays in the store
                            for (ident in binding.findChildren(TokenType.IDENT)) {
                                storeForced.add(ident.text)
                                count(ident.text)
                            }
                        }
                        for (j in 1 until child.size) walk(child[j], null)
                    }
                }
                NodeType.SWITCH_STMT -> {
                    // §14.12.11: clause-level let/const are scoped to the whole CaseBlock (the SWITCH_STMT);
                    // the discriminant evaluates outside it
                    for (i in 0 until node.size) {
                        val child = node[i]
                        if (child.type == NodeType.CASE_BLOCK || child.type == NodeType.DEFAULT_BLOCK) {
                            for (j in 0 until child.size) walk(child[j], node)
                        } else {
                            walk(child, null)
                        }
                    }
                }
                NodeType.TRY_STMT -> {
                    // the catch parameter binds in the store
                    if (node.size > 4 && node[2].isToken && node[2].token.type == TokenType.CATCH &&
                        node[3].isToken && node[3].token.type == TokenType.L_PAREN
                    ) {
                        val param = node[4]
                        if (param.isToken && param.token.type == TokenType.IDENT) {
                            storeForced.add(param.text)
                            count(param.text)
                        } else {
                            for (ident in param.findChildren(TokenType.IDENT)) {
                                storeForced.add(ident.text)
                                count(ident.text)
                            }
                        }
                    }
                    for (i in 0 until node.size) walk(node[i], null)
                }
                else -> for (i in 0 until node.size) walk(node[i], null)
            }
        }

        private fun collectCaptured(node: Node) {
            if (node.isToken) {
                if (node.token.type == TokenType.IDENT) captured.add(node.text)
                return
            }
            for (i in 0 until node.size) collectCaptured(node[i])
        }
    }

    companion object {
        /** Kill switch (tests compare both modes); upstream reads `-Dkarate.js.slotFrames`. */
        @Volatile
        var enabled: Boolean = true

        /** A slot not yet bound in this frame: reads and writes fall back to the name-keyed chain. */
        val UNDECLARED: Any = object {
            override fun toString(): String = "<undeclared>"
        }

        /** A let/const in its temporal dead zone: reads and writes throw ([tdzError]). */
        val TDZ: Any = object {
            override fun toString(): String = "<tdz>"
        }

        /** Cached "analysis declined" marker on [Node.meta]. */
        private val BAIL: Any = object {}

        /** Cached "loop-free body, analysis deferred to the second call" marker on [Node.meta]. */
        private val DEFERRED: Any = object {}

        const val KIND_PARAM: Byte = 0
        const val KIND_VAR: Byte = 1
        const val KIND_FN_DECL: Byte = 2
        const val KIND_LET: Byte = 3
        const val KIND_CONST: Byte = 4

        /** The TDZ ReferenceError (same as a store read of an uninitialized binding). */
        fun tdzError(name: String): JsErrorException = JsErrorException.uninitialized(name)

        /**
         * Creation-time entry point, cached on the function-definition node: analyzes eagerly only a
         * body with a loop; a loop-free body returns `null` and waits for [forNodeForced] at its second call.
         */
        fun forNodeEager(fnNode: Node, argNodes: List<Node>, body: Node): SlotTable? {
            val cached = fnNode.meta
            if (cached != null) return if (cached === BAIL || cached === DEFERRED) null else cached as SlotTable
            if (!hasLoop(body)) {
                fnNode.meta = DEFERRED
                return null
            }
            return analyzeAndCache(fnNode, argNodes, body, false)
        }

        /** Second-call entry point: analyzes a deferred (or never seen) body. */
        fun forNodeForced(fnNode: Node, argNodes: List<Node>, body: Node): SlotTable? {
            val cached = fnNode.meta
            if (cached != null && cached !== DEFERRED) return if (cached === BAIL) null else cached as SlotTable
            return analyzeAndCache(fnNode, argNodes, body, false)
        }

        /**
         * Program-scope entry point, cached on the PROGRAM node. Only scope-confined let/const are framed:
         * every top-level declaration stays in the store (it IS the engine's cross-eval bindings).
         * Gated on a top-level loop; permanent per node (no second-call hook for a program).
         */
        fun forProgram(program: Node): SlotTable? {
            val cached = program.meta
            if (cached != null) return if (cached === BAIL) null else cached as SlotTable
            if (!hasLoop(program)) {
                program.meta = BAIL
                return null
            }
            return analyzeAndCache(program, emptyList(), program, true)
        }

        private fun analyzeAndCache(cacheNode: Node, argNodes: List<Node>, body: Node, programScope: Boolean): SlotTable? {
            val table = analyze(argNodes, body, programScope)
            cacheNode.meta = table ?: BAIL
            return table
        }

        /** True when [node] contains a loop outside nested function subtrees. */
        private fun hasLoop(node: Node): Boolean {
            if (node.isToken) return false
            return when (node.type) {
                NodeType.FOR_STMT, NodeType.WHILE_STMT, NodeType.DO_WHILE_STMT -> true
                NodeType.FN_EXPR, NodeType.FN_ARROW_EXPR -> false
                else -> (0 until node.size).any { hasLoop(node[it]) }
            }
        }

        /** [programScope]: [body] is a PROGRAM; the function-scoped class stays empty (those names are the store's). */
        internal fun analyze(argNodes: List<Node>, body: Node, programScope: Boolean = false): SlotTable? {
            val paramCount = argNodes.size
            val paramNames = arrayOfNulls<String>(paramCount)
            for (i in 0 until paramCount) {
                val first = argNodes[i].first()
                if (first.firstToken.type == TokenType.DOT_DOT_DOT) return null // rest param
                if (first.type == NodeType.LIT_ARRAY || first.type == NodeType.LIT_OBJECT) return null // destructuring
                val name = first.text
                for (j in 0 until i) if (name == paramNames[j]) return null // duplicate param name
                paramNames[i] = name
            }
            val w = Walker()
            w.walk(body, if (body.type == NodeType.BLOCK) body else null)
            // default-value expressions run in the function context too (no declarations in them)
            for (argNode in argNodes) defaultExpr(argNode)?.let { w.walk(it, null) }
            // let/const eligibility: one declaration of the name in the whole function, not otherwise bound;
            // an ineligible one forces EVERY declaration of the name to the store
            val paramSet = paramNames.filterNotNullTo(LinkedHashSet())
            for (name in w.letConsts.keys) {
                if ((w.declCount[name] ?: 0) != 1 || name in paramSet || name in w.vars || name in w.fnDecls) {
                    w.storeForced.add(name)
                }
            }
            w.letConsts.keys.removeAll(w.storeForced)
            val functionScoped = LinkedHashSet<String>()
            if (!programScope) {
                functionScoped.addAll(paramSet)
                functionScoped.addAll(w.vars)
                functionScoped.addAll(w.fnDecls)
                functionScoped.removeAll(w.storeForced)
            }
            // body-top-level let/const behave like function-scoped names (their scope ends with the frame)
            val scopedNames = ArrayList<String>()
            for ((name, let) in w.letConsts) {
                if (name in w.captured) continue
                if (!programScope && let.scopeNode === body) functionScoped.add(name) else scopedNames.add(name)
            }
            functionScoped.removeAll(w.captured)
            functionScoped.remove("arguments")
            functionScoped.remove("this")
            if (functionScoped.isEmpty() && scopedNames.isEmpty()) return null // nothing to gain

            val total = functionScoped.size + scopedNames.size
            val names = ArrayList<String>(total)
            val kinds = ByteArray(total)
            val byName = HashMap<String, Int>()
            val allSlots = HashMap<String, Int>()
            for (name in functionScoped) {
                val idx = names.size
                val let = w.letConsts[name]
                kinds[idx] = when {
                    let != null -> let.kind
                    name in w.fnDecls && name !in w.vars -> KIND_FN_DECL
                    name in w.vars -> KIND_VAR
                    else -> KIND_PARAM
                }
                names.add(name)
                byName[name] = idx
                allSlots[name] = idx
            }
            // scope-confined lets: slots + subtree annotations, no byName entry
            for (name in scopedNames) {
                val idx = names.size
                kinds[idx] = w.letConsts.getValue(name).kind
                names.add(name)
                allSlots[name] = idx
            }
            val paramSlots = IntArray(paramCount) { byName[paramNames[it]] ?: -1 }
            val table = SlotTable(names.toTypedArray(), kinds, paramSlots, byName)
            // annotate: function-scoped names in the whole body (minus nested functions) ...
            if (byName.isNotEmpty()) {
                annotate(body, byName)
                for (argNode in argNodes) defaultExpr(argNode)?.let { annotate(it, byName) }
            }
            // ... scope-confined names within their declaring subtree only
            for (name in scopedNames) {
                val let = w.letConsts.getValue(name)
                val one = mapOf(name to allSlots.getValue(name))
                if (let.scopeNode.type == NodeType.SWITCH_STMT) {
                    // the discriminant is outside the CaseBlock: annotate the clauses only
                    for (i in 0 until let.scopeNode.size) {
                        val child = let.scopeNode[i]
                        if (child.type == NodeType.CASE_BLOCK || child.type == NodeType.DEFAULT_BLOCK) annotate(child, one)
                    }
                } else {
                    annotate(let.scopeNode, one)
                }
            }
            // binding-node annotation for every slotted let/const: the declaration writes the slot
            for ((name, let) in w.letConsts) {
                allSlots[name]?.let { let.bindingNode.slot = it }
            }
            return table
        }

        /** The default-value EXPR of a FN_DECL_ARG (`a = expr`), or `null`. */
        private fun defaultExpr(argNode: Node): Node? =
            if (argNode.type == NodeType.FN_DECL_ARG && argNode.size >= 3 && argNode[1].isToken &&
                argNode[1].token.type == TokenType.EQ && argNode[2].type == NodeType.EXPR
            ) argNode[2] else null

        /** Stamps [Node.slot] on REF_EXPR identifier occurrences of [names], skipping nested functions. */
        private fun annotate(node: Node, names: Map<String, Int>) {
            if (node.isToken) return
            when (node.type) {
                NodeType.FN_EXPR, NodeType.FN_ARROW_EXPR -> {} // not ours
                NodeType.REF_EXPR -> {
                    val first = node.first()
                    if (first.isToken && first.token.type == TokenType.IDENT) {
                        names[node.text]?.let { node.slot = it }
                    } else {
                        annotate(first, names) // REF_EXPR wrapping another expression
                    }
                }
                else -> for (i in 0 until node.size) annotate(node[i], names)
            }
        }
    }
}
