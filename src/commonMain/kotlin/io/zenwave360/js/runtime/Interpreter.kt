// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsBudgetExceededException
import io.zenwave360.js.JsException
import io.zenwave360.js.parser.JsLexer
import io.zenwave360.js.parser.JsParser
import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.ParserException
import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.Token
import io.zenwave360.js.parser.TokenType

/**
 * Tree-walking evaluator over the parser's AST.
 *
 * Completion model: JS-level abrupt completions (return, break, continue, throw) are recorded on the
 * [CoreContext] (`stopAndReturn`, `stopAndThrow`, ...) and every evaluator checks `isStopped()` /
 * `isError()` after a sub-evaluation that may complete abruptly; engine-raised errors are Kotlin
 * exceptions ([JsErrorException]) that `try` statements convert to JS values. An abrupt operand stops
 * the rest of its expression (operands, arguments, elements, properties are not evaluated after it).
 *
 * Function name inference is NamedEvaluation at the syntactic sites only ([nameAnonymousFunction]).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Interpreter.java. Dropped (D38): classes and
 * `super`, private names, async/await, generators/`yield`, BigInt, debugger events / listeners / run
 * interceptors, Java-type construction, statement trace logging.
 */
internal object Interpreter {

    private val EMPTY_ARGS = arrayOf<Any?>()

    /**
     * The `empty` completion value of statements (§6.2.4): declarations, `;`, `break` / `continue`, an
     * empty block. Never escapes a statement list: if / loops / switch / try / the program turn it into
     * `undefined` (UpdateEmpty). Kotlin `null` is JS `null`, so it cannot double as `empty`.
     */
    private object Empty {
        override fun toString(): String = "<empty>"
    }

    /** UpdateEmpty(completion, undefined). */
    private fun orUndefined(v: Any?): Any? = if (v === Empty) JsUndefined else v

    /** Loop body completion [v] folded into the loop value [current] (§14.7.1.1 LoopContinues / UpdateEmpty). */
    private fun loopValue(v: Any?, current: Any?): Any? = if (v === Empty) current else v

    //=== call helpers =================================================================================================

    /**
     * §10.2.1.2 OrdinaryCallBindThis: a plain call (no receiver) gets `globalThis` when the callee is
     * sloppy, `undefined` when strict.
     */
    fun bindThisForCall(receiver: Any?, context: CoreContext, strict: Boolean): Any? {
        if (receiver == null || receiver === JsUndefined) return if (strict) JsUndefined else context.root.thisObject
        return receiver
    }

    /**
     * §10.2.1.3: an arrow has no own `this` (nor `arguments`): rebind from the declaring context, as the
     * call frame was seeded from the caller.
     */
    fun bindArrowThis(callContext: CoreContext, arrowFn: JsFunctionNode) {
        callContext.arrowFrame = true
        arrowFn.declaredContext?.let { callContext.thisObject = it.thisObject }
    }

    /** True iff [body] (PROGRAM or function BLOCK) opens with a `"use strict"` directive prologue (§11.2.1). */
    fun hasUseStrictDirective(body: Node): Boolean = JsParser.useStrictDirective(body)

    /** Loop-iteration safe point: step / time budget ([io.zenwave360.js.JsBudgetExceededException]). */
    private fun checkInterrupted(context: CoreContext) = context.root.engine.step()

    private fun fnArgs(fnArgs: Node): List<Node> = fnArgs.findImmediateChildren(NodeType.FN_DECL_ARG)

    /** Left operand of a binary expression. */
    private fun lhsOperand(node: Node, context: CoreContext): Any? = eval(node[0], context)

    /** Right operand, evaluated only if the left one completed normally. */
    private fun rhsOperand(node: Node, context: CoreContext): Any? = if (context.isError()) JsUndefined else eval(node[2], context)

    //=== NamedEvaluation ==============================================================================================

    /**
     * NamedEvaluation (§8.4.5, §13.15.2): when [expr] is an anonymous function definition (possibly
     * parenthesized) and [value] is the function it just created, the function gets [name].
     * QUIRK Q240 (fixed): upstream named ANY anonymous function value on binding writes
     * (`var g = (0, function(){})`, a parameter `p`), in `CoreContext.declare` / `update`.
     */
    fun nameAnonymousFunction(expr: Node, value: Any?, name: String) {
        if (value !is JsFunctionNode || !value.name.isNullOrEmpty()) return
        val fn = anonymousFunctionDefinition(expr) ?: return
        if (value.node === fn) value.name = name
    }

    /** The FN_EXPR / FN_ARROW_EXPR [n] denotes through EXPR / single-element EXPR_LIST / parentheses, else `null`. */
    private fun anonymousFunctionDefinition(n: Node): Node? {
        var cur = n
        while (true) {
            cur = when {
                (cur.type == NodeType.EXPR || cur.type == NodeType.EXPR_LIST) && cur.size == 1 -> cur.first()
                cur.type == NodeType.PAREN_EXPR && cur.size == 3 -> cur[1]
                cur.type == NodeType.REF_EXPR && cur.size == 1 && cur.first().type == NodeType.FN_ARROW_EXPR -> cur.first()
                else -> break
            }
        }
        return if (cur.type == NodeType.FN_EXPR || cur.type == NodeType.FN_ARROW_EXPR) cur else null
    }

    /** Function name for a property key: a symbol key names it `[description]` (§10.2.9 SetFunctionName). */
    private fun keyFunctionName(key: String?, symKey: JsSymbol?): String =
        if (symKey != null) (symKey.description?.let { "[$it]" } ?: "") else key ?: ""

    //=== bindings and destructuring ===================================================================================

    fun evalAssign(bindings: Node, context: CoreContext, bindScope: BindScope?, value: Any?, initialized: Boolean): Any? {
        when {
            bindings.type == NodeType.LIT_ARRAY || bindings.type == NodeType.LIT_OBJECT ->
                destructurePattern(bindings, context, bindScope, value, initialized)
            // assignment target (for-in/of `x`, `x.attr`, `x[i]`): PutValue, setters fire
            bindScope == null && (bindings.type == NodeType.REF_EXPR || bindings.type == NodeType.REF_DOT_EXPR ||
                bindings.type == NodeType.REF_BRACKET_EXPR) -> PropertyAccess.set(bindings, context, value)
            bindings.isToken && bindings.token.type == TokenType.IDENT ->
                declareBinding(bindings, bindings.text, context, bindScope, value, initialized)
            else -> for (varName in bindings.findChildren(TokenType.IDENT)) {
                context.declare(varName.text, value, toScope(bindScope), initialized)
            }
        }
        return value
    }

    private fun evalAssignExpr(node: Node, context: CoreContext): Any? {
        // QUIRK Q547 (fixed): a parenthesized simple target `(x) = 1` / `(o.p) += 1` is the same Reference
        // (§13.15.1, no NamedEvaluation); upstream threw "cannot set on PAREN_EXPR"
        val lhs = PropertyAccess.unwrapParens(node[0])
        val covered = lhs !== node[0]
        val operator = node[1].token.type
        if (operator == TokenType.PIPE_PIPE_EQ || operator == TokenType.AMP_AMP_EQ || operator == TokenType.QUES_QUES_EQ) {
            val result = PropertyAccess.logicalCompound(lhs, context, operator, node[2])
            if (lhs.type == NodeType.REF_EXPR && !covered) nameAnonymousFunction(node[2], result, lhs.text)
            return result
        }
        if (operator == TokenType.EQ) {
            if (lhs.type == NodeType.LIT_EXPR) {
                // destructuring assignment: the RHS evaluates first (§13.15.2)
                val value = eval(node[2], context)
                if (context.isStopped()) return value
                val pattern = lhs.first()
                if (pattern.type == NodeType.LIT_ARRAY || pattern.type == NodeType.LIT_OBJECT) {
                    destructurePattern(pattern, context, null, value, false)
                } else {
                    evalAssign(pattern, context, BindScope.VAR, value, true)
                }
                return value
            }
            // the LHS Reference (base + computed key) evaluates before the RHS
            val result = PropertyAccess.assign(lhs, context, node[2])
            if (lhs.type == NodeType.REF_EXPR && !covered) nameAnonymousFunction(node[2], result, lhs.text)
            return result
        }
        return PropertyAccess.compound(lhs, context, operator, node[2])
    }

    /**
     * Binds each leaf of a destructuring [pattern] from [source]: declarations when [bindScope] is
     * non-null, assignments (`update` / PutValue) otherwise. Defaults fire on `undefined` only.
     */
    /** The pre-evaluated Reference of an assignment-pattern element that is a member expression, else `null`. */
    private fun memberTargetSite(target: Node, bindScope: BindScope?, context: CoreContext): Any? {
        if (bindScope != null) return null
        val t = PropertyAccess.unwrapParens(target)
        if (t.type != NodeType.REF_DOT_EXPR && t.type != NodeType.REF_BRACKET_EXPR) return null
        return PropertyAccess.resolveAssignmentTarget(t, context)
    }

