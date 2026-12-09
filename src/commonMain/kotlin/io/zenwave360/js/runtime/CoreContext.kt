// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.Node

/**
 * Execution context. Two outward links (ES §9.4):
 * - [outer]: lexical environment chain (the function's definition site for function contexts);
 *   threaded by every name lookup ([resolve]);
 * - [parent]: dynamic call / control chain (the caller); used by [parentContext] and by [updateFrom]
 *   for return / break / throw propagation.
 *
 * For non-function child contexts `outer == null` and lookups walk [parent]; for function-call
 * contexts `outer` is the function's declaring context.
 *
 * Block / loop / catch sub-scopes run on the same context ([enterScope] / [exitScope]): bindings are
 * pushed at the current level and popped with it. A function context may carry a slot [frame]
 * ([SlotTable]); frame locals never enter [bindings] and [resolve] never sees them.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/CoreContext.java. Dropped: debugger hooks and
 * bind events (D38: `event`, `getLocalVariables`, `evalWithLocals`, listener calls, so `update` /
 * `updateSlot` take no node), class-only state
 * (`activeFunction` for `super`, `privateEnv`).
 */
internal class CoreContext private constructor(
    val root: ContextRoot,
    val parent: CoreContext?,
    override val depth: Int,
    override val node: Node?,
    override val scope: ContextScope,
    var bindings: BindingsStore?,
    /** Non-null for function-call contexts. */
    override val callArgs: Array<Any?>?,
    val outer: CoreContext?,
    /** Bindings captured at closure creation (frozen shape, shared cells). */
    val capturedBindings: BindingsStore?,
) : Context {

    override var thisObject: Any? = Terms.UNDEFINED
    override var callInfo: CallInfo? = null

    /** Strict-mode code: set per function call / script; block sub-scopes share the context. */
    var strict: Boolean = false

    /** Arrow-function call frame: no own `arguments` (§10.2.1.3). */
    var arrowFrame: Boolean = false

    /** Lazily created `arguments` object (one per call frame: stable identity). */
    private var argumentsObj: JsObject? = null

    /** The user function running in this call context (`arguments.callee`, parameter mapping). */
    var callee: JsFunctionNode? = null

    var currentLevel: Int = 0
    var scopeStack: ArrayList<ScopeEntry>? = null
        private set

    /**
     * Receiver (`this`) of the callable most recently resolved by `PropertyAccess.getCallable`; read it
     * immediately after that returns.
     */
    var callReceiver: Any? = null

    /** Slot frame (function contexts only): dense storage of the locals [frameTable] proved safe. */
    var frame: Array<Any?>? = null
    var frameTable: SlotTable? = null

    override var iteration: Int = -1

    /** Script-level (or detached) context: `this` from [parent], else from [root]. */
    constructor(root: ContextRoot, parent: CoreContext?, depth: Int, node: Node?, scope: ContextScope, bindings: BindingsStore?) :
        this(root, parent, depth, node, scope, bindings, null, null, null) {
        if (parent != null) {
            thisObject = parent.thisObject
            strict = parent.strict
        } else {
            thisObject = root.thisObject
        }
    }

    /** Function-call context ([outer] / [captured] `null` for built-in calls: no closure). */
    constructor(parent: CoreContext, node: Node?, callArgs: Array<Any?>?, outer: CoreContext? = null, captured: BindingsStore? = null) :
        this(parent.root, parent, parent.depth + 1, node, ContextScope.FUNCTION, null, callArgs, outer, captured) {
        thisObject = parent.thisObject
    }

    /** Detached script-level context on [root] (tests, built-ins without a running script). */
    constructor(root: ContextRoot = ContextRoot(Engine())) : this(root, null, 0, null, ContextScope.GLOBAL, root.bindings)

    override val engine: Engine get() = root.engine

    /** The root at script level (internally `parent == null` there). */
    override val parentContext: Context get() = parent ?: root

    override val path: String
        get() {
            val parentPath = if (depth == 0) null else parent?.path
            val suffix = if (iteration == -1) "" else "[$iteration]"
            val self = (node?.type?.name ?: "?") + suffix
            return if (parentPath == null) self else "$parentPath.$self"
        }

    override fun toString(): String = path

    //=== scope management =============================================================================================

    fun enterScope(scope: ContextScope, node: Node?) {
        currentLevel++
        val stack = scopeStack ?: ArrayList<ScopeEntry>(4).also { scopeStack = it }
        stack.add(ScopeEntry(currentLevel, scope, node))
    }

    fun exitScope() {
        val stack = scopeStack
        if (stack != null && stack.isNotEmpty()) {
            bindings?.popLevel(currentLevel)
            stack.removeAt(stack.size - 1)
            currentLevel--
        }
    }

    /** Level of the innermost FUNCTION scope on the stack; 0 (hoist to the context's own level) if none. */
    fun findFunctionLevel(): Int {
        val stack = scopeStack ?: return 0
        for (i in stack.indices.reversed()) if (stack[i].scope == ContextScope.FUNCTION) return stack[i].level
        return 0
    }

    /** The innermost pushed scope, else this context's own. */
    val currentScope: ContextScope
        get() = scopeStack?.lastOrNull()?.scope ?: scope

    //=== name resolution ==============================================================================================

    /**
     * ResolveBinding (§9.4.2): own bindings -> captured -> [outer] (function contexts, lexical) or
     * [parent] (block contexts) -> root (lazy built-ins). `null` when unbound.
     */
    fun resolve(key: String): BindingSlot? {
        bindings?.getSlot(key)?.let { return it }
        capturedBindings?.getSlot(key)?.let { return it }
        // function contexts walk outer, NOT parent (that would be dynamic scoping)
        val next = outer ?: parent
        if (next != null) next.resolve(key)?.let { return it }
        return root.resolveOrInit(key)
    }

    /** Frame value of [key] if framed and declared, else [SlotTable.UNDECLARED]; throws in its TDZ. */
    private fun frameRead(key: String): Any? {
        val table = frameTable ?: return SlotTable.UNDECLARED
        val idx = table.indexOf(key)
        if (idx < 0) return SlotTable.UNDECLARED
        val v = frame!![idx]
        if (v === SlotTable.TDZ) throw SlotTable.tdzError(key)
        // undeclared: pre-declaration the store lacks the name too, the chain decides
        return v
    }

    /** Value of [key]; `undefined` when unbound. */
    fun get(key: String): Any? {
        val v = getOrNotFound(key)
        return if (v === NOT_FOUND) Terms.UNDEFINED else v
    }

    /**
     * [get] fused with [hasKey]: one chain walk, [NOT_FOUND] when unbound. TDZ throws, [JsLazy] is
     * resolved.
     */
    fun getOrNotFound(key: String): Any? {
        if (key == "this") return thisObject
        if (callArgs != null && key == "arguments") {
            argumentsForRead()?.let { return it }
            // arrow frame with no enclosing function: ordinary resolution
        }
        val fv = frameRead(key)
        if (fv !== SlotTable.UNDECLARED) return fv
        val s = resolve(key)
        if (s == null) {
            val gs = globalObjectSlot(key) ?: return NOT_FOUND
            return gs.read(root.thisObject, this)
        }
        return readSlot(s, key)
    }

    /**
     * An own property of the global object stored outside the binding store (an accessor installed by
     * `Object.defineProperty(globalThis, ...)`): the object environment record part of the global
     * environment (§9.1.1.4). QUIRK Q544 (fixed): upstream never resolved such names as identifiers.
     */
    fun globalObjectSlot(key: String): PropertySlot? = (root.thisObject as? JsObject)?.getOwnSlot(key)

    /**
     * The `arguments` visible here: this frame's own for a normal call, the lexically enclosing
     * function's for an arrow frame (§10.2.1.3, shared identity). `null` when an explicit binding named
     * `arguments` shadows it or an arrow has no enclosing function (ordinary resolution then).
     */
    fun argumentsForRead(): JsObject? {
        if (!arrowFrame) {
            // a parameter named `arguments` shadows the object (§10.2.11 step 15)
            if (callee?.argNodes?.any { it.size > 0 && it.first().isToken && it.first().text == "arguments" } == true) return null
            return argumentsObject()
        }
        if (hasOwnArgumentsBinding()) return null
        var c = outer ?: parent
        while (c != null) {
            if (c.hasOwnArgumentsBinding()) return null
            if (c.callArgs != null && !c.arrowFrame) return c.argumentsObject()
            c = c.outer ?: c.parent
        }
        return null
    }

    /** True when this context declares its own binding named `arguments` (frame slot or store). */
    private fun hasOwnArgumentsBinding(): Boolean {
        val table = frameTable
        if (table != null) {
            val idx = table.indexOf("arguments")
            if (idx >= 0 && frame != null && frame!![idx] !== SlotTable.UNDECLARED) return true
        }
        return bindings?.hasMember("arguments") == true
    }

    /** The `arguments` object of this call, created on first use over [callArgs]. */
    fun argumentsObject(): JsObject = argumentsObj ?: JsArguments.create(this).also { argumentsObj = it }

    /** TDZ check + [JsLazy] unwrap of a resolved slot. */
    fun readSlot(s: BindingSlot, key: String): Any? {
        if (s.scope != null && !s.initialized) throw SlotTable.tdzError(key)
        val v = s.value
        return if (v is JsLazy) v.get() else v
    }

    fun hasKey(key: String): Boolean {
        if (key == "this") return true
        if (callArgs != null && key == "arguments" && argumentsForRead() != null) return true
        val table = frameTable
        if (table != null) {
            val idx = table.indexOf(key)
            if (idx >= 0 && frame!![idx] !== SlotTable.UNDECLARED) return true
        }
        return resolve(key) != null || globalObjectSlot(key) != null
    }

    /** var-style declaration. */
    fun put(key: String, value: Any?) = declare(key, value, null, true)

    /**
     * Declares [key]: a let/const ([scope] non-null) at the current level, a var hoisted to the function
     * level. A framed name writes its slot (TDZ marker when declared uninitialized). A let/const whose
     * TDZ cell [LexicalScope] created is initialized in place (closures that captured it see the value).
     */
    fun declare(key: String, value: Any?, scope: BindScope?, initialized: Boolean) {
        // frame local: analyzer invariants make the level logic below degenerate to a plain write
        val table = frameTable
        if (table != null) {
            val idx = table.indexOf(key)
            if (idx >= 0) {
                frame!![idx] = if (scope == null || initialized) value else SlotTable.TDZ
                return
            }
        }
        if (scope != null) { // let or const
            val existing = bindings?.getSlot(key)
            if (existing != null && existing.scope != null && existing.level == currentLevel) {
                if (!existing.initialized) {
                    // the TDZ cell created on scope entry: initialize it in place
                    existing.value = value
                    existing.scope = scope
                    existing.initialized = initialized
                    if (depth == 0) existing.evalId = root.evalId
                    return
                }
                val cs = currentScope
                if (cs == ContextScope.LOOP_INIT || cs == ContextScope.LOOP_BODY) {
                    // per-iteration re-declaration: shadow via pushBinding below
                } else if (depth == 0 && existing.evalId != root.evalId) {
                    // cross-eval re-declaration at top level (REPL semantics)
                    existing.value = value
                    existing.scope = scope
                    existing.initialized = initialized
                    existing.evalId = root.evalId
                    return
                } else {
                    throw JsErrorException.syntaxError("identifier '$key' has already been declared")
                }
            }
            val store = bindings ?: BindingsStore().also { bindings = it }
            store.pushBinding(key, value, scope, currentLevel, initialized)
            // top-level let/const remember their eval for the REPL re-declaration above
            if (depth == 0) store.getSlot(key)!!.evalId = root.evalId
        } else { // var: hoist to the function level
            val functionLevel = findFunctionLevel()
            val store = bindings ?: BindingsStore().also { bindings = it }
            val existing = store.getSlot(key)
            if (existing != null && existing.level <= functionLevel) {
                existing.value = value
            } else {
                store.pushBinding(key, value, null, functionLevel)
            }
        }
    }

    /**
     * A let/const created in its TDZ at scope entry ([LexicalScope]): pushed at the current level,
     * uninitialized until [declare] initializes this same cell.
     */
    fun declareUninitialized(key: String, scope: BindScope) {
        val store = bindings ?: BindingsStore().also { bindings = it }
        store.pushBinding(key, Terms.UNDEFINED, scope, currentLevel, false)
        if (depth == 0) store.getSlot(key)!!.evalId = root.evalId
    }

    /**
     * Assignment to [key] (PutValue on an identifier reference): TDZ -> ReferenceError, const ->
     * TypeError, unresolvable -> implicit global (sloppy) or ReferenceError (strict).
     */
    fun update(key: String, value: Any?) {
        val table = frameTable
        if (table != null) {
            val idx = table.indexOf(key)
            if (idx >= 0 && frame!![idx] !== SlotTable.UNDECLARED) {
                updateSlot(idx, value)
                return
            }
            // undeclared: a pre-declaration write resolves an outer/global binding (or an implicit global)
        }
        val s = resolve(key)
        if (s == null) {
            val gs = globalObjectSlot(key)
            if (gs != null) {
                gs.write(root.thisObject, value, this, strict)
                return
            }
            if (strict) throw JsErrorException.referenceError("$key is not defined")
            // sloppy implicit global: the engine's single shared store
            root.bindings.putMember(key, value, null, true)
            return
        }
        // §9.1.1.1.5 SetMutableBinding: a binding in its TDZ is a ReferenceError
        if (s.scope != null && !s.initialized) throw SlotTable.tdzError(key)
        if (s.scope == BindScope.CONST) throw JsErrorException.typeError("assignment to constant: $key")
        // an immutable non-lexical binding (a named function expression's own name, a non-writable
        // global): a silent no-op when sloppy, TypeError when strict
        if (s.attrsExplicit && (s.attrs and Attrs.WRITABLE) == 0) {
            if (strict) throw JsErrorException.typeError("assignment to constant: $key")
            return
        }
        // works wherever the slot lives (own, captured, outer, root): sibling closures see the write
        s.value = value
    }

    /**
     * Frame-slot analogue of [update] after resolution: same TDZ / const checks. Function names are
     * inferred by the interpreter at the syntactic sites only (QUIRK Q240 fixed).
     * Callers have checked the slot is not [SlotTable.UNDECLARED].
     */
    fun updateSlot(idx: Int, value: Any?) {
        val table = frameTable!!
        val f = frame!!
        if (f[idx] === SlotTable.TDZ) throw SlotTable.tdzError(table.names[idx])
        if (table.kinds[idx] == SlotTable.KIND_CONST) throw JsErrorException.typeError("assignment to constant: ${table.names[idx]}")
        f[idx] = value
    }

    //=== completion ===================================================================================================

    override var exitType: ExitType? = null
        private set
    override var returnValue: Any? = null
        private set
    override var errorThrown: Any? = null
        private set

    /** Label of a `break foo` / `continue foo`; `null` for unlabelled ones and every other completion. */
    var exitLabel: String? = null
        private set

    /** THROW completion from an authored `throw` statement (vs an engine-raised error). */
    var errorAuthored: Boolean = false
        private set

    /** 1-based line of the authored `throw`, 0 otherwise. */
    var errorAuthoredLine: Int = 0
        private set

    /** 1-based column of the authored `throw`, 0 otherwise. */
    var errorAuthoredColumn: Int = 0
        private set

    private fun complete(type: ExitType, label: String?, returned: Any?, error: Any?) {
        exitType = type
        exitLabel = label
        returnValue = returned
        errorThrown = error
        errorAuthored = false
        errorAuthoredLine = 0
        errorAuthoredColumn = 0
    }

    fun stopAndBreak(label: String? = null): Any? {
        complete(ExitType.BREAK, label, null, null)
        return null
    }

    fun stopAndThrow(error: Any?): Any? {
        complete(ExitType.THROW, null, null, error)
        return error
    }

    /** [stopAndThrow] from an authored `throw` statement at [line] / [column] (1-based). */
    fun stopAndThrowAuthored(error: Any?, line: Int, column: Int = 0): Any? {
        stopAndThrow(error)
        errorAuthored = true
        errorAuthoredLine = line
        errorAuthoredColumn = column
        return error
    }

    fun stopAndReturn(value: Any?): Any? {
        complete(ExitType.RETURN, null, value, null)
        return value
    }

    fun stopAndContinue(label: String? = null): Any? {
        complete(ExitType.CONTINUE, label, null, null)
        return null
    }

    fun isStopped(): Boolean = exitType != null

    fun isContinuing(): Boolean = exitType == ExitType.CONTINUE

    fun isBreaking(): Boolean = exitType == ExitType.BREAK

    fun isError(): Boolean = exitType == ExitType.THROW

    fun reset() {
        exitType = null
        exitLabel = null
        returnValue = null
        errorThrown = null
        errorAuthored = false
        errorAuthoredLine = 0
        errorAuthoredColumn = 0
    }

    /**
     * Puts back a completion saved before a `finally` block. Restores the exit TYPE rather than deriving
     * it: `return null` and falling off the end carry the same value; BREAK/CONTINUE carry none.
     */
    fun restoreCompletion(
        savedExit: ExitType?,
        savedLabel: String?,
        savedReturn: Any?,
        savedError: Any?,
        savedAuthored: Boolean,
        savedAuthoredLine: Int,
        savedAuthoredColumn: Int = 0,
    ) {
        exitType = savedExit
        exitLabel = savedLabel
        returnValue = savedReturn
        errorThrown = savedError
        errorAuthored = savedAuthored
        errorAuthoredLine = savedAuthoredLine
        errorAuthoredColumn = savedAuthoredColumn
    }

    /** Adopts [child]'s completion (return / break / throw propagation). */
    fun updateFrom(child: CoreContext) {
        exitType = child.exitType
        exitLabel = child.exitLabel
        errorThrown = child.errorThrown
        errorAuthored = child.errorAuthored
        errorAuthoredLine = child.errorAuthoredLine
        errorAuthoredColumn = child.errorAuthoredColumn
        returnValue = child.returnValue
    }

    companion object {
        /** Sentinel of [getOrNotFound]: the name is bound nowhere in the chain. */
        val NOT_FOUND: Any = object {
            override fun toString(): String = "<<not found>>"
        }
    }
}
