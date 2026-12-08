// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.JsParser
import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.TokenType
import kotlin.concurrent.Volatile

/**
 * The lexically declared names (`let` / `const`) of one scope node, created uninitialized on scope
 * entry so every access before the declaration throws (TDZ). Spec: BlockDeclarationInstantiation
 * (§14.2.3) for a Block and a switch CaseBlock, FunctionDeclarationInstantiation for a function body,
 * GlobalDeclarationInstantiation for a Script, the TDZ environment of a `for` head (§14.7.4.2,
 * §14.7.5.6).
 *
 * Cached on [Node.meta] of BLOCK / FOR_STMT / SWITCH_STMT nodes ([of]); a PROGRAM's meta belongs to
 * its [SlotTable], so programs use [compute]. Scopes declaring nothing share [NONE].
 *
 * Storage split: a name the running frame's [SlotTable] holds as a let/const slot is armed to
 * [SlotTable.TDZ] in the frame; every other name gets an uninitialized [BindingSlot] at the scope's level.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/LexicalScope.java.
 */
internal class LexicalScope private constructor(
    val names: Array<String>,
    val scopes: Array<BindScope>,
    /**
     * Function bodies only ([ofFunctionBody]): the VarDeclaredNames bound to `undefined` on entry
     * (§10.2.11), minus parameter names and `arguments`; `null` for other scopes.
     */
    private val varNames: Array<String>? = null,
) {

    val hoistedVars: Array<String> get() = varNames ?: EMPTY_NAMES

    /** (table, slots) of the last frame table this scope ran under; one holder so a racing reader never sees a torn pair. */
    @Volatile
    private var cachedFrameSlots: FrameSlots? = null

    private class FrameSlots(val table: SlotTable, val slots: IntArray?)

    /**
     * Creates this scope's bindings in their TDZ. Call right after `CoreContext.enterScope` and before
     * function declarations are hoisted, so hoisted closures capture the uninitialized cells.
     */
    fun instantiate(context: CoreContext) {
        val frame = context.frame
        val table = context.frameTable
        val slots = if (frame == null || table == null) null else frameSlots(table)
        for (i in names.indices) {
            val s = slots?.get(i) ?: -1
            if (s >= 0) {
                frame!![s] = SlotTable.TDZ
            } else {
                context.declareUninitialized(names[i], scopes[i])
            }
        }
    }

    /** The frame slot of each of [names] under [table], -1 for a name kept in the store; `null` when none is framed. */
    fun frameSlots(table: SlotTable): IntArray? {
        var fs = cachedFrameSlots
        if (fs == null || fs.table !== table) {
            fs = FrameSlots(table, table.lexicalSlots(names))
            cachedFrameSlots = fs
        }
        return fs.slots
    }

    /**
     * Script top level: the store only, and a name already lexically bound at this level by an EARLIER
     * eval on the same engine is left as is (REPL re-declaration, see `CoreContext.declare`).
     */
    fun instantiateGlobal(context: CoreContext) {
        for (i in names.indices) {
            val existing = context.bindings?.getSlot(names[i])
            if (existing != null && existing.scope != null && existing.level == context.currentLevel) continue
            context.declareUninitialized(names[i], scopes[i])
        }
    }

    companion object {
        private val EMPTY_NAMES = emptyArray<String>()

        val NONE: LexicalScope = LexicalScope(emptyArray(), emptyArray())

        /**
         * The cached instance for a function body BLOCK, carrying its hoisted var names as well (the
         * body's [of] then finds it). [argNodes]: the function's parameter nodes.
         */
        fun ofFunctionBody(body: Node, argNodes: List<Node>): LexicalScope {
            val m = body.meta
            if (m is LexicalScope && m.varNames != null) return m
            val lexical = if (m is LexicalScope) m else compute(body)
            val vars = varNames(body)
            if (vars.isNotEmpty()) {
                val params = ArrayList<String>()
                for (argNode in argNodes) {
                    // a concise single-parameter arrow is its own arg node: its first child is the name
                    if (argNode.type == NodeType.FN_ARROW_EXPR) params.add(argNode.first().text) else JsParser.boundNames(argNode, params)
                }
                vars.removeAll { it in params || it == "arguments" }
            }
            val ls = LexicalScope(lexical.names, lexical.scopes, if (vars.isEmpty()) EMPTY_NAMES else vars.toTypedArray())
            body.meta = ls
            return ls
        }

        /** VarDeclaredNames of a function body or script (nested functions excluded), deduplicated, in source order. */
        fun varNames(body: Node): MutableList<String> {
            val all = ArrayList<String>()
            JsParser.varDeclaredNames(body, all)
            return all.distinct().toMutableList()
        }

        /** The cached instance for a BLOCK / FOR_STMT / SWITCH_STMT node. */
        fun of(node: Node): LexicalScope {
            val m = node.meta
            if (m is LexicalScope) return m
            val ls = compute(node)
            node.meta = ls
            return ls
        }

        /** Uncached (PROGRAM nodes). */
        fun compute(node: Node): LexicalScope {
            val names = ArrayList<String>(4)
            val consts = ArrayList<Boolean>(4)
            when (node.type) {
                NodeType.BLOCK, NodeType.PROGRAM -> JsParser.lexicalDeclarations(node, names, consts)
                NodeType.SWITCH_STMT -> {
                    // §14.12: every clause's StatementList shares the one CaseBlock scope
                    for (i in 0 until node.size) {
                        val child = node[i]
                        if (child.type == NodeType.CASE_BLOCK || child.type == NodeType.DEFAULT_BLOCK) {
                            JsParser.lexicalDeclarations(child, names, consts)
                        }
                    }
                }
                NodeType.FOR_STMT -> {
                    // the ForDeclaration / LexicalDeclaration of the head (C-style init or for-in/of binding)
                    val head = if (node.size > 2) node[2] else null
                    if (head != null && head.type == NodeType.VAR_STMT && head.firstToken.type != TokenType.VAR) {
                        val isConst = head.firstToken.type == TokenType.CONST
                        for (i in 0 until head.size) {
                            val declarator = head[i]
                            if (declarator.type == NodeType.VAR_DECL) {
                                val before = names.size
                                JsParser.boundNames(declarator, names)
                                repeat(names.size - before) { consts.add(isConst) }
                            }
                        }
                    }
                }
                else -> {}
            }
            if (names.isEmpty()) return NONE
            return LexicalScope(
                names.toTypedArray(),
                Array(names.size) { if (consts[it]) BindScope.CONST else BindScope.LET },
            )
        }
    }
}