    private fun destructurePattern(pattern: Node, context: CoreContext, bindScope: BindScope?, source: Any?, initialized: Boolean) {
        // §13.3.3.5: GetIterator / RequireObjectCoercible both fail for null and undefined
        if (source == null || source === JsUndefined) throw JsErrorException.typeError("cannot destructure $source")
        if (pattern.type == NodeType.LIT_ARRAY) {
            val iter = IterUtils.getIterator(source, context)
            val last = pattern.size - 1
            // IteratorClose when the pattern ends before the iterator is exhausted (§13.15.5.3); on an
            // abrupt binding it still runs but the original throw wins
            var abrupt = false
            try {
                for (i in 1 until last) {
                    val elem = pattern[i]
                    val first = elem[0]
                    if (first.isToken && first.token.type == TokenType.DOT_DOT_DOT) {
                        // QUIRK Q551 (fixed): a member-expression assignment target is evaluated before
                        // the iterator is stepped (§13.15.5.5), so its throw closes the iterator
                        val site = memberTargetSite(elem[1], bindScope, context)
                        if (context.isError()) {
                            abrupt = true
                            break
                        }
                        val rest = JsArray()
                        while (iter.hasNext()) rest.list.add(iter.next())
                        if (site != null) PropertyAccess.writeResolvedTarget(site, rest, context) else bindTarget(elem[1], context, bindScope, rest, initialized)
                        break
                    } else if (first.isToken && first.token.type == TokenType.COMMA) {
                        if (iter.hasNext()) iter.next()
                    } else {
                        val site = memberTargetSite(first, bindScope, context)
                        if (context.isError()) {
                            abrupt = true
                            break
                        }
                        var v: Any? = JsUndefined
                        if (iter.hasNext()) {
                            val temp = iter.next()
                            if (temp !== JsUndefined) v = temp
                        }
                        if (site != null) PropertyAccess.writeResolvedTarget(site, v, context) else bindTarget(first, context, bindScope, v, initialized)
                    }
                    if (context.isError()) {
                        abrupt = true
                        break
                    }
                }
            } catch (e: RuntimeException) {
                iter.close(context, true)
                throw e
            }
            iter.close(context, abrupt)
        } else if (pattern.type == NodeType.LIT_OBJECT) {
            val objSource = source as? ObjectLike
            val map = source as? Map<*, *>
            val consumed = HashSet<String>()
            val last = pattern.size - 1
            for (i in 1 until last) {
                val elem = pattern[i]
                // every element but the last carries its trailing COMMA
                var sz = elem.size
                if (sz > 0 && elem[sz - 1].isToken && elem[sz - 1].token.type == TokenType.COMMA) sz--
                val keyNode = elem.first()
                val keyType = keyNode.token.type
                if (keyType == TokenType.DOT_DOT_DOT) {
                    val rest = JsObject()
                    Terms.copyDataProperties(rest, source, consumed, context)
                    if (context.isError()) return
                    bindTarget(elem[1], context, bindScope, rest, initialized)
                    break
                }
                val computed = keyType == TokenType.L_BRACKET
                val afterKeyPos = if (computed) 3 else 1
                val key: String
                if (computed) {
                    val keyValue = eval(elem[1], context)
                    if (context.isError()) return
                    key = Terms.toPropertyKey(keyValue, context)
                } else {
                    key = literalKey(keyNode.token)
                }
                consumed.add(key)
                var v: Any? = JsUndefined
                if (objSource != null) {
                    // receiver-aware read: an accessor's getter runs (and may throw)
                    val temp = objSource.getMember(key, objSource, context)
                    if (context.isError()) return
                    // a `null` read is a present null or an absent key: only absence lets the default fire
                    if (temp == null) {
                        if (inChain(objSource, key)) v = null
                    } else if (temp !== JsUndefined) {
                        v = temp
                    }
                } else if (map != null && map.containsKey(key)) {
                    val temp = map[key]
                    if (temp !== JsUndefined) v = temp
                } else {
                    // primitive source (`var {length} = 'abc'`): read through its wrapper
                    val temp = PropertyAccess.getByName(source, key, false, context, false)
                    if (context.isError()) return
                    if (temp != null && temp !== JsUndefined) v = temp
                }
                if (!computed && sz < 3) { // shorthand {foo}
                    bindLeaf(keyNode, key, context, bindScope, v, initialized)
                } else if (!computed && sz == 3 && elem[1].token.type == TokenType.EQ) { // {foo = default}
                    if (v === JsUndefined) {
                        v = eval(elem[2], context)
                        nameAnonymousFunction(elem[2], v, key)
                    }
                    if (context.isError()) return
                    bindLeaf(keyNode, key, context, bindScope, v, initialized)
                } else { // {foo: target}, {foo: target = default}, {[k]: target}
                    bindTarget(elem[afterKeyPos + 1], context, bindScope, v, initialized)
                }
                if (context.isError()) return
            }
        }
    }

    /** True when [key] exists on [obj] or its prototype chain (tells a present `null` from an absent key). */
    private fun inChain(obj: ObjectLike, key: String): Boolean {
        var o: ObjectLike? = obj
        while (o != null) {
            if (o.isOwnProperty(key)) return true
            o = o.prototype
        }
        return false
    }

    /**
     * Binds [value] to one destructuring target: an identifier, a property reference (assignment mode),
     * a nested pattern, any of them behind a default (`target = default`, fired on `undefined`).
     */
    private fun bindTarget(target: Node, context: CoreContext, bindScope: BindScope?, value: Any?, initialized: Boolean) {
        var node = target
        var v = value
        if (node.type == NodeType.EXPR) node = node.first()
        if (node.type == NodeType.ASSIGN_EXPR) {
            val defaultNode = node.last()
            node = node.first()
            if (v === JsUndefined) {
                v = eval(defaultNode, context)
                if (context.isError()) return
                if (node.type == NodeType.REF_EXPR) nameAnonymousFunction(defaultNode, v, node.text)
            }
        }
        val inner = if (node.type == NodeType.LIT_EXPR) node.first() else node
        when {
            inner.type == NodeType.LIT_ARRAY || inner.type == NodeType.LIT_OBJECT -> destructurePattern(inner, context, bindScope, v, initialized)
            node.type == NodeType.REF_EXPR -> bindLeaf(node, node.text, context, bindScope, v, initialized)
            node.type == NodeType.REF_DOT_EXPR || node.type == NodeType.REF_BRACKET_EXPR -> PropertyAccess.set(node, context, v)
            node.isToken && node.token.type == TokenType.IDENT -> bindLeaf(node, node.text, context, bindScope, v, initialized)
        }
    }

    private fun bindLeaf(node: Node, name: String, context: CoreContext, bindScope: BindScope?, value: Any?, initialized: Boolean) {
        if (bindScope != null) {
            declareBinding(node, name, context, bindScope, value, initialized)
        } else if (node.type == NodeType.REF_EXPR) {
            PropertyAccess.set(node, context, value) // slot-aware PutValue
        } else {
            context.update(name, value)
        }
    }

    /**
     * Declaration write, slot-aware: a binding IDENT annotated by [SlotTable] (scope-confined let/const)
     * writes its frame slot directly; everything else routes by name through `CoreContext.declare`.
     */
    private fun declareBinding(node: Node, name: String, context: CoreContext, bindScope: BindScope?, value: Any?, initialized: Boolean) {
        val slot = node.slot
        val frame = context.frame
        if (slot >= 0 && frame != null && bindScope != null) {
            frame[slot] = if (initialized) value else SlotTable.TDZ
            return
        }
        context.declare(name, value, toScope(bindScope), initialized)
    }

    private fun toScope(scope: BindScope?): BindScope? = if (scope == BindScope.VAR) null else scope

    /** Property key of a literal key token: string value, canonical number string, or identifier name. */
    private fun literalKey(token: Token): String = when (token.type) {
        TokenType.S_STRING, TokenType.D_STRING -> Terms.literalValue(token) as String
        // QUIRK Q503 (fixed): upstream used the numeric literal's source text (`{0x10: 1}` keyed "0x10", `{1.0: 1}` "1.0")
        TokenType.NUMBER -> Terms.numberToString(Terms.literalValue(token) as Number)
        else -> token.text
    }

    //=== blocks, labels, completion ===================================================================================

    private fun evalBlock(node: Node, context: CoreContext): Any? {
        context.enterScope(ContextScope.BLOCK, node)
        instantiateLexicalScope(node, context)
        // function declarations are bound before any statement runs (and skipped below, so property
        // writes made on the hoisted function survive)
        hoistFunctionDeclarations(node, context)
        var blockResult: Any? = Empty
        try {
            for (i in 0 until node.size) {
                val child = node[i]
                if (child.type == NodeType.STATEMENT) {
                    if (isFunctionDeclarationStatement(child)) continue
                    val v = eval(child, context)
                    // QUIRK Q533 (fixed): StatementList completion = last non-empty value (§14.2.2), also
                    // carried through a break / continue (UpdateEmpty); upstream had no `empty`
                    if (v !== Empty) blockResult = v
                    if (context.isStopped()) break
                }
            }
        } finally {
            context.exitScope()
        }
        return if (context.isStopped() && context.exitType == ExitType.RETURN) context.returnValue else blockResult
    }

    private fun evalBreakStmt(node: Node, context: CoreContext): Any? {
        context.stopAndBreak(if (node.size > 1 && node[1].isToken && node[1].token.type == TokenType.IDENT) node[1].text else null)
        return Empty
    }

    private fun evalContinueStmt(node: Node, context: CoreContext): Any? {
        context.stopAndContinue(if (node.size > 1 && node[1].isToken && node[1].token.type == TokenType.IDENT) node[1].text else null)
        return Empty
    }

    private fun evalLabelledStmt(node: Node, context: CoreContext): Any? {
        val result = eval(node[2], context)
        // a break aimed at a loop / switch was consumed there; what reaches here targets this labelled statement
        if (context.isBreaking() && node.first().text == context.exitLabel) context.reset()
        return result
    }

    /** Does a pending BREAK / CONTINUE target this loop or switch? Unlabelled always does. */
    private fun targetsStatement(context: CoreContext, node: Node): Boolean {
        val label = context.exitLabel
        return label == null || hasLabel(node, label)
    }

    /** Labels live on the LABELLED_STMT ancestors, one STATEMENT wrapper apart; they stack (`a: b: for`). */
    private fun hasLabel(node: Node, label: String): Boolean {
        var parent = node.parent
        while (parent != null && parent.type == NodeType.STATEMENT) {
            parent = parent.parent
            if (parent == null || parent.type != NodeType.LABELLED_STMT) return false
            if (label == parent.first().text) return true
            parent = parent.parent
        }
        return false
    }

    private fun evalDeleteExpr(node: Node, context: CoreContext): Any? = PropertyAccess.delete(node[1].first(), context)

    private fun evalExprList(node: Node, context: CoreContext): Any? {
        var result: Any? = null
        for (i in 0 until node.size) {
            val child = node[i]
            if (child.type == NodeType.EXPR) {
                result = eval(child, context)
                // `(b(), ok())`: an abrupt left operand stops the comma expression
                if (context.isStopped()) break
            }
        }
        return result
    }

    /** The optional-chain short-circuit sentinel becomes `undefined` at the chain root. */
    private fun chainStepResult(result: Any?, node: Node): Any? =
        if (result === PropertyAccess.SHORT_CIRCUITED && PropertyAccess.isChainRoot(node)) JsUndefined else result

    //=== calls ========================================================================================================

