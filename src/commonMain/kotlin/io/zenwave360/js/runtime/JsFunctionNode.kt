// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.TokenType

/**
 * A user-defined function (declaration, expression, arrow, method): its definition node, parameters,
 * body, the context it was created in (lexical scope) and the let/const cells captured there.
 *
 * Every JS-to-JS call funnels through [bindArgsAndExecute], the one place runaway recursion becomes a
 * catchable RangeError: a platform stack overflow is caught there (a fixed depth limit cannot be
 * portable: JVM thread stacks and the Node stack differ widely).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsFunctionNode.java. Dropped (D38): async,
 * generator, class state (`isClassConstructor`, `homeObject`, fields, private names), debugger events.
 */
internal class JsFunctionNode(
    val arrow: Boolean,
    val node: Node,
    val argNodes: List<Node>,
    /** BLOCK, or the EXPR of a concise arrow body. */
    val body: Node,
    val declaredContext: CoreContext?,
    /**
     * Name of a named function EXPRESSION: bound immutably in the function's own scope only.
     * QUIRK Q500 (fixed): upstream declared it in the enclosing scope (`var f = function g(){}` leaked `g`).
     */
    selfName: String? = null,
) : JsFunction() {

    val argCount: Int = argNodes.size

    /**
     * Lexical strictness: an own `"use strict"` prologue or a strict defining context; copied onto the
     * call frame.
     */
    val strict: Boolean = (declaredContext != null && declaredContext.strict) ||
        (body.type == NodeType.BLOCK && Interpreter.hasUseStrictDirective(body))

    /**
     * let/const cells of the defining context at creation time (shared cells, frozen shape), plus the
     * immutable self binding of a named function expression (§15.2.5: sloppy writes ignored, strict
     * ones throw).
     */
    val capturedBindings: BindingsStore?

    /** Slot-frame analysis (cached on the node): eager for loop bodies, else at this instance's second call. */
    var slotTable: SlotTable? = if (SlotTable.enabled) SlotTable.forNodeEager(node, argNodes, body) else null

    private var callCount = 0

    init {
        length = expectedArgCount(argNodes)
        var snapshot = captureSnapshot(declaredContext)
        if (selfName != null) {
            name = selfName
            val self = BindingSlot(selfName, this)
            self.attrs = 0
            self.attrsExplicit = true
            snapshot = (snapshot ?: LinkedHashMap(2)).also { it[selfName] = self }
        }
        capturedBindings = if (snapshot == null) null else BindingsStore.captured(snapshot)
    }

    override val source: String get() = node.textIncludingWhitespace

    /** A method / accessor (`{ m() {} }`): no `prototype`, not a constructor (§15.4.4). */
    val method: Boolean = !arrow && node.size > 0 && node.first().type == NodeType.FN_DECL_ARGS

    // QUIRK Q549 (fixed): arrows and methods are not constructors and have no own `prototype`
    override fun isConstructable(): Boolean = !arrow && !method

    override fun resolveOwnIntrinsic(name: String): Any? =
        if (name == "prototype" && !isConstructable()) null else super.resolveOwnIntrinsic(name)

    override fun ownIntrinsicNames(): Iterable<String> =
        if (isConstructable()) super.ownIntrinsicNames() else super.ownIntrinsicNames().filter { it != "prototype" }

    override fun call(context: Context, args: Array<Any?>): Any? {
        // a host caller (no JS caller context): an uncaught throw surfaces as an EngineException here,
        // as evalProgram does at the statement boundary
        val hostCall = context !is CoreContext
        val parentContext = (context as? CoreContext) ?: declaredContext!!
        val functionContext = CoreContext(parentContext, node, args, declaredContext, capturedBindings)
        functionContext.strict = strict
        if (arrow) Interpreter.bindArrowThis(functionContext, this)
        // a host may call a shared function outside any eval: run it against the declaring engine
        val declaringEngine = declaredContext?.engine
        if (declaringEngine == null || declaringEngine === Engine.current) {
            val result = bindArgsAndExecute(functionContext, parentContext, args)
            return if (hostCall) hostResult(functionContext, parentContext, result) else result
        }
        val prev = Engine.enter(declaringEngine)
        try {
            val result = bindArgsAndExecute(functionContext, parentContext, args)
            return if (hostCall) hostResult(functionContext, parentContext, result) else result
        } finally {
            Engine.exit(prev)
        }
    }

    /** Host-invocation boundary: an uncaught JS throw becomes an [EngineException]; the declaring context is left clean. */
    private fun hostResult(functionContext: CoreContext, parentContext: CoreContext, result: Any?): Any? {
        if (functionContext.isError()) {
            val ex = Interpreter.errorAsException(functionContext, node)
            parentContext.reset()
            throw ex
        }
        return result
    }

    /** Called with a prepared call context (closure, `this`, strictness). */
    fun bindArgsAndExecute(functionContext: CoreContext, parentContext: CoreContext, args: Array<Any?>): Any? {
        // function entry is a budget safe point (unbounded recursion under try/catch)
        val engine = functionContext.root.engine
        engine.step()
        engine.enterCall()
        functionContext.callee = this
        try {
            return executeBody(functionContext, parentContext, args)
        } catch (t: Throwable) {
            if (isStackOverflow(t)) throw JsErrorException.rangeError("Maximum call stack size exceeded")
            throw t
        } finally {
            engine.exitCall()
        }
    }

    private fun executeBody(functionContext: CoreContext, parentContext: CoreContext, args: Array<Any?>): Any? {
        var table = slotTable
        if (table == null && SlotTable.enabled && ++callCount == 2) {
            table = SlotTable.forNodeForced(node, argNodes, body)
            slotTable = table
        }
        if (table != null) {
            functionContext.frame = table.newFrame()
            functionContext.frameTable = table
        }
        for (i in 0 until argCount) {
            val argNode = argNodes[i]
            val first = argNode.first()
            if (first.firstToken.type == TokenType.DOT_DOT_DOT) { // rest
                val rest = ArrayList<Any?>()
                for (j in i until args.size) rest.add(args[j])
                val restTarget = argNode[1]
                if (restTarget.type == NodeType.LIT_ARRAY || restTarget.type == NodeType.LIT_OBJECT) {
                    Interpreter.evalAssign(restTarget, functionContext, BindScope.VAR, JsArray(rest), true)
                } else {
                    functionContext.put(restTarget.text, JsArray(rest))
                }
                if (functionContext.isError()) break
                continue
            }
            var argValue = if (i < args.size) args[i] else JsUndefined
            if (argValue === JsUndefined && argNode.type == NodeType.FN_DECL_ARG && argNode.size >= 3 &&
                argNode[1].isToken && argNode[1].token.type == TokenType.EQ && argNode[2].type == NodeType.EXPR
            ) {
                argValue = Interpreter.eval(argNode[2], functionContext)
                if (first.isToken) Interpreter.nameAnonymousFunction(argNode[2], argValue, first.text)
            }
            if (first.type == NodeType.LIT_ARRAY || first.type == NodeType.LIT_OBJECT) {
                Interpreter.evalAssign(first, functionContext, BindScope.VAR, argValue, true)
            } else {
                // `table`, not the field: a concurrent call may publish the field mid-invocation
                val slot = if (table == null) -1 else table.paramSlots[i]
                if (slot >= 0) functionContext.frame!![slot] = argValue else functionContext.put(first.text, argValue)
            }
            if (functionContext.isError()) break // a throwing default / destructuring skips the body
        }
        val result: Any?
        if (functionContext.isError()) {
            result = JsUndefined
        } else {
            if (body.type == NodeType.BLOCK) {
                // QUIRK Q241 (fixed): FunctionDeclarationInstantiation binds every `var` to undefined on
                // entry (§10.2.11); upstream declared a var only when its statement ran
                val names = LexicalScope.ofFunctionBody(body, argNodes).hoistedVars
                for (name in names) functionContext.put(name, JsUndefined)
            }
            result = Interpreter.eval(body, functionContext)
        }
        // exit: only a throw propagates to the caller
        if (functionContext.isError()) parentContext.updateFrom(functionContext)
        if (body.type != NodeType.BLOCK) return result
        // falling off the end completes with undefined; only an explicit `return null` yields null
        return if (functionContext.exitType == null) JsUndefined else functionContext.returnValue
    }

    private companion object {
        /** §15.1.5 ExpectedArgumentCount: params before the first default or rest. */
        fun expectedArgCount(argNodes: List<Node>): Int {
            var count = 0
            for (argNode in argNodes) {
                if (argNode.first().firstToken.type == TokenType.DOT_DOT_DOT) break
                if (argNode.type == NodeType.FN_DECL_ARG && argNode.size >= 3 && argNode[1].isToken &&
                    argNode[1].token.type == TokenType.EQ
                ) break
                count++
            }
            return count
        }

        fun captureSnapshot(context: CoreContext?): LinkedHashMap<String, BindingSlot>? {
            val bindings = context?.bindings ?: return null
            var snapshot: LinkedHashMap<String, BindingSlot>? = null
            for (key in bindings.keys()) {
                val s = bindings.getSlot(key)
                if (s != null && s.scope != null) { // let/const only
                    val snap = snapshot ?: LinkedHashMap<String, BindingSlot>(4).also { snapshot = it }
                    snap[key] = s // the cell, not a copy
                }
            }
            return snapshot
        }
    }
}