    private fun evalFnCall(callNode: Node, context: CoreContext, newKeyword: Boolean): Any? {
        var node = callNode
        val fnArgsNode: Node?
        if (newKeyword) {
            node = node.first()
            // `new a` / `new a.b` without parentheses
            // QUIRK Q502 (fixed): upstream took any 3-child operand (`new a.b`) as a call: it constructed `a`
            if (node.type != NodeType.FN_CALL_EXPR) {
                fnArgsNode = null
            } else {
                fnArgsNode = node[2]
                node = node.first()
            }
        } else {
            fnArgsNode = node[2]
            node = node.first()
        }
        val o = PropertyAccess.getCallable(node, context)
        val receiver = context.callReceiver // consume immediately
        if (o === PropertyAccess.SHORT_CIRCUITED) return PropertyAccess.SHORT_CIRCUITED
        if (context.isError()) return JsUndefined
        return invokeCallable(o, receiver, fnArgsNode, newKeyword, node, context)
    }

    /** `a?.(args)`: REF_DOT_EXPR[base, FN_CALL_EXPR[?., (, args, )]]; a nullish callee short-circuits the whole call. */
    private fun evalOptionalCall(node: Node, context: CoreContext): Any? {
        val o = PropertyAccess.getCallable(node.first(), context)
        val receiver = context.callReceiver
        if (o === PropertyAccess.SHORT_CIRCUITED) return PropertyAccess.SHORT_CIRCUITED
        if (context.isError()) return JsUndefined
        if (o == null || o === JsUndefined) return PropertyAccess.SHORT_CIRCUITED
        val callExpr = node[1]
        return invokeCallable(o, receiver, callExpr[2], false, node.first(), context)
    }

    private fun invokeCallable(o: Any?, receiver: Any?, fnArgsNode: Node?, newKeyword: Boolean, node: Node, context: CoreContext): Any? {
        // QUIRK Q542 (fixed): the arguments are evaluated before the callee is checked callable /
        // constructor (§13.3.6.1 EvaluateCall, §13.3.5.1 EvaluateNew); upstream threw first
        val args = evalCallArgs(fnArgsNode, context)
        // an argument that threw means there is no call to make
        if (context.isError()) return JsUndefined
        if (o !is JsCallable) throw JsErrorException.notAFunction(node)
        if (newKeyword && !o.isConstructable()) throw JsErrorException.typeError("${node.textIncludingWhitespace} is not a constructor")
        if (o.isExternal()) marshalExternalArgs(args)
        var newInstance: JsObject? = null
        var result: Any?
        if (o is JsFunctionNode) {
            val callContext = CoreContext(context, node, args, o.declaredContext, o.capturedBindings)
            callContext.strict = o.strict
            if (newKeyword) {
                callContext.callInfo = CallInfo(true, o)
                newInstance = newInstanceFor(o)
                callContext.thisObject = newInstance
            } else if (!o.arrow) {
                callContext.thisObject = bindThisForCall(receiver, context, o.strict)
            } else {
                bindArrowThis(callContext, o)
            }
            result = o.bindArgsAndExecute(callContext, context, args)
        } else {
            val callContext = CoreContext(context, node, args)
            if (newKeyword) {
                callContext.callInfo = CallInfo(true, o)
                callContext.thisObject = o // built-in constructors construct their own instance
            } else {
                callContext.thisObject = bindThisForCall(receiver, context, false)
            }
            result = o.call(callContext, args)
            context.updateFrom(callContext)
        }
        // the new instance unless the constructor returned an object
        if (newInstance != null && result !is ObjectLike) result = newInstance
        return result
    }

    /** A fresh instance whose prototype is the constructor's `prototype` (when an object). */
    private fun newInstanceFor(fn: JsFunctionNode): JsObject {
        val instance = JsObject()
        val proto = fn.getMember("prototype")
        if (proto is ObjectLike) instance.prototype = proto
        return instance
    }

    /**
     * `new` applied to a tagged template's result (`new tag\`x\``), which per spec is the member
     * expression; every other operand shape goes through [evalFnCall].
     */
    private fun evalNewExpr(node: Node, context: CoreContext): Any? {
        val exprWrap = node[1]
        val operand = exprWrap.first()
        if (operand.type != NodeType.FN_TAGGED_TEMPLATE_EXPR) return evalFnCall(exprWrap, context, true)
        val callable = evalFnTaggedTemplate(operand, context)
        if (context.isError()) return JsUndefined
        if (callable !is JsCallable || !callable.isConstructable()) {
            throw JsErrorException.typeError("${operand.textIncludingWhitespace} is not a constructor")
        }
        return invokeAsConstructor(callable, arrayOf(), operand, context)
    }

    /** Constructs [callable] as `new` does, from host code with no syntactic site (`Reflect.construct`). */
    fun constructFromHost(callable: JsCallable, args: Array<Any?>, context: CoreContext): Any? {
        if (!callable.isConstructable()) throw JsErrorException.typeError("target is not a constructor")
        return invokeAsConstructor(callable, args, context.node, context)
    }

    /** Host-boundary argument marshalling for external callables: `undefined` -> `null`. */
    fun marshalExternalArgs(args: Array<Any?>) {
        for (i in args.indices) if (args[i] === JsUndefined) args[i] = null
    }

    private fun invokeAsConstructor(callable: JsCallable, args: Array<Any?>, node: Node?, context: CoreContext): Any? {
        if (callable.isExternal()) marshalExternalArgs(args)
        var newInstance: JsObject? = null
        var result: Any?
        if (callable is JsFunctionNode) {
            val callContext = CoreContext(context, node, args, callable.declaredContext, callable.capturedBindings)
            callContext.strict = callable.strict
            callContext.callInfo = CallInfo(true, callable)
            newInstance = newInstanceFor(callable)
            callContext.thisObject = newInstance
            result = callable.bindArgsAndExecute(callContext, context, args)
        } else {
            val callContext = CoreContext(context, node, args)
            callContext.callInfo = CallInfo(true, callable)
            callContext.thisObject = callable
            result = callable.call(callContext, args)
            context.updateFrom(callContext)
        }
        if (newInstance != null && result !is ObjectLike) result = newInstance
        return result
    }

    /**
     * Tagged template: `tag\`a${x}b\`` calls `tag(strings, x)`, `strings` = cooked segments (`undefined`
     * for an invalid escape) with `.raw`. Shape: FN_TAGGED_TEMPLATE_EXPR[callee, LIT_TEMPLATE].
     */
    private fun evalFnTaggedTemplate(node: Node, context: CoreContext): Any? {
        val callableNode = node[0]
        val tpl = node[1]
        // QUIRK Q550 (fixed): §13.3.11.1 order: the tag, then the template object, then the substitutions;
        // the template object is per site and realm (GetTemplateObject, §13.2.8.4: same object on every
        // evaluation), frozen, with a frozen non-enumerable `raw`. Upstream built fresh mutable arrays
        // after evaluating the substitutions.
        val o = PropertyAccess.getCallable(callableNode, context)
        val receiver = context.callReceiver
        if (o === PropertyAccess.SHORT_CIRCUITED) return PropertyAccess.SHORT_CIRCUITED
        if (context.isError()) return JsUndefined
        val templateObject = context.root.engine.intrinsic(tpl) { templateObject(tpl) }
        val substitutions = ArrayList<Any?>()
        for (i in 0 until tpl.size) {
            val child = tpl[i]
            if (!child.isToken && (child.type == NodeType.EXPR_LIST || child.type == NodeType.EXPR)) {
                val value = eval(child, context)
                if (context.isError()) return JsUndefined
                substitutions.add(value)
            }
        }
        if (o !is JsCallable) throw JsErrorException.notAFunction(callableNode)
        val args = arrayOfNulls<Any?>(substitutions.size + 1)
        args[0] = templateObject
        for (i in substitutions.indices) args[i + 1] = substitutions[i]
        if (o.isExternal()) marshalExternalArgs(args)
        val result: Any?
        if (o is JsFunctionNode) {
            val callContext = CoreContext(context, node, args, o.declaredContext, o.capturedBindings)
            callContext.strict = o.strict
            if (!o.arrow) callContext.thisObject = bindThisForCall(receiver, context, o.strict) else bindArrowThis(callContext, o)
            result = o.bindArgsAndExecute(callContext, context, args)
        } else {
            val callContext = CoreContext(context, node, args)
            callContext.thisObject = bindThisForCall(receiver, context, false)
            result = o.call(callContext, args)
            context.updateFrom(callContext)
        }
        return result
    }

    /** Call arguments (with spread) of an FN_CALL_ARGS node; an argument that throws ends the list. */
    /** GetTemplateObject body: cooked strings (undefined for an invalid escape) + frozen `raw`. */
    private fun templateObject(tpl: Node): JsArray {
        val cooked = JsArray()
        val raw = JsArray()
        var cookedSeg: Any? = ""
        var rawSeg = ""
        for (i in 0 until tpl.size) {
            val child = tpl[i]
            if (!child.isToken) continue
            when (child.token.type) {
                TokenType.T_STRING -> {
                    val text = child.token.rawText
                    rawSeg = JsLexer.rawTemplate(text)
                    cookedSeg = JsLexer.cookTemplate(text) ?: JsUndefined
                }
                TokenType.DOLLAR_L_CURLY -> {
                    cooked.list.add(cookedSeg)
                    raw.list.add(rawSeg)
                    cookedSeg = ""
                    rawSeg = ""
                }
                else -> {} // BACKTICK, R_CURLY
            }
        }
        cooked.list.add(cookedSeg)
        raw.list.add(rawSeg)
        raw.setFrozen(true)
        cooked.defineOwn("raw", raw, 0)
        cooked.setFrozen(true)
        return cooked
    }

    private fun evalCallArgs(fnArgsNode: Node?, context: CoreContext): Array<Any?> {
        val argsCount = fnArgsNode?.size ?: 0
        if (argsCount == 0) return EMPTY_ARGS
        val out = ArrayList<Any?>(argsCount)
        for (i in 0 until argsCount) {
            val fnArgNode = fnArgsNode!![i]
            val argNode = fnArgNode[0]
            if (argNode.isToken) { // DOT_DOT_DOT spread
                val arg = eval(fnArgNode[1], context)
                if (context.isError()) break
                val iter = IterUtils.getIterator(arg, context)
                while (iter.hasNext()) out.add(iter.next())
            } else {
                out.add(eval(argNode, context))
            }
            if (context.isError()) break
        }
        return out.toTypedArray()
    }

    //=== functions ====================================================================================================

    /** Instantiates a scope's let/const bindings in their TDZ on entry (re-armed on re-entry). */
    private fun instantiateLexicalScope(node: Node, context: CoreContext) {
        val ls = LexicalScope.of(node)
        if (ls !== LexicalScope.NONE) ls.instantiate(context)
    }

    fun hoistFunctionDeclarations(parent: Node, context: CoreContext) {
        for (i in 0 until parent.size) {
            val child = parent[i]
            if (isFunctionDeclarationStatement(child)) evalFnExpr(child.first(), context)
        }
    }

    /**
     * True if [stmt] is a STATEMENT wrapping a named FN_EXPR (a function declaration). Memoized in
     * [Node.slot] (never a frame slot on a STATEMENT): -1 unknown, 1 yes, 0 no.
     */
    fun isFunctionDeclarationStatement(stmt: Node): Boolean {
        if (stmt.type != NodeType.STATEMENT) return false
        val memo = stmt.slot
        if (memo >= 0) return memo == 1
        val result = computeFunctionDeclarationStatement(stmt)
        stmt.slot = if (result) 1 else 0
        return result
    }

    private fun computeFunctionDeclarationStatement(stmt: Node): Boolean {
        if (stmt.size == 0) return false
        val first = stmt.first()
        if (first.type != NodeType.FN_EXPR || first.size < 2) return false
        val second = first[1]
        return second.isToken && second.token.type == TokenType.IDENT
    }

    /** [stmt] sits in a block or case clause (not a script / function body statement list). */
    private fun isBlockLevel(stmt: Node): Boolean {
        val p = stmt.parent ?: return false
        return when (p.type) {
            NodeType.CASE_BLOCK, NodeType.DEFAULT_BLOCK -> true
            NodeType.BLOCK -> p.parent?.type.let { it != NodeType.FN_EXPR && it != NodeType.FN_ARROW_EXPR }
            else -> false
        }
    }

    private fun evalFnExpr(node: Node, context: CoreContext): Any? {
        // shorthand method (`{ m() {} }`): FN_EXPR[FN_DECL_ARGS, BLOCK]
        if (node.first().type == NodeType.FN_DECL_ARGS) return JsFunctionNode(false, node, fnArgs(node.first()), node.last(), context)
        val nameNode = node[1]
        if (nameNode.isToken && nameNode.token.type == TokenType.IDENT) {
            val name = nameNode.text
            // a declaration (FN_EXPR directly under STATEMENT) binds its name in the enclosing scope; a
            // named expression only in its own scope (QUIRK Q500 fixed, see JsFunctionNode)
            if (node.parent?.type == NodeType.STATEMENT) {
                val fn = JsFunctionNode(false, node, fnArgs(node[2]), node.last(), context)
                fn.name = name
                // QUIRK Q541 (fixed): in strict code a function declared in a block / case clause is
                // block-scoped (§14.2.2, the Annex B.3.3 var hoisting is sloppy only); upstream always
                // bound it at function level
                if (context.strict && isBlockLevel(node.parent!!)) context.declare(name, fn, BindScope.LET, true) else context.put(name, fn)
                return fn
            }
            return JsFunctionNode(false, node, fnArgs(node[2]), node.last(), context, name)
        }
        return JsFunctionNode(false, node, fnArgs(nameNode), node.last(), context)
    }

    private fun evalFnArrowExpr(node: Node, context: CoreContext): Any? {
        val first = node.first()
        // `x => ...` keeps its single parameter as the node's own first child
        val argNodes = if (first.type == NodeType.FN_DECL_ARGS) fnArgs(first) else listOf(node)
        return JsFunctionNode(true, node, argNodes, node.last(), context)
    }

    //=== statements ===================================================================================================

    /** True when every declarator of a C-style for-init let/const binds a simple IDENT with a frame slot. */
    private fun loopVarsAllSlotted(varStmt: Node): Boolean {
        var any = false
        for (declarator in varStmt.findImmediateChildren(NodeType.VAR_DECL)) {
            val binding = declarator.first()
            if (!binding.isToken || binding.token.type != TokenType.IDENT || binding.slot < 0) return false
            any = true
        }
        return any
    }

    private fun evalForStmt(node: Node, context: CoreContext): Any? {
        context.enterScope(ContextScope.LOOP_INIT, node)
        instantiateLexicalScope(node, context)
        val forBody = node.last()
        var forResult: Any? = JsUndefined
        var enteredBodyScope = false
        try {
            if (node[2].token.type == TokenType.SEMI || node[3].token.type == TokenType.SEMI) {
                // C-style: each header part may be absent; an absent test is true (§14.7.4)
                val noInit = node[2].token.type == TokenType.SEMI
                var isLetOrConst = false
                var loopVarScope: BindScope? = null
                var loopVarNames: MutableList<String>? = null
                if (!noInit && node[2].type == NodeType.VAR_STMT) {
                    evalVarStmt(node[2], context)
                    isLetOrConst = node[2].firstToken.type != TokenType.VAR
                    // every loop var a scope-confined frame slot: no closure captures them, so the
                    // per-iteration environment copy is unobservable; run the shared-binding path
                    if (isLetOrConst && context.frame != null && loopVarsAllSlotted(node[2])) isLetOrConst = false
                    if (isLetOrConst) {
                        // BoundNames of the binding targets only (not names in initializers)
                        val names = ArrayList<String>()
                        for (declarator in node[2].findImmediateChildren(NodeType.VAR_DECL)) JsParser.boundNames(declarator, names)
                        loopVarNames = names
                        loopVarScope = if (node[2].firstToken.type == TokenType.LET) BindScope.LET else BindScope.CONST
                    }
                } else if (!noInit) {
                    eval(node[2], context)
                }
                // an abrupt init skips the loop (the test must not run and overwrite the error)
                if (context.isStopped()) return Empty
                val semi1 = if (noInit) 2 else 3
                val forTest = if (node[semi1 + 1].token.type == TokenType.SEMI) null else node[semi1 + 1]
                val semi2 = if (forTest == null) semi1 + 1 else semi1 + 2
                val forAfter = if (node[semi2 + 1].token.type == TokenType.R_PAREN) null else node[semi2 + 1]
                if (isLetOrConst && loopVarNames != null && loopVarNames.isNotEmpty()) {
                    // §14.7.4.3 per-iteration bindings: test and body share one iteration environment;
                    // CreatePerIterationEnvironment copies its end values into a fresh one for the
                    // increment. `carry` threads values across iterations (the LOOP_INIT bindings are never
                    // mutated, so a closure created in the initializer keeps the initial value).
                    val carry = ArrayList<Any?>(loopVarNames.size)
                    for (name in loopVarNames) carry.add(context.get(name))
                    var index = -1
                    while (true) {
                        checkInterrupted(context)
                        index++
                        context.iteration = index
                        context.enterScope(ContextScope.LOOP_BODY, forBody)
                        enteredBodyScope = true
                        for (k in loopVarNames.indices) context.declare(loopVarNames[k], carry[k], loopVarScope, true)
                        val forCondition = if (forTest == null) true else eval(forTest, context)
                        if (context.isStopped() || !Terms.isTruthy(forCondition)) break
                        forResult = loopValue(eval(forBody, context), forResult)
                        if (context.isStopped()) {
                            if (context.isContinuing() && targetsStatement(context, node)) context.reset() else break
                        }
                        val bodyVals = ArrayList<Any?>(loopVarNames.size)
                        for (name in loopVarNames) bodyVals.add(context.get(name))
                        context.exitScope()
                        context.enterScope(ContextScope.LOOP_BODY, forBody)
                        for (k in loopVarNames.indices) context.declare(loopVarNames[k], bodyVals[k], loopVarScope, true)
                        if (forAfter != null) eval(forAfter, context)
                        for (k in loopVarNames.indices) carry[k] = context.get(loopVarNames[k])
                        context.exitScope()
                        enteredBodyScope = false
                        if (context.isStopped()) break // an abrupt increment
                    }
                } else {
                    var index = -1
                    while (true) {
                        checkInterrupted(context)
                        index++
                        context.iteration = index
                        // a pending abrupt completion (from the increment) exits before the test
                        if (context.isStopped()) break
                        if (forTest != null) {
                            val forCondition = eval(forTest, context)
                            if (context.isStopped() || !Terms.isTruthy(forCondition)) break
                        }
                        forResult = loopValue(eval(forBody, context), forResult)
                        if (context.isStopped()) {
                            if (context.isContinuing() && targetsStatement(context, node)) context.reset() else break
                        }
                        if (forAfter != null) eval(forAfter, context)
                    }
                }
            } else { // for-in / for-of
                val isIn = node[3].token.type == TokenType.IN
                val forObject = eval(node[4], context)
                if (context.isStopped()) return Empty
                var bindScope: BindScope?
                var bindings: Node
                if (node[2].type == NodeType.VAR_STMT) {
                    // one declarator, no initializer: unwrap to its binding (IDENT | LIT_ARRAY | LIT_OBJECT)
                    bindings = node[2][1].first()
                    bindScope = when (node[2].firstToken.type) {
                        TokenType.LET -> BindScope.LET
                        TokenType.CONST -> BindScope.CONST
                        else -> BindScope.VAR
                    }
                } else {
                    // no declaration: the LHS is an assignment target (§14.7.5.6): a pattern, a member
                    // expression or an identifier, written via PutValue
                    // QUIRK Q505 (fixed): upstream declared a bare identifier LHS as a var (ignoring const,
                    // creating globals in strict mode)
                    var bare: Node? = node[2]
                    while (bare != null && !bare.isToken && bare.size > 0 &&
                        (bare.type == NodeType.EXPR_LIST || bare.type == NodeType.EXPR || bare.type == NodeType.LIT_EXPR)
                    ) bare = bare.first()
                    bindings = bare ?: node[2]
                    bindScope = null
                }
                val isLetOrConst = bindScope == BindScope.LET || bindScope == BindScope.CONST
                if (isIn) {
                    // key enumeration over the prototype chain (§14.7.5.6); null/undefined iterate zero times
                    var index = -1
                    for (kv in Terms.forInIterable(forObject, context)) {
                        checkInterrupted(context)
                        index++
                        context.iteration = index
                        if (isLetOrConst) {
                            context.enterScope(ContextScope.LOOP_BODY, forBody)
                            enteredBodyScope = true
                        }
                        evalAssign(bindings, context, bindScope, kv.key, true)
                        // an abrupt binding (throwing getter / setter) skips the body
                        if (!context.isStopped()) forResult = loopValue(eval(forBody, context), forResult)
                        if (isLetOrConst && enteredBodyScope) {
                            context.exitScope()
                            enteredBodyScope = false
                        }
                        if (context.isStopped()) {
                            if (context.isContinuing() && targetsStatement(context, node)) context.reset() else break
                        }
                    }
                } else {
                    val iter = IterUtils.getIterator(forObject, context)
                    var index = -1
                    while (iter.hasNext()) {
                        checkInterrupted(context)
                        index++
                        context.iteration = index
                        val varValue = iter.next()
                        if (isLetOrConst) {
                            context.enterScope(ContextScope.LOOP_BODY, forBody)
                            enteredBodyScope = true
                        }
                        try {
                            evalAssign(bindings, context, bindScope, varValue, true)
                            if (!context.isStopped()) forResult = loopValue(eval(forBody, context), forResult)
                        } catch (e: RuntimeException) {
                            // an engine error in the binding or body: IteratorClose, the error wins
                            if (e !is FlowControlSignal) iter.close(context, true)
                            throw e
                        }
                        if (isLetOrConst && enteredBodyScope) {
                            context.exitScope()
                            enteredBodyScope = false
                        }
                        if (context.isStopped()) {
                            if (context.isContinuing() && targetsStatement(context, node)) {
                                context.reset()
                            } else {
                                // break / return / throw with the iterator not exhausted: IteratorClose
                                // (§7.4.6); on a throw `return()`'s own error is discarded
                                iter.close(context, context.isError())
                                break
                            }
                        }
                    }
                }
            }
        } finally {
            if (enteredBodyScope) context.exitScope()
            // the break was consumed by this loop
            if (context.isBreaking() && targetsStatement(context, node)) context.reset()
            context.exitScope()
        }
        return forResult
    }

    private fun evalIfStmt(node: Node, context: CoreContext): Any? {
        val condition = eval(node[2], context)
        // an abrupt test skips both branches
        if (context.isStopped()) return Empty
        return orUndefined(if (Terms.isTruthy(condition)) eval(node[4], context) else if (node.size > 5) eval(node[6], context) else Empty)
    }

    private fun evalInstanceOfExpr(node: Node, context: CoreContext): Any? {
        val lhs = eval(node[0], context)
        if (context.isError()) return JsUndefined
        val rhs = eval(node[2], context)
        if (context.isError()) return JsUndefined
        return instanceofOperator(lhs, rhs, context)
    }

    /**
     * InstanceofOperator (§13.10.2): `@@hasInstance` first, else OrdinaryHasInstance.
     * QUIRK Q548 (fixed): upstream ignored `@@hasInstance`, returned false (no TypeError) for a
     * non-object / non-callable right side or a non-object `prototype`, and compared boxed values by class.
     */
    fun instanceofOperator(v: Any?, target: Any?, context: CoreContext): Any? {
        if (target !is ObjectLike) {
            // raw host callables (not JS objects) keep the legacy class check
            if (target is JsCallable) return Terms.instanceOf(v, target)
            throw JsErrorException.typeError("Right-hand side of 'instanceof' is not an object")
        }
        val h = target.getMember("@@hasInstance", target, context)
        if (context.isError()) return JsUndefined
        if (h != null && h !== JsUndefined) {
            if (h !is JsCallable) throw JsErrorException.typeError("Symbol.hasInstance is not callable")
            val callContext = CoreContext(context, null, arrayOf(v))
            val r = JsFunctionPrototype.invoke(h, callContext, target, arrayOf(v))
            if (callContext.isError()) {
                context.updateFrom(callContext)
                return JsUndefined
            }
            return Terms.isTruthy(r)
        }
        if (target !is JsCallable) throw JsErrorException.typeError("Right-hand side of 'instanceof' is not callable")
        return ordinaryHasInstance(target, v, context)
    }

    /** OrdinaryHasInstance (§7.3.21); `undefined` when a getter threw (pending on [context]). */
    fun ordinaryHasInstance(c: Any?, o: Any?, context: CoreContext): Any? {
        if (c !is JsCallable) return false
        if (c is JsFunctionPrototype.BoundFunction) return instanceofOperator(o, c.target, context)
        if (o !is ObjectLike) return false
        val cl = c as? ObjectLike ?: return Terms.instanceOf(o, c)
        val p = cl.getMember("prototype", cl, context)
        if (context.isError()) return JsUndefined
        if (p !is ObjectLike) throw JsErrorException.typeError("Function has non-object prototype in instanceof check")
        var cur = o.prototype
        while (cur != null) {
            if (cur === p) return true
            cur = cur.prototype
        }
        return false
    }

    private fun evalInExpr(node: Node, context: CoreContext): Any? {
        val lhs = eval(node[0], context)
        if (context.isError()) return JsUndefined
        val rhs = eval(node[2], context)
        if (context.isError()) return JsUndefined
        return Terms.inOperator(lhs, rhs)
    }

    //=== literals =====================================================================================================

    private fun evalLitArray(node: Node, context: CoreContext): Any? {
        val last = node.size - 1
        val array = JsArray()
        val list = array.list
        for (i in 1 until last) {
            val elem = node[i]
            val exprNode = elem[0]
            if (exprNode.token.type == TokenType.DOT_DOT_DOT) { // spread
                val value = eval(elem[1], context)
                if (context.isError()) break
                val iter = IterUtils.getIterator(value, context)
                while (iter.hasNext()) list.add(iter.next())
            } else if (exprNode.token.type == TokenType.COMMA) { // hole
                list.add(JsArray.HOLE)
            } else {
                list.add(eval(exprNode, context))
            }
            // an element that threw ends the literal
            if (context.isError()) break
        }
        return array
    }

    private fun evalLitObject(node: Node, context: CoreContext): Any? {
        val last = node.size - 1
        val result = JsObject()
        for (i in 1 until last) {
            val elem = node[i]
            val keyNode = elem.first()
            val token = keyNode.token.type
            // accessor: OBJECT_ELEM[get|set, key..., FN_EXPR]; a method named get/set has FN_EXPR at 1
            if (token == TokenType.IDENT && isAccessorKeyword(keyNode.text) && elem.size > 2 && accessorFnExprPosition(elem) > 1) {
                evalAccessorElem(elem, keyNode.text, context, result)
                if (context.isError()) break
                continue
            }
            val keyPos = 0
            val computed = token == TokenType.L_BRACKET
            val afterKeyPos = keyPos + if (computed) 3 else 1
            var key: String? = null
            var symKey: JsSymbol? = null
            if (computed) {
                val keyValue = eval(elem[keyPos + 1], context)
                if (context.isError()) break
                symKey = JsSymbol.keyedBy(keyValue)
                // §13.2.5.5 ToPropertyKey
                if (symKey == null) key = Terms.toPropertyKey(keyValue, context)
                if (context.isError()) break
            } else if (token != TokenType.DOT_DOT_DOT) {
                key = literalKey(keyNode.token)
            }
            if (token == TokenType.DOT_DOT_DOT) {
                // {...expr}: CopyDataProperties of the operand's own enumerable properties
                val source = eval(elem[1], context)
                if (context.isError()) break
                Terms.copyDataProperties(result, source, null, context)
            } else if (elem.size > afterKeyPos && elem[afterKeyPos].type == NodeType.FN_EXPR) {
                // shorthand method {foo() {}} / {[k]() {}}
                val fn = evalFnExpr(elem[afterKeyPos], context) as JsFunctionNode
                fn.name = keyFunctionName(key, symKey)
                putLiteralValue(result, key, symKey, fn)
            } else if (!computed && elem.size < 3) { // shorthand {foo}
                result.put(key!!, getIdentifier(key, context))
            } else if (JsParser.isProtoSetter(elem)) {
                // B.3.1 `__proto__: value` sets [[Prototype]], no own property, no function naming
                val value = eval(elem[afterKeyPos + 1], context)
                setLiteralPrototype(result, value, context)
            } else {
                val valueNode = elem[afterKeyPos + 1]
                val value = eval(valueNode, context)
                if (context.isError()) break
                nameAnonymousFunction(valueNode, value, keyFunctionName(key, symKey))
                putLiteralValue(result, key, symKey, value)
            }
            // a key or value that threw ends the literal
            if (context.isError()) break
        }
        return result
    }

    /**
     * The value of identifier [name] (shorthand property `{foo}`).
     * QUIRK Q506 (fixed): upstream read an unresolvable name as `undefined`; it is a ReferenceError.
     */
    private fun getIdentifier(name: String, context: CoreContext): Any? {
        val v = context.getOrNotFound(name)
        if (v === CoreContext.NOT_FOUND) throw JsErrorException.referenceError("$name is not defined")
        return v
    }

    /** A computed key that evaluated to a minted symbol stores by identity; anything else by string key. */
    private fun putLiteralValue(result: JsObject, key: String?, symKey: JsSymbol?, value: Any?) {
        if (symKey != null) result.defineOwnSymbol(symKey, value, Attrs.DEFAULT) else result.put(key!!, value)
    }

    /** B.3.1: only an object or null takes effect; any other value is ignored. */
    private fun setLiteralPrototype(result: JsObject, value: Any?, context: CoreContext) {
        if (context.isError()) return
        if (value == null) result.prototype = null else if (value is ObjectLike) result.prototype = value
    }

    private fun isAccessorKeyword(text: String): Boolean = text == "get" || text == "set"

    /** Invokes an accessor getter with `this` bound to [thisObj]. */
    fun invokeGetter(getter: JsCallable, thisObj: Any?, context: CoreContext): Any? {
        val saved = context.thisObject
        context.thisObject = thisObj
        try {
            return getter.call(context, EMPTY_ARGS)
        } finally {
            context.thisObject = saved
        }
    }

    /** Invokes an accessor setter with `this` bound to [thisObj]. */
    fun invokeSetter(setter: JsCallable, thisObj: Any?, value: Any?, context: CoreContext) {
        val saved = context.thisObject
        context.thisObject = thisObj
        try {
            setter.call(context, arrayOf(value))
        } finally {
            context.thisObject = saved
        }
    }

    /** Index of the FN_EXPR child (accessor / method body) of an OBJECT_ELEM, -1 if absent. */
    private fun accessorFnExprPosition(elem: Node): Int {
        for (j in elem.size - 1 downTo 0) if (elem[j].type == NodeType.FN_EXPR) return j
        return -1
    }

    private fun evalAccessorElem(elem: Node, kind: String, context: CoreContext, target: JsObject) {
        val fnPos = accessorFnExprPosition(elem)
        // key at 1 (IDENT / STRING / NUMBER) or [L_BRACKET, EXPR, R_BRACKET] from 1
        val keyChild = elem[1]
        val key: String
        var symKey: JsSymbol? = null
        if (keyChild.isToken && keyChild.token.type == TokenType.L_BRACKET) {
            val keyValue = eval(elem[2], context)
            if (context.isError()) return
            symKey = JsSymbol.keyedBy(keyValue)
            key = symKey?.toString() ?: Terms.toPropertyKey(keyValue, context)
            if (context.isError()) return
        } else {
            key = literalKey(keyChild.token)
        }
        val fn = evalFnExpr(elem[fnPos], context) as JsFunctionNode
        fn.name = "$kind ${keyFunctionName(key, symKey)}"
        // merge with an existing accessor at this key: {get a(){}, set a(v){}} share one slot
        val existing = if (symKey != null) target.ownSymbolSlot(symKey) else target.getOwnSlot(key)
        var getter = (existing as? AccessorSlot)?.getter
        var setter = (existing as? AccessorSlot)?.setter
        if (kind == "get") getter = fn else setter = fn
        val attrs = Attrs.ENUMERABLE or Attrs.CONFIGURABLE
        if (symKey != null) target.defineOwnSymbolAccessor(symKey, getter, setter, attrs) else target.defineOwnAccessor(key, getter, setter, attrs)
    }

    private fun evalLitTemplate(node: Node, context: CoreContext): String {
        val sb = StringBuilder()
        for (i in 0 until node.size) {
            val child = node[i]
            if (child.isToken) {
                // untagged: the parser rejected invalid escapes
                if (child.token.type == TokenType.T_STRING) sb.append(JsLexer.cookTemplate(child.token.rawText) ?: "")
            } else if (child.type == NodeType.EXPR_LIST || child.type == NodeType.EXPR) {
                val value = eval(child, context)
                if (context.isError()) return sb.toString()
                sb.append(Terms.toStringCoerce(value, context))
                if (context.isError()) return sb.toString()
            }
        }
        return sb.toString()
    }

    private fun evalLitExpr(litNode: Node, context: CoreContext): Any? {
        val node = litNode.first()
        // string literals come decoded (QUIRK Q234 fixed in Terms.literalValue)
        if (node.isToken) return Terms.literalValue(node.token)
        return when (node.type) {
            NodeType.LIT_ARRAY -> evalLitArray(node, context)
            NodeType.LIT_OBJECT -> evalLitObject(node, context)
            NodeType.LIT_TEMPLATE -> evalLitTemplate(node, context)
            NodeType.LIT_REGEX -> RegExpOps.literal(node.text)
            else -> throw IllegalStateException("unexpected lit expr: $node")
        }
    }

    //=== operators ====================================================================================================

    private fun evalLogicBitExpr(node: Node, context: CoreContext): Any? {
        val l = lhsOperand(node, context)
        val r = rhsOperand(node, context)
        if (context.isError()) return JsUndefined
        return when (node[1].token.type) {
            TokenType.AMP -> Terms.bitAnd(l, r, context)
            TokenType.PIPE -> Terms.bitOr(l, r, context)
            TokenType.CARET -> Terms.bitXor(l, r, context)
            TokenType.GT_GT -> Terms.bitShiftRight(l, r, context)
            TokenType.LT_LT -> Terms.bitShiftLeft(l, r, context)
            TokenType.GT_GT_GT -> Terms.bitShiftRightUnsigned(l, r, context)
            else -> throw IllegalStateException("unexpected operator: ${node[1]}")
        }
    }

    private fun evalLogicExpr(node: Node, context: CoreContext): Any? {
        val lhs = eval(node[0], context)
        if (context.isStopped()) return false
        val rhs = eval(node[2], context)
        if (context.isStopped()) return false
        // §13.10: `x > y` is IsLessThan(y, x, false), `x <= y` its negation
        return when (node[1].token.type) {
            TokenType.EQ_EQ -> Terms.looseEq(lhs, rhs, context)
            TokenType.EQ_EQ_EQ -> Terms.strictEq(lhs, rhs)
            TokenType.NOT_EQ -> !Terms.looseEq(lhs, rhs, context)
            TokenType.NOT_EQ_EQ -> !Terms.strictEq(lhs, rhs)
            TokenType.LT -> Terms.isLessThan(lhs, rhs, true, context) == 1
            TokenType.GT -> Terms.isLessThan(rhs, lhs, false, context) == 1
            TokenType.LT_EQ -> Terms.isLessThan(rhs, lhs, false, context) == 0
            TokenType.GT_EQ -> Terms.isLessThan(lhs, rhs, true, context) == 0
            else -> throw IllegalStateException("unexpected operator: ${node[1]}")
        }
    }

    private fun evalLogicAndExpr(node: Node, context: CoreContext): Any? {
        val lhsValue = eval(node[0], context)
        if (context.isStopped()) return null
        val lhs = Terms.isTruthy(lhsValue)
        return if (node[1].token.type == TokenType.AMP_AMP) {
            if (lhs) eval(node[2], context) else lhsValue
        } else { // PIPE_PIPE
            if (lhs) lhsValue else eval(node[2], context)
        }
    }

    private fun evalLogicNullishExpr(node: Node, context: CoreContext): Any? {
        val lhsValue = eval(node[0], context)
        if (context.isStopped()) return null
        return if (lhsValue == null || lhsValue === JsUndefined) eval(node[2], context) else lhsValue
    }

    private fun evalLogicTernExpr(node: Node, context: CoreContext): Any? {
        val testValue = eval(node[0], context)
        if (context.isStopped()) return null
        return if (Terms.isTruthy(testValue)) eval(node[2], context) else eval(node[4], context)
    }

    private fun evalMathAddExpr(node: Node, context: CoreContext): Any? {
        val l = lhsOperand(node, context)
        val r = rhsOperand(node, context)
        if (context.isError()) return JsUndefined
        return when (node[1].token.type) {
            TokenType.PLUS -> Terms.add(l, r, context)
            TokenType.MINUS -> Terms.min(l, r, context)
            else -> throw IllegalStateException("unexpected operator: ${node[1]}")
        }
    }

    private fun evalMathMulExpr(node: Node, context: CoreContext): Any? {
        val l = lhsOperand(node, context)
        val r = rhsOperand(node, context)
        if (context.isError()) return JsUndefined
        return when (node[1].token.type) {
            TokenType.STAR -> Terms.mul(l, r, context)
            TokenType.SLASH -> Terms.div(l, r, context)
            TokenType.PERCENT -> Terms.mod(l, r, context)
            else -> throw IllegalStateException("unexpected operator: ${node[1]}")
        }
    }

    private fun evalMathExpExpr(node: Node, context: CoreContext): Any? {
        val l = lhsOperand(node, context)
        val r = rhsOperand(node, context)
        if (context.isError()) return JsUndefined
        return Terms.exp(l, r, context)
    }

    private fun evalMathPreExpr(node: Node, context: CoreContext): Any? {
        val exprNode = node[1].first()
        return when (node.first().token.type) {
            TokenType.PLUS_PLUS -> PropertyAccess.preIncDec(exprNode, context, true)
            TokenType.MINUS_MINUS -> PropertyAccess.preIncDec(exprNode, context, false)
            TokenType.MINUS -> {
                val v = eval(exprNode, context)
                if (context.isError()) JsUndefined else Terms.mul(v, -1, context)
            }
            TokenType.PLUS -> {
                val v = eval(exprNode, context)
                // ToNumber goes through ToPrimitive(number): {valueOf: () => 7} is 7
                if (context.isError()) JsUndefined else Terms.toNumberCoerce(v, context)
            }
            else -> throw IllegalStateException("unexpected operator: ${node.first()}")
        }
    }

    private fun evalTypeofExpr(node: Node, context: CoreContext): Any? {
        // §13.5.3: only an UNRESOLVABLE reference reads as "undefined"; a binding in its TDZ throws, and
        // every other error propagates
        // QUIRK Q501 (fixed): upstream swallowed any error of the operand (`typeof a.b.c` with `a`
        // undefined was "undefined")
        val ref = unwrapReference(node[1])
        if (ref != null && ref.slot < 0 && !context.hasKey(ref.text)) return "undefined"
        val value = eval(node[1], context)
        if (context.isError()) return JsUndefined
        return Terms.typeOf(value)
    }

    /** The identifier REF_EXPR [n] denotes through EXPR / single-element EXPR_LIST / parentheses, else `null`. */
    private fun unwrapReference(n: Node): Node? {
        var cur = n
        while (true) {
            cur = when {
                (cur.type == NodeType.EXPR || cur.type == NodeType.EXPR_LIST) && cur.size == 1 -> cur.first()
                cur.type == NodeType.PAREN_EXPR && cur.size == 3 -> cur[1]
                else -> break
            }
        }
        if (cur.type != NodeType.REF_EXPR || cur.size != 1) return null
        val first = cur.first()
        return if (first.isToken && first.token.type == TokenType.IDENT) cur else null
    }

    private fun evalUnaryExpr(node: Node, context: CoreContext): Any? {
        val unaryValue = eval(node[1], context)
        if (context.isError()) return JsUndefined
        return when (node.first().token.type) {
            TokenType.NOT -> !Terms.isTruthy(unaryValue)
            TokenType.TILDE -> Terms.bitNot(unaryValue, context)
            TokenType.VOID -> JsUndefined // evaluated for side effects
            else -> throw IllegalStateException("unexpected operator: ${node.first()}")
        }
    }

    //=== program, statements, errors ==================================================================================

    /**
     * [hostCompletion]: karate host convention for `JsEngine.eval` results: a `var` statement completes with
     * its last initializer value and a script of only function declarations with its last function. Off
     * for the JS `eval` function (spec completion values, §16.1.6).
     */
    fun evalProgram(node: Node, context: CoreContext, hostCompletion: Boolean = true): Any? {
        // resolved before hoisting: functions created here capture the strictness via their declaring context
        if (!context.strict && hasUseStrictDirective(node)) context.strict = true
        // program-scope slot frame: let/const confined to nested blocks / for-inits at top level
        if (SlotTable.enabled && context.frame == null) {
            val table = SlotTable.forProgram(node)
            if (table != null) {
                context.frameTable = table
                context.frame = table.newFrame()
            }
        }
        // GlobalDeclarationInstantiation (§16.1.7): top-level let/const in their TDZ, vars bound to
        // undefined (a name already bound, e.g. by an earlier eval, is left alone), then functions
        val lexical = LexicalScope.compute(node)
        if (lexical !== LexicalScope.NONE) lexical.instantiateGlobal(context)
        // QUIRK Q241 (fixed): upstream declared a var only when its statement ran
        for (name in LexicalScope.varNames(node)) {
            if (context.resolve(name) == null && context.globalObjectSlot(name) == null) context.put(name, JsUndefined)
        }
        hoistFunctionDeclarations(node, context)
        if (hostCompletion && context.bindings === context.root.engine.bindings) {
            // QUIRK Q536 (fixed): script-level var / function bindings are non-configurable global object
            // properties (§9.1.1.4.17-18, `delete x` is false); eval code's stay configurable
            for (name in LexicalScope.varNames(node)) makeGlobalBindingPermanent(name, context)
            for (i in 0 until node.size) {
                if (isFunctionDeclarationStatement(node[i])) makeGlobalBindingPermanent(node[i].first()[1].text, context)
            }
        }
        // a FunctionDeclaration completes empty; karate convention: a script of only declarations
        // evaluates to its last function
        var progResult: Any? = Empty
        var anyNonDecl = false
        var lastFnDecl: Any? = JsUndefined
        for (i in 0 until node.size) {
            val child = node[i]
            if (child.isEof) break
            if (isFunctionDeclarationStatement(child)) {
                lastFnDecl = context.get(child.first()[1].text)
                continue
            }
            progResult = loopValue(if (child.type == NodeType.STATEMENT) evalStatement(child, context, hostCompletion) else eval(child, context), progResult)
            anyNonDecl = true
            if (context.isError()) throw errorAsException(context, child)
        }
        return if (anyNonDecl || !hostCompletion) orUndefined(progResult) else lastFnDecl
    }

    /**
     * Converts a context left in JS-error state into the host-facing [EngineException] (structured
     * `jsErrorName` + `jsMessage`): at the program's statement boundary and at the host-call boundary.
     */
    fun errorAsException(context: CoreContext, node: Node): EngineException {
        val errorThrown = context.errorThrown
        var errorMessage: String? = null
        var errorName: String? = null
        if (errorThrown is JsObject) {
            val message = errorThrown.getMember("message")
            if (message is String) errorMessage = message
            val name = errorThrown.getMember("name")
            if (name is String && name.isNotEmpty()) {
                errorName = name
            } else {
                // user error classes often omit .name on the prototype: fall back to constructor.name
                val ctor = errorThrown.getMember("constructor")
                val ctorName = (ctor as? JsFunction)?.getMember("name")
                if (ctorName is String && ctorName.isNotEmpty()) errorName = ctorName
            }
        }
        // the unframed JS-side message (`e.message`), or the thrown value's string form (`throw 42`, `throw null`)
        val jsMessage = errorMessage ?: describeThrown(errorThrown)
        var rawMessage = jsMessage
        if (errorName != null && !rawMessage.startsWith("$errorName:")) rawMessage = "$errorName: $rawMessage"
        val authored = context.errorAuthored
        return EngineException.at(
            node.toStringError(rawMessage), null, errorName, jsMessage, node.firstToken,
            authored, if (authored) errorThrown else null, if (authored) context.errorAuthoredLine else 0,
            if (authored) context.errorAuthoredColumn else 0,
        ).also { it.jsValue = JsThrown(errorThrown) }
    }

    /** Host-safe string of a thrown non-Error value (never runs user code, never recurses into cycles). */
    private fun describeThrown(v: Any?): String = when (v) {
        is JsFunction, is JsSymbol -> v.toString()
        else -> Terms.toStringCoerce(v, null)
    }

    private fun evalRefExpr(node: Node, context: CoreContext): Any? {
        if (node.first().type == NodeType.FN_ARROW_EXPR) return evalFnArrowExpr(node.first(), context)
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
        return evalRefExprByName(node, context)
    }

    private fun evalRefExprByName(node: Node, context: CoreContext): Any? {
        val varName = node.text
        if (varName == "this") return context.thisObject
        if (context.callArgs != null && varName == "arguments") {
            context.argumentsForRead()?.let { return it }
            // arrow frame with no enclosing function: ordinary resolution
        }
        val s = context.resolve(varName)
        if (s == null) {
            val gs = context.globalObjectSlot(varName) ?: throw JsErrorException.referenceError("$varName is not defined")
            return gs.read(context.root.thisObject, context)
        }
        return context.readSlot(s, varName)
    }

    private fun evalReturnStmt(node: Node, context: CoreContext): Any? {
        if (node.size > 1 && !(node[1].isToken)) {
            val value = eval(node[1], context)
            // `return f()` where f threw: the throw is already on this context; keep it
            if (context.isError()) return value
            return context.stopAndReturn(value)
        }
        // a valueless return completes with undefined, not null
        return context.stopAndReturn(JsUndefined)
    }

    private fun makeGlobalBindingPermanent(name: String, context: CoreContext) {
        val s = context.root.engine.bindings.getSlot(name) ?: return
        if (s.scope != null || s.attrsExplicit || s.hidden || s.tombstoned) return
        s.attrs = Attrs.WRITABLE or Attrs.ENUMERABLE
        s.attrsExplicit = true
    }

    private fun evalStatement(stmt: Node, context: CoreContext, declValue: Boolean = false): Any? {
        val node = stmt.first()
        if (node.isToken && node.token.type == TokenType.SEMI) return Empty // empty statement
        try {
            val v = eval(node, context)
            // declarations complete empty (§14.3.1.2, §15.2.6)
            return if ((node.type == NodeType.VAR_STMT && !declValue) || isFunctionDeclarationStatement(stmt)) Empty else v
        } catch (e: Exception) {
            // budget exhaustion: located at the innermost statement running when it ran out (J.019)
            if (e is JsBudgetExceededException && e.line == 0) {
                val t = node.firstToken
                if (t !== Token.EMPTY) throw JsBudgetExceededException(e.message ?: "budget exceeded", t.source.name, t.line + 1, t.col + 1)
            }
            // already host-facing (avoid duplicate wrapping), or host flow control: as is
            if (e is JsException || e is FlowControlSignal || e is ParserException) throw e
            val first = node.firstToken
            // engine-origin JS errors keep their identity across the host boundary
            val jex = findJsErrorException(e)
            val jsErrorName = jex?.errorName
            val jsMessage = jex?.jsMessage
            val body = e.message?.takeIf { it.isNotEmpty() } ?: (e::class.simpleName ?: "error")
            val sb = StringBuilder()
            sb.append("js failed:\n==========\n")
            if (first.source.name != DEFAULT_SOURCE_NAME) sb.append("  File: ").append(first.source.name).append('\n')
            sb.append("  Line: ").append(first.line + 1).append(", Col: ").append(first.col + 1).append('\n')
            sb.append("  Code: ").append(first.lineText.trim()).append('\n')
            sb.append("  Error: ").append(body).append('\n')
            sb.append("==========")
            throw EngineException.at(sb.toString(), e, jsErrorName, jsMessage, first)
        }
    }

    private const val DEFAULT_SOURCE_NAME = "<eval>"

    private fun evalSwitchStmt(node: Node, context: CoreContext): Any? {
        val switchValue = eval(node[2], context)
        // an abrupt discriminant skips the body
        if (context.isStopped()) return Empty
        // §14.12.9: cases tested in source order; `default` (anywhere) entered only if none matched
        val clauses = ArrayList<Node>()
        var defaultAt = -1
        for (i in 0 until node.size) {
            val child = node[i]
            if (child.isToken) continue
            if (child.type == NodeType.DEFAULT_BLOCK) {
                defaultAt = clauses.size
                clauses.add(child)
            } else if (child.type == NodeType.CASE_BLOCK) {
                clauses.add(child)
            }
        }
        // §14.12.11: the whole CaseBlock (case expressions included) runs in one declarative environment
        context.enterScope(ContextScope.BLOCK, node)
        instantiateLexicalScope(node, context)
        var result: Any? = JsUndefined
        try {
            for (clause in clauses) hoistFunctionDeclarations(clause, context)
            var enterAt = -1
            for (i in clauses.indices) {
                if (i == defaultAt) continue
                val caseNode = clauses[i]
                val caseValue = eval(caseNode[1], context)
                if (context.isStopped()) return Empty
                // CaseClauseIsSelected: IsStrictlyEqual (NaN matches nothing)
                if (Terms.strictEq(switchValue, caseValue)) {
                    enterAt = i
                    break
                }
            }
            if (enterAt < 0) enterAt = defaultAt
            if (enterAt < 0) return result
            for (i in enterAt until clauses.size) {
                val clause = clauses[i]
                // CASE_BLOCK: [CASE, expr, COLON, stmt...]; DEFAULT_BLOCK: [DEFAULT, COLON, stmt...]
                for (j in (if (clause.type == NodeType.CASE_BLOCK) 3 else 2) until clause.size) {
                    val stmt = clause[j]
                    if (isFunctionDeclarationStatement(stmt)) continue // hoisted above
                    result = loopValue(eval(stmt, context), result)
                    if (context.isStopped()) return result
                }
            }
            return result
        } finally {
            context.exitScope()
            // the break was consumed by this switch
            if (context.isBreaking() && targetsStatement(context, node)) context.reset()
        }
    }

    private fun evalThrowStmt(node: Node, context: CoreContext): Any? {
        val result = eval(node[1], context)
        // `throw makeError()` where building the error threw: that inner throw is the real one
        if (context.isError()) return result
        return context.stopAndThrowAuthored(result, node.firstToken.line + 1, node.firstToken.col + 1)
    }

    /** The [JsErrorException] on [t]'s cause chain, or `null`. */
    private fun findJsErrorException(t: Throwable): JsErrorException? {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is JsErrorException) return cur
            val next = cur.cause
            if (next == null || next === cur) return null
            cur = next
        }
        return null
    }

    /**
     * The JS value a `catch` clause sees for an engine-raised error: the [JsErrorException] payload on the
     * cause chain, else the throwable wrapped as an `Error`.
     */
    fun buildCaughtError(e: Throwable): Any? {
        // a JS throw that crossed a host boundary (indirect eval, a host-called function): the value itself
        (e as? EngineException)?.jsValue?.let { return it.value }
        findJsErrorException(e)?.let { return it.payload }
        var cause = e
        while (cause is EngineException && cause.cause != null) cause = cause.cause!!
        return JsErrorException.wrap(cause).payload
    }

    private fun evalTryStmt(node: Node, context: CoreContext): Any? {
        var tryValue: Any?
        try {
            tryValue = eval(node[1], context)
        } catch (e: RuntimeException) {
            // host flow control is never JS-catchable, nor a budget exhaustion
            if (e is FlowControlSignal || e is JsBudgetExceededException) throw e
            context.stopAndThrow(buildCaughtError(e))
            tryValue = null
        }
        var finallyBlock: Node? = null
        // a host exception that escaped the catch block: rethrown as is once the finally has run
        var pending: RuntimeException? = null
        if (node[2].token.type == TokenType.CATCH) {
            // the CatchParameter is optional: the catch block sits at one of two offsets
            val hasParam = node[3].token.type == TokenType.L_PAREN
            val catchBlockAt = if (hasParam) 6 else 3
            if (node.size > catchBlockAt + 1) finallyBlock = node[catchBlockAt + 2]
            if (context.isError()) {
                val errorThrown = context.errorThrown
                context.reset()
                context.enterScope(ContextScope.CATCH, node)
                try {
                    if (hasParam) {
                        // QUIRK Q504 (fixed): upstream declared the catch parameter var-style, hoisted to the
                        // function level: it outlived the catch block (`try {throw 1} catch (e) {} typeof e`
                        // was "number"). It is a binding of the catch scope (§14.15.3).
                        val param = node[4]
                        if (param.type == NodeType.LIT_ARRAY || param.type == NodeType.LIT_OBJECT) {
                            destructurePattern(param, context, BindScope.LET, errorThrown, true)
                        } else {
                            context.declare(param.text, errorThrown, BindScope.LET, true)
                        }
                    }
                    if (!context.isError()) {
                        try {
                            tryValue = eval(node[catchBlockAt], context)
                        } catch (e: RuntimeException) {
                            if (finallyBlock == null || e is FlowControlSignal || e is JsBudgetExceededException) throw e
                            pending = e
                            tryValue = null
                        }
                    }
                    if (context.isError()) tryValue = null // the catch threw
                } finally {
                    context.exitScope()
                }
            }
        } else if (node[2].token.type == TokenType.FINALLY) {
            finallyBlock = node[3]
        }
        if (finallyBlock != null) {
            // save the WHOLE completion of try/catch and clear it: the finally runs against a clean context
            // (a block stops at its first statement on a stopped context)
            val savedExit = context.exitType
            val savedLabel = context.exitLabel
            val savedReturn = context.returnValue
            val savedError = context.errorThrown
            val savedAuthored = context.errorAuthored
            val savedAuthoredLine = context.errorAuthoredLine
            val savedAuthoredColumn = context.errorAuthoredColumn
            if (savedExit != null) context.reset()
            context.enterScope(ContextScope.BLOCK, node)
            val finallyValue = try {
                eval(finallyBlock, context)
            } finally {
                context.exitScope()
            }
            // an abrupt finally REPLACES the try/catch completion; a normal one restores it
            if (context.exitType == null) {
                if (pending != null) throw pending
                if (savedExit != null) {
                    context.restoreCompletion(savedExit, savedLabel, savedReturn, savedError, savedAuthored, savedAuthoredLine, savedAuthoredColumn)
                }
            } else {
                tryValue = finallyValue
            }
        }
        return orUndefined(tryValue)
    }

    private fun evalVarStmt(node: Node, context: CoreContext): Any? {
        val bindScope = when (node.firstToken.type) {
            TokenType.CONST -> BindScope.CONST
            TokenType.LET -> BindScope.LET
            else -> BindScope.VAR
        }
        var lastValue: Any? = JsUndefined
        for (i in 0 until node.size) {
            val child = node[i]
            if (child.type != NodeType.VAR_DECL) continue
            val binding = child.first()
            val value: Any?
            val initialized: Boolean
            if (child.size > 2) { // binding, EQ, expr
                value = eval(child[2], context)
                if (context.isError()) return value // an abrupt initializer skips the binding
                initialized = true
                if (binding.isToken) nameAnonymousFunction(child[2], value, binding.text)
            } else {
                // §14.3.1.2: `let x;` initializes to undefined; `var x;` leaves the (hoisted) binding as is
                if (bindScope == BindScope.VAR) continue
                value = JsUndefined
                initialized = bindScope != BindScope.CONST
            }
            evalAssign(binding, context, bindScope, value, initialized)
            if (context.isError()) return value
            lastValue = value
        }
        return lastValue
    }

    private fun evalWhileStmt(node: Node, context: CoreContext): Any? {
        context.enterScope(ContextScope.LOOP_INIT, node)
        val whileBody = node.last()
        val whileExpr = node[2]
        var whileResult: Any? = JsUndefined
        try {
            while (true) {
                checkInterrupted(context)
                val whileCondition = eval(whileExpr, context)
                // an abrupt test skips the body
                if (context.isStopped() || !Terms.isTruthy(whileCondition)) break
                whileResult = loopValue(eval(whileBody, context), whileResult)
                if (context.isStopped()) {
                    if (context.isContinuing() && targetsStatement(context, node)) context.reset() else break
                }
            }
        } finally {
            if (context.isBreaking() && targetsStatement(context, node)) context.reset()
            context.exitScope()
        }
        return whileResult
    }

    private fun evalDoWhileStmt(node: Node, context: CoreContext): Any? {
        context.enterScope(ContextScope.LOOP_INIT, node)
        val doBody = node[1]
        val doExpr = node[4]
        var doResult: Any? = JsUndefined
        try {
            while (true) {
                checkInterrupted(context)
                doResult = loopValue(eval(doBody, context), doResult)
                if (context.isStopped()) {
                    if (context.isContinuing() && targetsStatement(context, node)) context.reset() else break
                }
                val doCondition = eval(doExpr, context)
                if (context.isStopped() || !Terms.isTruthy(doCondition)) break
            }
        } finally {
            if (context.isBreaking() && targetsStatement(context, node)) context.reset()
            context.exitScope()
        }
        return doResult
    }

    /** Evaluates [node] in [context]; an abrupt completion is left on the context (see `isStopped`). */
    fun eval(node: Node, context: CoreContext): Any? = when (node.type) {
        NodeType.ASSIGN_EXPR -> evalAssignExpr(node, context)
        NodeType.BLOCK -> evalBlock(node, context)
        NodeType.BREAK_STMT -> evalBreakStmt(node, context)
        NodeType.CONTINUE_STMT -> evalContinueStmt(node, context)
        NodeType.LABELLED_STMT -> evalLabelledStmt(node, context)
        NodeType.DELETE_EXPR -> evalDeleteExpr(node, context)
        NodeType.EXPR -> eval(node.first(), context)
        NodeType.EXPR_LIST -> evalExprList(node, context)
        NodeType.LIT_EXPR -> evalLitExpr(node, context)
        NodeType.FN_EXPR -> evalFnExpr(node, context)
        NodeType.FN_ARROW_EXPR -> evalFnArrowExpr(node, context)
        NodeType.FN_CALL_EXPR -> chainStepResult(evalFnCall(node, context, false), node)
        NodeType.FN_TAGGED_TEMPLATE_EXPR -> chainStepResult(evalFnTaggedTemplate(node, context), node)
        NodeType.FOR_STMT -> evalForStmt(node, context)
        NodeType.IF_STMT -> evalIfStmt(node, context)
        NodeType.INSTANCEOF_EXPR -> evalInstanceOfExpr(node, context)
        NodeType.IN_EXPR -> evalInExpr(node, context)
        NodeType.LOGIC_EXPR -> evalLogicExpr(node, context)
        NodeType.LOGIC_AND_EXPR -> evalLogicAndExpr(node, context)
        NodeType.LOGIC_NULLISH_EXPR -> evalLogicNullishExpr(node, context)
        NodeType.LOGIC_BIT_EXPR -> evalLogicBitExpr(node, context)
        NodeType.LOGIC_TERN_EXPR -> evalLogicTernExpr(node, context)
        NodeType.MATH_ADD_EXPR -> evalMathAddExpr(node, context)
        NodeType.MATH_EXP_EXPR -> evalMathExpExpr(node, context)
        NodeType.MATH_MUL_EXPR -> evalMathMulExpr(node, context)
        NodeType.MATH_POST_EXPR -> PropertyAccess.postIncDec(node[0], context, node[1].token.type == TokenType.PLUS_PLUS)
        NodeType.MATH_PRE_EXPR -> evalMathPreExpr(node, context)
        NodeType.NEW_EXPR -> evalNewExpr(node, context)
        NodeType.PAREN_EXPR -> eval(node[1], context)
        NodeType.PROGRAM -> evalProgram(node, context)
        NodeType.REF_EXPR -> evalRefExpr(node, context)
        NodeType.REF_BRACKET_EXPR -> chainStepResult(PropertyAccess.get(node, context), node)
        NodeType.REF_DOT_EXPR -> {
            // `a?.(args)` parses as REF_DOT_EXPR[base, FN_CALL_EXPR[?., (, args, )]]: a call
            val second = if (node.size > 1) node[1] else null
            val result = if (second != null && second.type == NodeType.FN_CALL_EXPR) evalOptionalCall(node, context) else PropertyAccess.get(node, context)
            chainStepResult(result, node)
        }
        NodeType.RETURN_STMT -> evalReturnStmt(node, context)
        NodeType.STATEMENT -> evalStatement(node, context)
        NodeType.SWITCH_STMT -> evalSwitchStmt(node, context)
        NodeType.THROW_STMT -> evalThrowStmt(node, context)
        NodeType.TRY_STMT -> evalTryStmt(node, context)
        NodeType.TYPEOF_EXPR -> evalTypeofExpr(node, context)
        NodeType.UNARY_EXPR -> evalUnaryExpr(node, context)
        NodeType.VAR_STMT -> evalVarStmt(node, context)
        NodeType.WHILE_STMT -> evalWhileStmt(node, context)
        NodeType.DO_WHILE_STMT -> evalDoWhileStmt(node, context)
        else -> throw IllegalStateException(node.toStringError("eval - unexpected node"))
    }
}
