package com.asyncapi.kmp.jsinterpreter.parser

import com.asyncapi.kmp.jsinterpreter.parser.TokenType.AMP
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.AMP_AMP
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.AMP_AMP_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.AMP_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.BACKTICK
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.BREAK
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.CARET
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.CARET_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.CASE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.CATCH
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.CLASS
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.COLON
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.COMMA
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.CONST
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.CONTINUE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.D_STRING
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.DEFAULT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.DELETE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.DO
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.DOLLAR_L_CURLY
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.DOT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.DOT_DOT_DOT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.ELSE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.EOF
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.EQ_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.EQ_EQ_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.EQ_GT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.FALSE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.FINALLY
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.FOR
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.FUNCTION
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.GT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.GT_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.GT_GT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.GT_GT_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.GT_GT_GT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.GT_GT_GT_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.IDENT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.IF
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.IN
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.INSTANCEOF
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.L_BRACKET
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.L_CURLY
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.L_PAREN
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.LET
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.LT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.LT_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.LT_LT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.LT_LT_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.MINUS
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.MINUS_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.MINUS_MINUS
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.NEW
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.NOT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.NOT_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.NOT_EQ_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.NULL
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.NUMBER
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.OF
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PERCENT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PERCENT_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PIPE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PIPE_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PIPE_PIPE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PIPE_PIPE_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PLUS
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PLUS_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PLUS_PLUS
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.QUES
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.QUES_DOT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.QUES_QUES
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.QUES_QUES_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.R_BRACKET
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.R_CURLY
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.R_PAREN
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.REGEX
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.RETURN
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.S_STRING
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.SEMI
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.SLASH
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.SLASH_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.STAR
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.STAR_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.STAR_STAR
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.STAR_STAR_EQ
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.SUPER
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.SWITCH
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.T_STRING
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.THROW
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.TILDE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.TRUE
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.TRY
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.TYPEOF
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.VAR
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.VOID
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.WHILE

/**
 * Recursive-descent parser for the supported ECMAScript subset: statements, expressions, destructuring
 * (cover grammar), arrow functions, templates, optional chaining. Builds the [Node] tree on [BaseParser]'s
 * enter/exit stack; backtracks by rewinding on a failed `exit`. After the tree is built one descent
 * ([earlyErrors]) runs the spec early errors (assignment targets, optional chains, labels, strict mode,
 * redeclarations, ...) unless error recovery is on.
 *
 * Out of scope (D38/OQ21), reported as a `SyntaxError` ([ParserException], or a recorded [SyntaxError] in
 * recovery mode) with a "not supported" message: `class`/`super`/`extends`, `async` functions, arrows and
 * methods, `for await`, generators and `yield`, `await`, modules (`import`/`export`), private names (`#x`),
 * BigInt literals and `new.target`. Untagged templates with an escape [JsLexer.cookTemplate] rejects are a
 * SyntaxError; tagged templates allow them.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/JsParser.java (class, async/await, generator,
 * private-name and static-block parts dropped; `Resource` replaced by [Source]).
 */
internal class JsParser(
    source: Source,
    errorRecovery: Boolean = false,
) : BaseParser(source, JsLexer.tokenize(source), errorRecovery) {

    constructor(text: String, errorRecovery: Boolean = false) : this(Source(text), errorRecovery)

    // ECMA "no-in" production flag. Set inside the for-statement init expression (between `for (` and the
    // first `;`) so the IN_EXPR branch skips IN, leaving it to be consumed as the for-in / for-of header
    // token. Reset inside parens / brackets / braces so `for (var x = (a in b); ...)` still works.
    private var noIn = false

    // strictness of the node under check in the early-error walk
    private var curStrict = false

    private val sourceText: String = source.text

    /** The AST root (PROGRAM) once [parse] ran, for IDE features. */
    var ast: Node? = null
        private set

    // True if any `?.` was consumed: gates the optional-chain early-error walk.
    private var sawOptionalChain = false

    // True if any label was consumed: gates the label early-error checks.
    private var sawLabel = false

    // True if any object-literal element spelled `__proto__` as a plain key: gates the duplicate-proto check.
    private var sawProtoKey = false

    // Identifier-position tokens (by [Token.index]) spelling a word reserved only in strict code (§13.1.1);
    // strictness is known only in the early-error walk, which rejects them there.
    private var strictReservedIdents: HashSet<Int>? = null

    private var leadingFunctionExpression = false

    /**
     * Karate's convention, opt-in: a source that opens with an anonymous function parses it as an
     * expression statement, so the source evaluates to that function.
     */
    fun leadingFunctionExpression(): JsParser {
        leadingFunctionExpression = true
        return this
    }

    fun parse(): Node {
        rejectUnsupportedTokens()
        enter(NodeType.PROGRAM)
        val program = markerNode()
        ast = program
        while (true) {
            if (!statement(false)) {
                // In recovery mode, skip unparseable tokens to find the next statement
                if (errorRecoveryEnabled && !peekIf(EOF)) {
                    error("cannot parse statement")
                    recoverTo(*STMT_RECOVERY)
                    continue
                }
                break
            }
        }
        if (!consumeIf(EOF)) error("cannot parse statement")
        exit()
        // Spec early errors: one post-parse descent runs every per-node check. A new early-error rule means
        // a per-node helper called from `earlyErrors`, never another whole-tree walk.
        if (!errorRecoveryEnabled) earlyErrors(program, strict = false, inPattern = false, labels = null)
        return program
    }

    /** Tokens that are out of scope wherever they occur (never a property name): BigInt and private names. */
    private fun rejectUnsupportedTokens() {
        for (token in tokens) {
            when (token.type) {
                TokenType.BIGINT -> errorAt(token, "BigInt literals are not supported")
                TokenType.PRIVATE_NAME -> errorAt(token, "private names (#name) are not supported")
                else -> {}
            }
        }
    }

    // ==================================================================================================
    // Early errors
    // ==================================================================================================

    /**
     * Single post-parse descent that runs all spec early-error checks per node and recurses once. Threads
     * the top-down state the rule families need: [strict] (lexical strictness), [inPattern]
     * (destructuring-pattern context) and [labels] (the enclosing label chain, always null unless the file
     * used a label). Per-node check order: assignment-target/decl-position, CoverInitializedName, strict
     * mode, so a node that could trip several rules reports the same message as upstream.
     */
    private fun earlyErrors(node: Node, strict: Boolean, inPattern: Boolean, labels: Label?) {
        earlyErrorNodeChecks(node, strict)
        // CoverInitializedName / rest-element rules, gated on pattern context.
        if (node.type == NodeType.OBJECT_ELEM && hasCoverInitForm(node) && !inPattern) {
            throw ParserException("invalid shorthand initializer: only allowed in destructuring pattern")
        }
        if (inPattern && node.type == NodeType.LIT_ARRAY) validateRestElementRules(node)
        // At most one B.3.1 proto-setter per ObjectLiteral; not a rule for patterns.
        if (sawProtoKey && !inPattern && node.type == NodeType.LIT_OBJECT) checkNoDuplicateProtoSetter(node)
        val childStrict = strictNodeChecks(node, strict)
        val childLabels = if (sawLabel) labelNodeChecks(node, labels) else null
        val reserved = strictReservedIdents
        for (i in 0 until node.size) {
            val child = node[i]
            if (!child.isToken) {
                earlyErrors(child, childStrict, childInPatternContext(node, i, inPattern), childLabels)
            } else if (childStrict && reserved != null && child.token.index in reserved) {
                throw ParserException("'${child.text}' is a reserved word in strict mode")
            }
        }
    }

    /**
     * An enclosing label. [iteration] records whether the labelled statement is an iteration statement,
     * which separates a legal `continue` target from a legal `break` target (§14.13.1). An immutable cons
     * cell so [earlyErrors] can thread the chain down without copying.
     */
    private class Label(val name: String, val iteration: Boolean, val next: Label?) {
        companion object {
            fun contains(chain: Label?, name: String, iterationOnly: Boolean): Boolean {
                var l = chain
                while (l != null) {
                    if (l.name == name && (!iterationOnly || l.iteration)) return true
                    l = l.next
                }
                return false
            }
        }
    }

    /**
     * §14.13.1 label early errors at a single node: a label may not be nested inside a statement already
     * carrying it, `break` / `continue` may only name an enclosing label, and `continue` additionally needs
     * that label to name an iteration statement. Returns the label chain visible to the node's children;
     * nested function bodies see none, since labels do not cross a function boundary.
     */
    private fun labelNodeChecks(node: Node, labels: Label?): Label? {
        when (node.type) {
            NodeType.LABELLED_STMT -> {
                val name = node.first().text
                if (Label.contains(labels, name, false)) throw ParserException("label already in scope: $name")
                return Label(name, labelsIterationStatement(node), labels)
            }
            NodeType.FN_EXPR, NodeType.FN_ARROW_EXPR -> return null
            NodeType.BREAK_STMT -> {
                val target = labelReference(node)
                if (target != null && !Label.contains(labels, target, false)) {
                    throw ParserException("break references an undefined label: $target")
                }
            }
            NodeType.CONTINUE_STMT -> {
                val target = labelReference(node)
                if (target != null) {
                    if (!Label.contains(labels, target, false)) {
                        throw ParserException("continue references an undefined label: $target")
                    }
                    if (!Label.contains(labels, target, true)) {
                        throw ParserException("continue label does not name a loop: $target")
                    }
                }
            }
            else -> {}
        }
        return labels
    }

    /** The label named by a `break` / `continue`, or null when it has none: children are [keyword] or [keyword, label]. */
    private fun labelReference(node: Node): String? = if (node.size > 1) node[1].text else null

    /** True if the labelled item, after peeling stacked labels (`a: b: for` makes both loop labels), is an iteration statement. */
    private fun labelsIterationStatement(labelled: Node): Boolean {
        var item = labelledItem(labelled)
        while (item != null && item.type == NodeType.LABELLED_STMT) item = labelledItem(item)
        return item != null &&
            (item.type == NodeType.FOR_STMT || item.type == NodeType.WHILE_STMT || item.type == NodeType.DO_WHILE_STMT)
    }

    /** The statement a LABELLED_STMT labels, unwrapped from its STATEMENT container. */
    private fun labelledItem(labelled: Node): Node? {
        if (labelled.size < 3) return null
        val statement = labelled[2]
        for (i in 0 until statement.size) {
            val inner = statement[i]
            if (!inner.isToken) return inner
        }
        return null
    }

    /**
     * Mode-independent spec early errors at a single node: IsValidSimpleAssignmentTarget for `=` / compound
     * assignment and `++`/`--` operands, the optional-chain restrictions, `**` base, declarations as
     * statement bodies, duplicate `default`, labelled declarations.
     */
    private fun earlyErrorNodeChecks(node: Node, strict: Boolean) {
        curStrict = strict
        when (node.type) {
            // QUIRK Q217 (fixed): upstream accepted `break` / `continue` without an enclosing loop or switch.
            NodeType.BREAK_STMT, NodeType.CONTINUE_STMT -> if (node.size == 1) checkBreakContinueTarget(node)
            NodeType.DELETE_EXPR -> if (strict && node.size > 1) {
                // §13.5.1.1: `delete x` (also parenthesized) on an identifier reference in strict code
                var t = stripExprWrappers(node[1])
                while (t != null && t.type == NodeType.PAREN_EXPR && t.size >= 2) t = stripExprWrappers(t[1])
                if (t != null && t.type == NodeType.REF_EXPR && t.size == 1 && t.first().isToken && t.first().token.type == IDENT) {
                    throw ParserException("delete of an unqualified identifier in strict mode")
                }
            }
            // QUIRK Q207 (fixed): upstream accepted `return` outside a function (an early error, §15.9.1).
            NodeType.RETURN_STMT -> if (node.findParent(NodeType.FN_EXPR) == null && node.findParent(NodeType.FN_ARROW_EXPR) == null) {
                throw ParserException("'return' outside of a function")
            }
            NodeType.LOGIC_NULLISH_EXPR -> {
                // QUIRK Q208 (fixed): `a || b ?? c` / `a ?? b && c` mixed without parentheses (§13.13)
                if (node.size >= 3 && (isUnparenthesizedLogical(node[0], NodeType.LOGIC_AND_EXPR) ||
                        isUnparenthesizedLogical(node[2], NodeType.LOGIC_AND_EXPR))
                ) {
                    throw ParserException("cannot mix '??' with '||' or '&&' without parentheses")
                }
            }
            NodeType.LOGIC_AND_EXPR -> if (node.size >= 3 && (isUnparenthesizedLogical(node[0], NodeType.LOGIC_NULLISH_EXPR) ||
                    isUnparenthesizedLogical(node[2], NodeType.LOGIC_NULLISH_EXPR))
            ) {
                throw ParserException("cannot mix '??' with '||' or '&&' without parentheses")
            }
            NodeType.OBJECT_ELEM -> checkAccessorArity(node)
            NodeType.VAR_DECL -> if (node.size > 0 && !node.first().isToken) validatePatternTarget(node.first(), binding = true)
            NodeType.FN_DECL_ARG -> for (i in 0 until node.size) {
                val c = node[i]
                if (!c.isToken) {
                    validatePatternTarget(c, binding = true)
                    break
                }
                if (c.token.type == EQ) break
            }
            NodeType.ASSIGN_EXPR -> if (node.size > 0) {
                val lhs = node.first()
                if (node.size > 1 && node[1].isToken && node[1].token.type == EQ && patternLiteral(lhs) != null) {
                    validatePatternTarget(lhs, binding = false)
                }
                if (sawOptionalChain && subtreeContainsOptionalChain(lhs)) {
                    throw ParserException("optional chain is not a valid assignment target")
                }
                // Logical-assignment operators (||=, &&=, ??=) have no Annex B carve-out for a CallExpression
                // LHS; plain `=` and the older compound operators still allow `f() = ...` in sloppy code.
                val op = if (node.size > 1 && node[1].isToken) node[1].token.type else null
                val noCallCarveOut = op == PIPE_PIPE_EQ || op == AMP_AMP_EQ || op == QUES_QUES_EQ
                checkSimpleAssignmentTarget(lhs, "assignment target", noCallCarveOut)
            }
            NodeType.MATH_EXP_EXPR -> {
                // §13.6: the base of `**` must be an UpdateExpression; an unparenthesized unary is an error.
                val base = stripExprWrappers(if (node.size > 0) node.first() else null)
                if (base != null) {
                    val unaryBase = when (base.type) {
                        NodeType.DELETE_EXPR, NodeType.TYPEOF_EXPR, NodeType.UNARY_EXPR -> true
                        NodeType.MATH_PRE_EXPR -> base.size > 0 && base.first().isToken &&
                            (base.first().token.type == PLUS || base.first().token.type == MINUS)
                        else -> false
                    }
                    if (unaryBase) throw ParserException("unary expression cannot be the base of '**'; wrap it in parentheses")
                }
            }
            NodeType.MATH_POST_EXPR -> if (node.size > 0) { // children: [operand, ++/--]
                val operand = node.first()
                if (sawOptionalChain && subtreeContainsOptionalChain(operand)) {
                    throw ParserException("optional chain cannot be the operand of postfix ++/--")
                }
                checkSimpleAssignmentTarget(operand, "operand of postfix update", false)
            }
            NodeType.MATH_PRE_EXPR -> if (node.size > 1) { // [op, operand]: only ++/-- need a valid update target
                val op = node.first()
                if (op.isToken && (op.token.type == PLUS_PLUS || op.token.type == MINUS_MINUS)) {
                    val operand = node[1]
                    if (sawOptionalChain && subtreeContainsOptionalChain(operand)) {
                        throw ParserException("optional chain cannot be the operand of prefix ++/--")
                    }
                    checkSimpleAssignmentTarget(operand, "operand of prefix update", false)
                }
            }
            NodeType.FN_TAGGED_TEMPLATE_EXPR -> if (sawOptionalChain && node.size > 0 &&
                subtreeContainsOptionalChain(node.first())
            ) {
                throw ParserException("tagged template literal cannot follow an optional chain")
            }
            // A FunctionDeclaration is a StatementListItem, never a Statement, so it may not be the sole body
            // of an iteration statement (§13.7). No Annex B carve-out as for `if`, so both modes.
            // A LexicalDeclaration is likewise a Declaration without any carve-out: illegal as the body of
            // `if`/`else` too.
            NodeType.FOR_STMT, NodeType.WHILE_STMT, NodeType.DO_WHILE_STMT -> {
                if (node.type == NodeType.FOR_STMT) checkForHead(node, strict)
                checkNoFunctionDeclarationBody(node, "a loop")
                checkNoLexicalDeclarationBody(node, "a loop")
            }
            NodeType.IF_STMT -> checkNoLexicalDeclarationBody(node, "an `if`/`else` clause")
            // CaseBlock has at most one DefaultClause (§14.12.1); the grammar accepts `default` anywhere.
            NodeType.SWITCH_STMT -> {
                var seen = false
                for (i in 0 until node.size) {
                    val child = node[i]
                    if (!child.isToken && child.type == NodeType.DEFAULT_BLOCK) {
                        if (seen) throw ParserException("more than one `default` clause in a switch")
                        seen = true
                    }
                }
            }
            // LabelledItem is a Statement or a FunctionDeclaration; karate-js rejects the Annex B.3.1 sloppy
            // function form too (hoisting does not reach through the LABELLED_STMT wrapper).
            NodeType.LABELLED_STMT -> {
                checkNoFunctionDeclarationBody(node, "a labelled statement")
                checkNoLexicalDeclarationBody(node, "a labelled statement")
            }
            else -> {}
        }
    }

    /** An unlabelled `break` needs an enclosing loop or switch, `continue` an enclosing loop (within the function). */
    private fun checkBreakContinueTarget(node: Node) {
        val isBreak = node.type == NodeType.BREAK_STMT
        var p = node.parent
        while (p != null) {
            when (p.type) {
                NodeType.FN_EXPR, NodeType.FN_ARROW_EXPR -> break
                NodeType.FOR_STMT, NodeType.WHILE_STMT, NodeType.DO_WHILE_STMT -> return
                NodeType.SWITCH_STMT -> if (isBreak) return
                else -> {}
            }
            p = p.parent
        }
        throw ParserException(if (isBreak) "illegal break statement" else "illegal continue statement")
    }

    /** QUIRK Q218 (fixed): the function body may not lexically redeclare a parameter (§15.2.1). */
    private fun checkParamBodyConflict(fn: Node) {
        val body = fn.findImmediateChildren(NodeType.BLOCK).firstOrNull() ?: return
        val args = fn.findImmediateChildren(NodeType.FN_DECL_ARGS).firstOrNull() ?: return
        val lexical = ArrayList<String>()
        for (stmt in directStatements(body)) {
            val d = firstNonToken(stmt) ?: continue
            if (d.type == NodeType.VAR_STMT && isLexicalVarStmt(d)) {
                for (i in 0 until d.size) {
                    if (!d[i].isToken && d[i].type == NodeType.VAR_DECL) collectBindingBoundNames(d[i], lexical)
                }
            }
        }
        if (lexical.isEmpty()) return
        val names = ArrayList<String>()
        for (arg in args.findImmediateChildren(NodeType.FN_DECL_ARG)) collectBindingBoundNames(arg, names)
        for (n in names) if (n in lexical) throw ParserException("identifier '$n' has already been declared")
    }

    private fun isUnparenthesizedLogical(node: Node, type: NodeType): Boolean = stripExprWrappers(node)?.type == type

    // QUIRK Q210 (fixed): upstream accepted getters with parameters and setters without exactly one.
    /** Getter: no parameters; setter: exactly one, not a rest element (§15.4.1). */
    private fun checkAccessorArity(elem: Node) {
        if (elem.size < 3 || !elem[0].isToken || elem[0].token.type != IDENT) return
        val kind = elem[0].text
        if (kind != "get" && kind != "set") return
        var fnIndex = -1
        for (i in 0 until elem.size) if (!elem[i].isToken && elem[i].type == NodeType.FN_EXPR) fnIndex = i
        if (fnIndex < 2) return // `get() {}` is a method named get
        val args = elem[fnIndex].findImmediateChildren(NodeType.FN_DECL_ARGS).firstOrNull() ?: return
        val params = args.findImmediateChildren(NodeType.FN_DECL_ARG)
        if (kind == "get" && params.isNotEmpty()) throw ParserException("a getter takes no parameters")
        if (kind == "set" && (params.size != 1 || params[0].first().let { it.isToken && it.token.type == DOT_DOT_DOT })) {
            throw ParserException("a setter takes exactly one non-rest parameter")
        }
    }

    /** A destructuring pattern literal (also wrapped in EXPR / LIT_EXPR), or null. */
    private fun patternLiteral(node: Node?): Node? {
        var n = stripExprWrappers(node) ?: return null
        if (n.type == NodeType.LIT_EXPR && n.size == 1) n = n.first()
        return if (n.type == NodeType.LIT_ARRAY || n.type == NodeType.LIT_OBJECT) n else null
    }

    // QUIRK Q211 (fixed): upstream validated only the top-level pattern, so `[[a + b]] = x`, `[...a, b] = x`,
    // `var [a.b] = x` and `({a: f()} = x)` parsed.
    /**
     * Validates [target] (an assignment target, or a binding target when [binding]): a pattern literal is
     * checked element by element, anything else must be a simple target (binding: a plain identifier).
     */
    private fun validatePatternTarget(target: Node?, binding: Boolean) {
        val lit = patternLiteral(target)
        if (lit != null) {
            validatePattern(lit, binding)
            return
        }
        val n = stripExprWrappers(target) ?: return
        if (binding) {
            val ok = n.isToken && n.token.type == IDENT ||
                n.type == NodeType.REF_EXPR && n.size == 1 && n.first().isToken && n.first().token.type == IDENT
            if (!ok) throw ParserException("invalid destructuring binding target")
        } else if (n.type == NodeType.ASSIGN_EXPR) {
            throw ParserException("invalid destructuring target: assignment")
        } else {
            checkSimpleAssignmentTarget(n, "destructuring target", true)
            if (curStrict) checkAssignTargetBinding(n)
        }
    }

    /** `target` or `target = default` of a pattern element. */
    private fun validatePatternElement(expr: Node, binding: Boolean) {
        val n = stripExprWrappers(expr) ?: return
        if (n.type == NodeType.ASSIGN_EXPR) {
            if (n.size < 2 || !n[1].isToken || n[1].token.type != EQ) throw ParserException("invalid destructuring default")
            validatePatternTarget(n.first(), binding)
        } else {
            validatePatternTarget(n, binding)
        }
    }

    private fun validatePattern(lit: Node, binding: Boolean) {
        if (lit.type == NodeType.LIT_ARRAY) {
            var restSeen = false
            for (i in 0 until lit.size) {
                val el = lit[i]
                if (el.isToken || el.type != NodeType.ARRAY_ELEM) continue
                // a rest element is last: nothing, not even an elision, may follow it
                if (restSeen) throw ParserException("invalid destructuring: rest element must be the last binding element")
                val rest = el.size > 0 && el.first().isToken && el.first().token.type == DOT_DOT_DOT
                val value = (0 until el.size).map { el[it] }.firstOrNull { !it.isToken }
                if (rest) {
                    restSeen = true
                    if (value == null) throw ParserException("invalid destructuring: empty rest element")
                    if (el.size > 0 && el.last().isToken && el.last().token.type == COMMA) {
                        throw ParserException("invalid destructuring: rest element must be the last binding element")
                    }
                    validatePatternTarget(value, binding)
                } else if (value != null) {
                    validatePatternElement(value, binding)
                }
            }
        } else {
            var restSeen = false
            for (i in 0 until lit.size) {
                val el = lit[i]
                if (el.isToken || el.type != NodeType.OBJECT_ELEM) continue
                if (restSeen) throw ParserException("invalid destructuring: rest element must be the last binding element")
                var colon = -1
                var spread = false
                for (j in 0 until el.size) {
                    val c = el[j]
                    if (c.isToken) {
                        if (c.token.type == COLON && colon < 0) colon = j else if (c.token.type == DOT_DOT_DOT && j == 0) spread = true
                    } else if (c.type == NodeType.FN_EXPR) {
                        throw ParserException("invalid destructuring: method in pattern")
                    }
                }
                val value = (maxOf(colon, 0) until el.size).map { el[it] }.firstOrNull { !it.isToken }
                when {
                    spread -> {
                        restSeen = true
                        val n = stripExprWrappers(value)
                        if (n == null || patternLiteral(n) != null) throw ParserException("invalid destructuring: object rest target")
                        validatePatternTarget(n, binding)
                    }
                    colon >= 0 -> if (value != null) validatePatternElement(value, binding)
                    // shorthand `{a}` / `{a = d}`: the key is the identifier reference
                    else -> if (curStrict && el.size > 0 && el.first().isToken && isEvalOrArguments(el.first().text)) {
                        throw ParserException("invalid assignment to '${el.first().text}' in strict mode")
                    }
                }
            }
        }
    }

    // QUIRK Q212 (fixed): upstream accepted `for (let a, b of x)`, initializers in for-of / strict / lexical heads,
    // invalid left-hand sides, and `for (let x;;) { var x }`.
    /**
     * for-in / for-of head rules: one declarator and no initializer (except Annex B sloppy `for (var a = 1 in o)`),
     * a valid assignment target on an expression left side, no duplicate lexical names, and no lexical name
     * that the body redeclares with `var`.
     */
    private fun checkForHead(node: Node, strict: Boolean) {
        var ofIn = -1
        var semis = 0
        for (i in 0 until node.size) {
            val c = node[i]
            if (!c.isToken) continue
            val t = c.token.type
            if ((t == OF || t == IN) && ofIn < 0 && semis == 0) ofIn = i
            if (t == SEMI) semis++
        }
        val head = node.findImmediateChildren(NodeType.VAR_STMT).firstOrNull()
        if (head != null && isLexicalVarStmt(head)) {
            val names = ArrayList<String>()
            for (i in 0 until head.size) {
                val ch = head[i]
                if (!ch.isToken && ch.type == NodeType.VAR_DECL) collectBindingBoundNames(ch, names)
            }
            if (names.contains("let")) throw ParserException("'let' is not a valid lexical binding name")
            firstDuplicate(names)?.let { throw ParserException("identifier '$it' has already been declared") }
            val body = node.last()
            val varNames = ArrayList<String>()
            collectVarNames(body, varNames)
            for (n in names) if (n in varNames) throw ParserException("identifier '$n' has already been declared")
        }
        if (ofIn < 0) return
        if (head != null) {
            val decls = head.findImmediateChildren(NodeType.VAR_DECL)
            if (decls.size != 1) throw ParserException("only one binding is allowed in a for-in/of head")
            val decl = decls[0]
            val hasInit = (0 until decl.size).any { decl[it].isToken && decl[it].token.type == EQ }
            if (hasInit) {
                val simple = decl.first().isToken
                if (isLexicalVarStmt(head) || strict || node[ofIn].token.type != IN || !simple) {
                    throw ParserException("a for-in/of binding cannot have an initializer")
                }
            }
        } else if (ofIn > 0) {
            val lhs = node[ofIn - 1]
            if (!lhs.isToken) {
                if (lhs.type == NodeType.EXPR_LIST && lhs.size != 1) throw ParserException("invalid for-in/of left-hand side")
                if (patternLiteral(lhs) != null) {
                    validatePatternTarget(lhs, binding = false)
                } else {
                    checkSimpleAssignmentTarget(lhs, "for-in/of target", false)
                }
            }
        }
    }

    /**
     * §13.2.5.1: at most one `__proto__: value` proto-setter per ObjectLiteral. Duplicates are legal in a
     * destructuring pattern (the cover grammar drops the rule), so the caller gates on `!inPattern`.
     */
    private fun checkNoDuplicateProtoSetter(litObject: Node) {
        var seen = false
        for (i in 0 until litObject.size) {
            val child = litObject[i]
            if (child.isToken || child.type != NodeType.OBJECT_ELEM || !isProtoSetter(child)) continue
            if (seen) throw ParserException("duplicate __proto__ in an object literal")
            seen = true
        }
    }

    /**
     * Throws if any direct STATEMENT child of [node] is itself a function declaration (its first non-token
     * child is an FN_EXPR): the body of `if` / loop / labelled clauses is a Statement. A BLOCK is fine.
     */
    private fun checkNoFunctionDeclarationBody(node: Node, where: String) {
        for (i in 0 until node.size) {
            val child = node[i]
            if (child.isToken || child.type != NodeType.STATEMENT) continue
            for (j in 0 until child.size) {
                val inner = child[j]
                if (!inner.isToken) {
                    if (inner.type == NodeType.FN_EXPR) {
                        throw ParserException("a function declaration may not be the body of $where")
                    }
                    break // first non-token child decides
                }
            }
        }
    }

    /**
     * Throws if any direct STATEMENT child of [node] is a LexicalDeclaration (`let`/`const`): a Declaration,
     * not a Statement (§13.6/§14.x). `var` stays legal, so does a BLOCK.
     */
    private fun checkNoLexicalDeclarationBody(node: Node, where: String) {
        for (i in 0 until node.size) {
            val child = node[i]
            if (child.isToken || child.type != NodeType.STATEMENT) continue
            for (j in 0 until child.size) {
                val inner = child[j]
                if (!inner.isToken) {
                    if (inner.type == NodeType.VAR_STMT && isLexicalVarStmt(inner)) {
                        throw ParserException("a lexical declaration may not be the body of $where")
                    }
                    break // first non-token child decides
                }
            }
        }
    }

    /**
     * Spec strict-mode early errors for one node; returns the strictness its children see. Strictness is
     * lexical: the program is strict iff it opens with a `"use strict"` directive prologue; a function adds
     * strictness if its own body carries the prologue. (test262 `onlyStrict` tests get the directive
     * prepended, so this walk covers them.) When strict: legacy octal literals, assigning to / binding
     * `eval` or `arguments`, duplicate parameter names. Always: redeclarations, catch-parameter duplicates.
     */
    private fun strictNodeChecks(node: Node, strict: Boolean): Boolean {
        var childStrict = strict
        when (node.type) {
            NodeType.PROGRAM -> {
                childStrict = strict || hasUseStrictPrologue(node)
                // Script top level: function declarations are var-scoped, not lexical.
                checkScopeRedeclaration(directStatements(node), true, childStrict)
            }
            NodeType.FN_EXPR, NodeType.FN_ARROW_EXPR -> {
                childStrict = strict || fnBodyHasUseStrict(node)
                if (childStrict) checkFunctionName(node)
                checkParamBodyConflict(node)
                // Parameter early errors gate themselves: duplicate BoundNames fire for arrows / non-simple
                // parameter lists even in sloppy code, and for any strict function; eval/arguments only strict.
                checkFormalParameters(node, childStrict, node.type == NodeType.FN_ARROW_EXPR)
            }
            // A Block / CaseBlock / Script / function body each forms a scope whose LexicallyDeclaredNames
            // must have no duplicates and must not intersect its VarDeclaredNames (§14.2.1, §14.12.1,
            // §16.1.1). Annex B.3.3: duplicates bound ONLY by FunctionDeclarations are sloppy-legal.
            NodeType.BLOCK -> {
                val p = node.parent
                val fnBody = p != null && (p.type == NodeType.FN_EXPR || p.type == NodeType.FN_ARROW_EXPR)
                checkScopeRedeclaration(directStatements(node), fnBody, strict)
            }
            NodeType.SWITCH_STMT -> checkSwitchCaseBlockRedeclaration(node, strict)
            // Duplicate BoundNames in a catch parameter are always an error; eval/arguments only strict.
            NodeType.TRY_STMT -> checkCatchParameter(node, strict)
            else -> {}
        }
        if (childStrict) {
            when (node.type) {
                NodeType.LIT_EXPR -> {
                    checkLegacyOctalLiteral(node)
                    checkLegacyOctalEscape(node)
                }
                NodeType.ASSIGN_EXPR, NodeType.MATH_POST_EXPR ->
                    checkAssignTargetBinding(if (node.size > 0) node.first() else null)
                NodeType.MATH_PRE_EXPR -> if (node.size > 1 && node.first().isToken &&
                    (node.first().token.type == PLUS_PLUS || node.first().token.type == MINUS_MINUS)
                ) {
                    checkAssignTargetBinding(node[1])
                }
                NodeType.VAR_DECL -> checkVarDeclName(node)
                // Annex B.3.4 lets a FunctionDeclaration be an `if`/`else` clause body in sloppy code only.
                NodeType.IF_STMT -> checkNoFunctionDeclarationBody(node, "an `if` statement in strict mode")
                else -> {}
            }
        }
        return childStrict
    }

    /** A strict function may not be named `eval` / `arguments`. */
    private fun checkFunctionName(fn: Node) {
        for (i in 0 until fn.size) {
            val child = fn[i]
            if (child.isToken) {
                if (child.token.type == IDENT) {
                    if (isEvalOrArguments(child.text)) {
                        throw ParserException("'${child.text}' is not a valid function name in strict mode")
                    }
                    return
                }
            } else if (child.type == NodeType.FN_DECL_ARGS) {
                return // reached the parameter list: the function was anonymous
            }
        }
    }

    /**
     * Formal-parameter early errors over the full BoundNames of the parameter list: duplicates are a
     * SyntaxError when the list is non-simple, when the function is an arrow, or when it is strict; under
     * strict no bound name may be `eval` / `arguments`.
     */
    private fun checkFormalParameters(fn: Node, strict: Boolean, isArrow: Boolean) {
        var args: Node? = null
        for (i in 0 until fn.size) {
            val child = fn[i]
            if (!child.isToken && child.type == NodeType.FN_DECL_ARGS) {
                args = child
                break
            }
        }
        if (args == null) return
        // A sloppy non-arrow function with a simple parameter list can't have any of these early errors.
        var nonSimple = false
        for (i in 0 until args.size) {
            val arg = args[i]
            if (!arg.isToken && arg.type == NodeType.FN_DECL_ARG && isNonSimpleParam(arg)) {
                nonSimple = true
                break
            }
        }
        // QUIRK Q214 (fixed): upstream accepted a 'use strict' body with a non-simple parameter list and duplicate
        // parameters in object-literal methods.
        if (nonSimple && fnBodyHasUseStrict(fn)) {
            throw ParserException("a function with a non-simple parameter list cannot have a 'use strict' directive")
        }
        val isMethod = fn.parent?.type == NodeType.OBJECT_ELEM
        if (!strict && !isArrow && !nonSimple && !isMethod) return
        val names = ArrayList<String>()
        for (i in 0 until args.size) {
            val arg = args[i]
            if (arg.isToken || arg.type != NodeType.FN_DECL_ARG) continue
            collectBindingBoundNames(arg, names)
        }
        if (strict) {
            for (name in names) {
                if (isEvalOrArguments(name)) throw ParserException("'$name' is not a valid parameter name in strict mode")
            }
        }
        val dup = firstDuplicate(names)
        if (dup != null) throw ParserException("duplicate parameter name '$dup' is not allowed here")
    }

    /**
     * Catch-clause early errors: duplicate BoundNames of the catch parameter always; under strict,
     * `eval`/`arguments` may not be bound.
     */
    private fun checkCatchParameter(tryStmt: Node, strict: Boolean) {
        // TRY_STMT: ... CATCH L_PAREN <binding> R_PAREN BLOCK ...
        var catchIdx = -1
        for (i in 0 until tryStmt.size) {
            val ch = tryStmt[i]
            if (ch.isToken && ch.token.type == CATCH) {
                catchIdx = i
                break
            }
        }
        if (catchIdx < 0) return
        var binding: Node? = null
        for (i in catchIdx + 1 until tryStmt.size) {
            val ch = tryStmt[i]
            if (ch.isToken) {
                if (ch.token.type == R_PAREN) break
                if (ch.token.type == IDENT) {
                    binding = ch // simple catch binding: no duplicate possible
                    break
                }
            } else {
                binding = ch // LIT_ARRAY / LIT_OBJECT pattern
                break
            }
        }
        if (binding == null) return
        val names = ArrayList<String>()
        collectBoundNames(binding, names)
        if (!binding.isToken) validatePattern(patternLiteral(binding) ?: binding, true)
        val dup = firstDuplicate(names)
        if (dup != null) throw ParserException("duplicate binding name '$dup' is not allowed in a catch parameter")
        // QUIRK Q216 (fixed): upstream let a catch body redeclare the parameter.
        // the catch body may not lexically redeclare a parameter (nor `var` it when the parameter is a pattern)
        val body = tryStmt.findImmediateChildren(NodeType.BLOCK).getOrNull(1)
            ?.takeIf { b -> (0 until tryStmt.size).any { tryStmt[it] === b && it > catchIdx } }
        if (body != null) {
            val lexical = ArrayList<String>()
            for (stmt in directStatements(body)) {
                val d = firstNonToken(stmt) ?: continue
                if (d.type == NodeType.VAR_STMT && isLexicalVarStmt(d)) {
                    for (i in 0 until d.size) {
                        if (!d[i].isToken && d[i].type == NodeType.VAR_DECL) collectBindingBoundNames(d[i], lexical)
                    }
                } else if (d.type == NodeType.FN_EXPR) {
                    declarationName(d)?.let { lexical.add(it) }
                }
            }
            for (n in names) if (n in lexical) throw ParserException("identifier '$n' has already been declared")
            if (!binding.isToken) {
                val vars = ArrayList<String>()
                for (stmt in directStatements(body)) collectVarNames(stmt, vars)
                for (n in names) if (n in vars) throw ParserException("identifier '$n' has already been declared")
            }
        }
        if (strict) {
            for (name in names) {
                if (isEvalOrArguments(name)) throw ParserException("'$name' is not a valid binding name in strict mode")
            }
        }
    }

    /** A strict var/let/const declaration may not bind `eval` / `arguments`, also inside a destructuring pattern. */
    private fun checkVarDeclName(varDecl: Node) {
        val names = ArrayList<String>()
        collectBindingBoundNames(varDecl, names)
        for (name in names) {
            if (isEvalOrArguments(name)) throw ParserException("'$name' is not a valid binding name in strict mode")
        }
    }

    /** All case/default clauses of a `switch` share ONE lexical scope (the CaseBlock). */
    private fun checkSwitchCaseBlockRedeclaration(switchStmt: Node, strict: Boolean) {
        val statements = ArrayList<Node>()
        for (i in 0 until switchStmt.size) {
            val ch = switchStmt[i]
            if (!ch.isToken && (ch.type == NodeType.CASE_BLOCK || ch.type == NodeType.DEFAULT_BLOCK)) {
                statements.addAll(directStatements(ch))
            }
        }
        checkScopeRedeclaration(statements, false, strict)
    }

    /**
     * Per-scope redeclaration early errors over a StatementList: LexicallyDeclaredNames must have no
     * duplicates and must not occur in VarDeclaredNames. `let`/`const` always contribute lexical names; a
     * FunctionDeclaration contributes a lexical name in a Block/CaseBlock but a var name at Script /
     * function-body top level ([topLevel]). The only Annex B.3.3 sloppy relaxation: a duplicate bound
     * SOLELY by FunctionDeclarations is legal; the lexical/var clash has no relaxation.
     */
    private fun checkScopeRedeclaration(statements: List<Node>, topLevel: Boolean, strict: Boolean) {
        val lexNames = ArrayList<String>() // LexicallyDeclaredNames, with repeats
        val lexNonFn = HashSet<String>() // those NOT bound by a FunctionDeclaration
        for (stmt in statements) {
            val d = firstNonToken(stmt) ?: continue
            if (d.type == NodeType.VAR_STMT && isLexicalVarStmt(d)) {
                val tmp = ArrayList<String>()
                for (i in 0 until d.size) {
                    val ch = d[i]
                    if (!ch.isToken && ch.type == NodeType.VAR_DECL) collectBindingBoundNames(ch, tmp)
                }
                lexNames.addAll(tmp)
                lexNonFn.addAll(tmp)
            } else if (d.type == NodeType.FN_EXPR && !topLevel) {
                val name = declarationName(d)
                if (name != null) lexNames.add(name) // function-bound: deliberately not in lexNonFn
            }
        }
        if (lexNames.isEmpty()) return // no lexical declarations: no duplicate and no clash possible
        val seen = HashSet<String>()
        for (name in lexNames) {
            if (!seen.add(name)) {
                val onlyFunctions = name !in lexNonFn
                if (strict || !onlyFunctions) throw ParserException("identifier '$name' has already been declared")
            }
        }
        // Lexical names may not also be var-declared anywhere in the scope (vars hoist through nested
        // blocks; at top level a FunctionDeclaration is itself var-scoped).
        val varNames = ArrayList<String>()
        for (stmt in statements) {
            collectVarNames(stmt, varNames)
            if (topLevel) {
                val d = firstNonToken(stmt)
                if (d != null && d.type == NodeType.FN_EXPR) declarationName(d)?.let { varNames.add(it) }
            }
        }
        if (varNames.isEmpty()) return
        val varSet = varNames.toHashSet()
        for (name in lexNames) {
            if (name in varSet) throw ParserException("identifier '$name' has already been declared")
        }
    }

    /**
     * A strict assignment / update may not target `eval` / `arguments`. Only a bare identifier reference is
     * an early error; member targets (`arguments[0] = ...`) are fine.
     */
    private fun checkAssignTargetBinding(lhs: Node?) {
        if (lhs == null) return
        var n = stripExprWrappers(lhs)
        while (n != null && n.type == NodeType.PAREN_EXPR && n.size >= 2) n = stripExprWrappers(n[1])
        if (n != null && n.type == NodeType.REF_EXPR && n.size == 1 && n.first().isToken &&
            n.first().token.type == IDENT && isEvalOrArguments(n.first().text)
        ) {
            throw ParserException("invalid assignment to '${n.first().text}' in strict mode")
        }
    }

    /**
     * Strict-mode early error for a legacy octal (`0755`) or NonOctalDecimal (`08`) integer literal: any
     * NUMBER whose text starts with `0` immediately followed by a decimal digit.
     */
    private fun checkLegacyOctalLiteral(litExpr: Node) {
        if (litExpr.size != 1) return
        val tok = litExpr.first()
        if (!tok.isToken || tok.token.type != NUMBER) return
        val text = tok.text
        if (text.length >= 2 && text[0] == '0' && text[1] in '0'..'9') {
            throw ParserException("octal literals are not allowed in strict mode")
        }
    }

    // QUIRK Q213 (fixed): upstream accepted legacy octal and `\8`/`\9` string escapes in strict code.
    /** Strict mode: no legacy octal (`\01`) or `\8` / `\9` escape in a string literal (§12.9.4.1). */
    private fun checkLegacyOctalEscape(litExpr: Node) {
        if (litExpr.size != 1) return
        val tok = litExpr.first()
        if (!tok.isToken || (tok.token.type != S_STRING && tok.token.type != D_STRING)) return
        val raw = tok.token.rawText
        var i = 0
        while (i < raw.length - 1) {
            if (raw[i] == '\\') {
                val c = raw[i + 1]
                val next = if (i + 2 < raw.length) raw[i + 2] else ' '
                if (c in '1'..'9' || (c == '0' && next in '0'..'9')) {
                    throw ParserException("octal escape sequences are not allowed in strict mode")
                }
                i++
            }
            i++
        }
    }

    /**
     * Spec early errors for rest elements inside an array pattern: the rest element must be the last
     * element, and cannot carry an initializer. Called only when the LIT_ARRAY is in pattern context.
     */
    private fun validateRestElementRules(litArray: Node) {
        var lastArrayElemIdx = -1
        for (i in 0 until litArray.size) {
            val ch = litArray[i]
            if (!ch.isToken && ch.type == NodeType.ARRAY_ELEM) lastArrayElemIdx = i
        }
        for (i in 0 until litArray.size) {
            val ch = litArray[i]
            if (ch.isToken || ch.type != NodeType.ARRAY_ELEM) continue
            if (!hasRestPrefix(ch)) continue
            if (i != lastArrayElemIdx) {
                throw ParserException("invalid destructuring: rest element must be the last binding element")
            }
            if (restHasInitializer(ch)) {
                throw ParserException("invalid destructuring: rest element cannot have an initializer")
            }
        }
    }

    private fun hasRestPrefix(arrayElem: Node): Boolean {
        if (arrayElem.size == 0) return false
        val first = arrayElem.first()
        return first.isToken && first.token.type == DOT_DOT_DOT
    }

    /** For an ARRAY_ELEM that starts with `...`: does the rest target carry a top-level assignment (a default)? */
    private fun restHasInitializer(arrayElem: Node): Boolean {
        var sawDot = false
        for (i in 0 until arrayElem.size) {
            val ch = arrayElem[i]
            if (ch.isToken) {
                if (ch.token.type == DOT_DOT_DOT) sawDot = true
                continue
            }
            if (!sawDot) continue
            var inner: Node = ch
            while (inner.size == 1 &&
                (inner.type == NodeType.EXPR || inner.type == NodeType.EXPR_LIST || inner.type == NodeType.LIT_EXPR)
            ) {
                val next = inner.first()
                if (next.isToken) break
                inner = next
            }
            if (inner.type == NodeType.ASSIGN_EXPR) return true
        }
        return false
    }

    /**
     * Pattern-context propagation, top-down: a LIT_OBJECT / LIT_ARRAY that is a destructuring target
     * distributes pattern context to its element values; the default initializer after `=` in a
     * CoverInitializedName is expression context; parens reset to expression.
     */
    private fun childInPatternContext(parent: Node, i: Int, inPattern: Boolean): Boolean = when (parent.type) {
        // LHS / binding position is at index 0.
        NodeType.ASSIGN_EXPR, NodeType.VAR_DECL -> i == 0
        // Index 0, or index 1 for a rest parameter (`...[a, b]`).
        NodeType.FN_DECL_ARG -> {
            val first = parent.first()
            i == (if (first.isToken && first.token.type == DOT_DOT_DOT) 1 else 0)
        }
        // for-of / for-in LHS: the non-token child immediately preceding OF / IN. Semicolon loops stay false.
        NodeType.FOR_STMT -> {
            var result = false
            for (j in 0 until parent.size) {
                val sib = parent[j]
                if (sib.isToken && (sib.token.type == OF || sib.token.type == IN)) {
                    result = i == j - 1
                    break
                }
            }
            result
        }
        // CatchParameter: the child between the CATCH-introduced L_PAREN and its R_PAREN is a BindingPattern.
        NodeType.TRY_STMT -> {
            var result = false
            for (j in 1 until parent.size) {
                val sib = parent[j]
                if (sib.isToken && sib.token.type == L_PAREN && parent[j - 1].isToken && parent[j - 1].token.type == CATCH) {
                    result = i == j + 1
                    break
                }
            }
            result
        }
        // [key-bits..., (COLON | EQ), value/init]: only the value of a colon form is a pattern; the
        // initializer after `=` is always expression context.
        NodeType.OBJECT_ELEM -> inPattern && !hasCoverInitForm(parent)
        NodeType.ARRAY_ELEM, NodeType.LIT_OBJECT, NodeType.LIT_ARRAY, NodeType.LIT_EXPR, NodeType.EXPR,
        NodeType.EXPR_LIST,
        -> inPattern
        else -> false
    }

    /**
     * Per spec (IsValidSimpleAssignmentTarget / AssignmentTargetType), the LHS of an assignment or update
     * must be an IdentifierReference, a member access (also over a call head), or a top-level object/array
     * literal refined into a pattern. Anything else is a SyntaxError. `f() = 1` is the Annex B web-compat
     * exception in sloppy code; this engine keeps it (`noCallCarveOut` for logical assignment).
     */
    private fun checkSimpleAssignmentTarget(lhs: Node, siteName: String, noCallCarveOut0: Boolean) {
        var n = stripExprWrappers(lhs) ?: return
        val noCallCarveOut = noCallCarveOut0 || curStrict // Annex B `f() = 1` is sloppy-only
        // Top-level Object/Array literal refines into a destructuring pattern.
        if (n.type == NodeType.LIT_EXPR && n.size >= 1) {
            val lit = n.first().type
            if (lit == NodeType.LIT_ARRAY || lit == NodeType.LIT_OBJECT) return
        }
        // Peel layers of parens: a ParenthesizedExpression around an Object/ArrayLiteral does NOT refine to a
        // pattern, so it is invalid; everything else falls through to the simple check.
        while (n.type == NodeType.PAREN_EXPR) {
            // PAREN_EXPR shape: [(, body, )]
            val body = if (n.size >= 2) n[1] else throw ParserException("invalid $siteName")
            if (body.type == NodeType.EXPR_LIST && body.size != 1) throw ParserException("invalid $siteName: comma expression")
            val inner = stripExprWrappers(body) ?: throw ParserException("invalid $siteName")
            if (inner.type == NodeType.LIT_EXPR && inner.size >= 1) {
                val lit = inner.first().type
                if (lit == NodeType.LIT_ARRAY || lit == NodeType.LIT_OBJECT) {
                    throw ParserException("invalid $siteName: parenthesized destructuring pattern")
                }
            }
            n = inner
        }
        when (n.type) {
            NodeType.REF_EXPR -> {
                // REF_EXPR is a single-arg arrow `x => ...` when its first child is an FN_ARROW_EXPR.
                if (n.size >= 1 && !n.first().isToken && n.first().type == NodeType.FN_ARROW_EXPR) {
                    throw ParserException("invalid $siteName: arrow function")
                }
                // `this` lexes as IDENT but the ThisExpression has AssignmentTargetType=invalid.
                if (n.size >= 1 && n.first().isToken && n.first().token.type == IDENT && n.first().text == "this") {
                    throw ParserException("invalid $siteName: this")
                }
            }
            NodeType.REF_DOT_EXPR, NodeType.REF_BRACKET_EXPR -> {}
            NodeType.FN_CALL_EXPR -> if (noCallCarveOut) throw ParserException("invalid $siteName: call expression")
            else -> throw ParserException("invalid $siteName: ${n.type.name} is not a valid assignment target")
        }
    }

    /**
     * True if [node]'s chain subtree contains any `?.` marker. Walks down through chain types only: parens
     * reset the optional-chain scope per spec, but `(a?.b) = 1` and `--(a?.b)` are still parse errors.
     */
    private fun subtreeContainsOptionalChain(node: Node): Boolean {
        var cur: Node? = node
        while (cur != null && (cur.type == NodeType.EXPR || cur.type == NodeType.EXPR_LIST || cur.type == NodeType.PAREN_EXPR)) {
            if (cur.size == 0) return false
            cur = if (cur.type == NodeType.PAREN_EXPR) cur[1] else cur.first()
        }
        while (cur != null) {
            when (cur.type) {
                NodeType.REF_DOT_EXPR -> {
                    val second = if (cur.size > 1) cur[1] else null
                    if (second != null) {
                        if (second.isToken && second.token.type == QUES_DOT) return true
                        if (!second.isToken && second.size > 0) {
                            val firstOfSecond = second.first()
                            if (firstOfSecond.isToken && firstOfSecond.token.type == QUES_DOT) return true
                        }
                    }
                    cur = if (cur.size > 0) cur.first() else null
                }
                NodeType.REF_BRACKET_EXPR, NodeType.FN_CALL_EXPR, NodeType.FN_TAGGED_TEMPLATE_EXPR ->
                    cur = if (cur.size > 0) cur.first() else null
                else -> return false
            }
        }
        return false
    }

    // ==================================================================================================
    // Statements
    // ==================================================================================================

    private fun statement(mandatory: Boolean): Boolean {
        enter(NodeType.STATEMENT)
        val result = ifStmt() ||
            (varStmt(false) && eos()) ||
            (returnStmt() && eos()) ||
            (throwStmt() && eos()) ||
            tryStmt() ||
            forStmt() ||
            whileStmt() ||
            doWhileStmt() ||
            switchStmt() ||
            (breakStmt() && eos()) ||
            (continueStmt() && eos()) ||
            withStmt() ||
            (debuggerStmt() && eos()) ||
            labelledStmt() ||
            fnDecl() || // function declarations don't need eos (ASI)
            block(false) || // block before expr_list: per JS spec, { } at statement position is a block
            (exprList(false) && eos()) ||
            consumeIf(SEMI) // empty statement
        // In error recovery mode, accept incomplete statements if we consumed any tokens
        if (!result && errorRecoveryEnabled && !markerNode().isEmpty()) return exitSoft()
        return exit(result, mandatory)
    }

    private fun isUnescaped(token: Token, word: String): Boolean = token.type == IDENT && !token.hasEscape && isIdentText(token, word)

    /** `with` is out of scope (sloppy-only, no static scope): report it instead of failing on the next token. */
    private fun withStmt(): Boolean {
        if (isUnescaped(peekToken(), "with") && peekAhead(1).type == L_PAREN) error("the with statement is not supported")
        return false
    }

    /** `debugger;` lexes as an identifier: a statement that does nothing. */
    private fun debuggerStmt(): Boolean {
        if (!isUnescaped(peekToken(), "debugger") || peekAhead(1).type == COLON) return false
        consumeNext()
        return true
    }

    private fun eos(): Boolean {
        if (enter(NodeType.EOS, SEMI)) return exit()
        val next = peek()
        // ASI also fires at `}` and end of input, with no LineTerminator needed.
        if (next == R_CURLY || next == EOF || !noLineTerminatorBefore()) return true
        // The statement's tokens are already consumed, so a false here would let the next alternative in
        // statement() parse the rest of the line as part of this statement.
        error(SEMI)
        return true
    }

    private fun exprList(mandatory: Boolean): Boolean {
        // Fast lookahead: skip if the current token can't start an expression
        if (!mandatory && !peekAnyOf(T_EXPR_START)) return false
        enter(NodeType.EXPR_LIST)
        var atLeastOne = false
        while (true) {
            if (expr(-1, false)) atLeastOne = true else break
            if (!consumeIf(COMMA)) break
        }
        return exit(atLeastOne, mandatory)
    }

    private fun ifStmt(): Boolean {
        if (!enter(NodeType.IF_STMT, IF)) return false
        consumeSoft(L_PAREN)
        exprList(true)
        consumeSoft(R_PAREN)
        statement(true)
        if (consumeIf(ELSE)) statement(true)
        return exit()
    }

    private fun varStmt(forLoop: Boolean): Boolean {
        if (!enter(NodeType.VAR_STMT, T_VAR_STMT)) return false
        val requireInit = lastConsumed() == CONST && !forLoop
        if (!varDecl(requireInit)) error(NodeType.VAR_DECL)
        while (consumeIf(COMMA)) {
            if (!varDecl(requireInit)) error(NodeType.VAR_DECL)
        }
        return exit()
    }

    private fun varDecl(requireInit: Boolean): Boolean {
        enter(NodeType.VAR_DECL)
        val hasBinding = litArray() || litObject() || consumeIdentifier()
        if (!hasBinding) return exit(false, false)
        if (consumeIf(EQ)) {
            expr(-1, true)
        } else if (requireInit) {
            error(EQ)
        }
        return exit()
    }

    private fun returnStmt(): Boolean {
        if (!enter(NodeType.RETURN_STMT, RETURN)) return false
        // `return` is a RESTRICTED PRODUCTION: a line terminator after it ends the statement, so
        // `if (x) return` followed by `foo()` on the next line is `return; foo()` and NOT `return foo()`.
        if (!noLineTerminatorBefore()) return exit()
        exprList(false)
        return exit()
    }

    private fun throwStmt(): Boolean {
        if (!enter(NodeType.THROW_STMT, THROW)) return false
        // `throw` is restricted too, and unlike `return` a line terminator after it is an early SyntaxError.
        if (!noLineTerminatorBefore()) {
            error("a line terminator after 'throw' is not allowed — put the expression on the same line")
        }
        exprList(true)
        return exit()
    }

    private fun tryStmt(): Boolean {
        if (!enter(NodeType.TRY_STMT, TRY)) return false
        block(true)
        val hasCatch = consumeIf(CATCH)
        if (hasCatch) {
            // CatchParameter is optional (ES2019); when present a BindingIdentifier or BindingPattern.
            if (consumeIf(L_PAREN)) {
                if (!(litArray() || litObject() || consumeIdentifier())) error(IDENT, L_BRACKET, L_CURLY)
                consumeSoft(R_PAREN)
            }
            block(true)
        }
        if (consumeIf(FINALLY)) {
            block(true)
        } else if (!hasCatch) {
            error("expected $CATCH or $FINALLY")
        }
        return exit()
    }

    private fun forStmt(): Boolean {
        if (!enter(NodeType.FOR_STMT, FOR)) return false
        val token = peekToken()
        if (token.type == IDENT && token.length == 5 && isIdentText(token, "await")) {
            error("`for await` (async iteration) is not supported")
            consumeNext() // recovery mode only: otherwise error() threw
        }
        consumeSoft(L_PAREN)
        val prevNoIn = noIn
        noIn = true
        try {
            if (!(peekIf(SEMI) || varStmt(true) || exprList(false))) error(NodeType.VAR_STMT, NodeType.EXPR)
        } finally {
            noIn = prevNoIn
        }
        if (consumeIf(SEMI)) {
            if (peekIf(SEMI) || exprList(false)) {
                if (consumeIf(SEMI)) {
                    if (!(peekIf(R_PAREN) || exprList(false))) error(NodeType.EXPR)
                } else {
                    error(SEMI)
                }
            } else {
                error(NodeType.EXPR)
            }
        } else if (anyOf(T_FOR_IN_OF)) {
            // QUIRK Q215 (fixed): upstream parsed the for-in right side and the `?` branch under [~In]/AssignmentExpression only.
            // for-in takes a full Expression on the right, for-of an AssignmentExpression
            if (lastConsumed() == IN) exprList(true) else expr(-1, true)
        } else {
            error(SEMI, IN, OF)
        }
        consumeSoft(R_PAREN)
        if (!peekIf(EOF)) statement(true) else error(NodeType.STATEMENT)
        return exit()
    }

    private fun whileStmt(): Boolean {
        if (!enter(NodeType.WHILE_STMT, WHILE)) return false
        consumeSoft(L_PAREN)
        exprList(true)
        consumeSoft(R_PAREN)
        statement(true)
        return exit()
    }

    private fun doWhileStmt(): Boolean {
        if (!enter(NodeType.DO_WHILE_STMT, DO)) return false
        statement(true)
        consumeSoft(WHILE)
        consumeSoft(L_PAREN)
        exprList(true)
        consumeSoft(R_PAREN)
        return exit()
    }

    private fun switchStmt(): Boolean {
        if (!enter(NodeType.SWITCH_STMT, SWITCH)) return false
        consumeSoft(L_PAREN)
        exprList(true)
        consumeSoft(R_PAREN)
        consumeSoft(L_CURLY)
        // CaseClauses and the DefaultClause interleave freely; at-most-one `default` is an early error.
        while (true) {
            if (peekIf(R_CURLY) || peekIf(EOF)) break
            if (!caseBlock() && !defaultBlock()) {
                if (errorRecoveryEnabled) {
                    error("invalid case block")
                    recoverTo(R_CURLY, CASE, DEFAULT, EOF)
                    continue
                }
                break
            }
        }
        consumeSoft(R_CURLY)
        return exit()
    }

    private fun caseBlock(): Boolean {
        if (!enter(NodeType.CASE_BLOCK, CASE)) return false
        expr(-1, true)
        consumeSoft(COLON)
        caseStatements("cannot parse statement in case block")
        return exit()
    }

    private fun defaultBlock(): Boolean {
        if (!enter(NodeType.DEFAULT_BLOCK, DEFAULT)) return false
        consumeSoft(COLON)
        caseStatements("cannot parse statement in default block")
        return exit()
    }

    private fun caseStatements(message: String) {
        while (true) {
            if (peekIf(CASE) || peekIf(DEFAULT) || peekIf(R_CURLY) || peekIf(EOF)) break
            if (!statement(false)) {
                if (errorRecoveryEnabled) {
                    error(message)
                    recoverTo(CASE, DEFAULT, R_CURLY, SEMI, EOF)
                    continue
                }
                break
            }
        }
    }

    private fun breakStmt(): Boolean {
        if (!enter(NodeType.BREAK_STMT, BREAK)) return false
        labelRef()
        return exit()
    }

    private fun continueStmt(): Boolean {
        if (!enter(NodeType.CONTINUE_STMT, CONTINUE)) return false
        labelRef()
        return exit()
    }

    /**
     * The optional label of a `break` / `continue`. A restricted production: a LineTerminator before the
     * identifier ends the statement, so `break\nfoo` is `break; foo;`.
     */
    private fun labelRef() {
        if (peekIf(IDENT) && noLineTerminatorBefore()) {
            consumeNext()
            checkIdentifier(lastConsumedToken())
            sawLabel = true
        }
    }

    /**
     * `LabelIdentifier : Statement` (§14.13). Recognised only at statement position and only on the
     * two-token `IDENT :` shape, so object literals, ternaries and `case x:` are untouched.
     */
    private fun labelledStmt(): Boolean {
        if (peek() != IDENT || peekAhead(1).type != COLON) return false
        enter(NodeType.LABELLED_STMT, IDENT)
        checkIdentifier(lastConsumedToken())
        sawLabel = true
        consumeSoft(COLON)
        statement(true)
        return exit()
    }

    private fun deleteExpr(): Boolean {
        if (!enter(NodeType.DELETE_EXPR, DELETE)) return false
        expr(13, true)
        return exit()
    }

    private fun block(mandatory: Boolean): Boolean {
        if (!enter(NodeType.BLOCK, L_CURLY)) {
            if (mandatory) {
                // In recovery mode, create an empty block node
                if (errorRecoveryEnabled) {
                    enter(NodeType.BLOCK)
                    error(L_CURLY)
                    return exitSoft()
                }
                error(NodeType.BLOCK)
            }
            return false
        }
        while (true) {
            if (peekIf(R_CURLY) || peekIf(EOF)) break
            if (!statement(false)) {
                // In recovery mode, skip unparseable content
                if (errorRecoveryEnabled) {
                    error("cannot parse statement in block")
                    recoverTo(R_CURLY, SEMI, EOF)
                    if (peekIf(SEMI)) consumeNext()
                    continue
                }
                break
            }
        }
        consumeSoft(R_CURLY)
        return exit()
    }

    // ==================================================================================================
    // Expressions
    // ==================================================================================================

    private fun expr(priority: Int, mandatory: Boolean): Boolean {
        // Fast lookahead: skip if the current token can't start an expression
        if (!mandatory && !peekAnyOf(T_EXPR_START)) return false
        enter(NodeType.EXPR)
        rejectContextualKeywords()
        val result = refExpr() || // also handles single-arg arrow functions without parentheses
            litExpr() ||
            fnExpr() ||
            unsupportedKeywordExpr() ||
            fnArrowExpr() ||
            parenExpr() ||
            unaryExpr() ||
            mathPreExpr() ||
            newExpr() ||
            typeofExpr() ||
            deleteExpr()
        if (result) exprRhs(priority)
        if (!result && mandatory && errorRecoveryEnabled) {
            // In recovery mode, create an ERROR node for the missing expression
            enter(NodeType.ERROR)
            error(NodeType.EXPR)
            exit()
            return exit(true, false) // true to continue parsing
        }
        return exit(result, mandatory)
    }

    private fun exprRhs(priority: Int) {
        while (true) {
            if (priority < 0 && enter(NodeType.ASSIGN_EXPR, T_ASSIGN_EXPR)) {
                expr(-1, true)
                exit(Shift.RIGHT)
            } else if (priority < 1 && enter(NodeType.LOGIC_TERN_EXPR, QUES)) {
                val prevNoIn = noIn
                noIn = false // the middle branch is an AssignmentExpression[+In]
                try {
                    expr(-1, true)
                } finally {
                    noIn = prevNoIn
                }
                consumeSoft(COLON)
                expr(-1, true)
                exit(Shift.RIGHT)
            } else if (priority < 2 && enter(NodeType.LOGIC_AND_EXPR, PIPE_PIPE)) {
                expr(2, true)
                exit(Shift.LEFT)
            } else if (priority < 2 && enter(NodeType.LOGIC_NULLISH_EXPR, QUES_QUES)) {
                expr(2, true)
                exit(Shift.LEFT)
            } else if (priority < 3 && enter(NodeType.LOGIC_AND_EXPR, AMP_AMP)) {
                expr(3, true)
                exit(Shift.LEFT)
            } else if (priority < 4 && enter(NodeType.LOGIC_BIT_EXPR, PIPE)) {
                expr(4, true)
                exit(Shift.LEFT)
            } else if (priority < 5 && enter(NodeType.LOGIC_BIT_EXPR, CARET)) {
                expr(5, true)
                exit(Shift.LEFT)
            } else if (priority < 6 && enter(NodeType.LOGIC_BIT_EXPR, AMP)) {
                expr(6, true)
                exit(Shift.LEFT)
            } else if (priority < 7 && enter(NodeType.LOGIC_EXPR, T_LOGIC_EQ_EXPR)) {
                expr(7, true)
                exit(Shift.LEFT)
            } else if (priority < 8 && enter(NodeType.LOGIC_EXPR, T_LOGIC_CMP_EXPR)) {
                expr(8, true)
                exit(Shift.LEFT)
            } else if (priority < 9 && enter(NodeType.LOGIC_BIT_EXPR, T_LOGIC_SHIFT_EXPR)) {
                expr(9, true)
                exit(Shift.LEFT)
            } else if (priority < 10 && enter(NodeType.MATH_ADD_EXPR, T_MATH_ADD_EXPR)) {
                expr(10, true)
                exit(Shift.LEFT)
            } else if (priority < 11 && enter(NodeType.MATH_MUL_EXPR, T_MATH_MUL_EXPR)) {
                expr(11, true)
                exit(Shift.LEFT)
            } else if (priority < 12 && peekIf(STAR_STAR)) {
                do {
                    enter(NodeType.MATH_EXP_EXPR)
                    consumeNext()
                    expr(12, true)
                    exit(Shift.RIGHT)
                } while (peekIf(STAR_STAR))
            } else if (enter(NodeType.FN_CALL_EXPR, L_PAREN)) {
                fnCallArgs()
                consumeSoft(R_PAREN)
                exit(Shift.LEFT)
                // new binds to the first call expression only: new Foo().bar() is (new Foo()).bar()
                if (isCallerType(NodeType.NEW_EXPR)) break
            } else if (peekIf(BACKTICK)) {
                // tagged template: FN_TAGGED_TEMPLATE_EXPR -> [<callable>, LIT_TEMPLATE]
                enter(NodeType.FN_TAGGED_TEMPLATE_EXPR)
                litTemplate(tagged = true)
                exit(Shift.LEFT)
            } else if (enter(NodeType.REF_DOT_EXPR, T_REF_DOT_EXPR)) {
                val dotType = lastConsumed()
                if (dotType == QUES_DOT) sawOptionalChain = true
                // allow reserved words as property accessors
                val dotNext = peek()
                if (dotNext == IDENT || dotNext.keyword) {
                    consumeNext()
                } else if (dotType == QUES_DOT) {
                    // Parse only the immediate `?.[expr]` or `?.(args)` step. Subsequent postfix ops chain at
                    // the outer exprRhs level, producing a flat left-recursive AST.
                    if (dotNext == L_BRACKET) {
                        enter(NodeType.REF_BRACKET_EXPR, L_BRACKET)
                        expr(-1, true)
                        consumeSoft(R_BRACKET)
                        exit(Shift.LEFT)
                    } else if (dotNext == L_PAREN) {
                        enter(NodeType.FN_CALL_EXPR, L_PAREN)
                        fnCallArgs()
                        consumeSoft(R_PAREN)
                        exit(Shift.LEFT)
                    } else {
                        error(L_BRACKET, L_PAREN)
                    }
                } else {
                    error(IDENT)
                }
                exit(Shift.LEFT)
            } else if (enter(NodeType.REF_BRACKET_EXPR, L_BRACKET)) {
                expr(-1, true)
                consumeSoft(R_BRACKET)
                exit(Shift.LEFT)
            } else if (peekAnyOf(T_MATH_POST_EXPR)) {
                // ES 13.4: no LineTerminator before a postfix `++`/`--`: after one, ASI makes it the prefix
                // operator of the next statement
                if (!noLineTerminatorBefore()) break
                enter(NodeType.MATH_POST_EXPR, T_MATH_POST_EXPR)
                exit(Shift.LEFT)
            } else if (priority < 8 && enter(NodeType.INSTANCEOF_EXPR, INSTANCEOF)) {
                expr(8, true)
                exit(Shift.LEFT)
            } else if (priority < 8 && !noIn && enter(NodeType.IN_EXPR, IN)) {
                // relational `key in obj`; the for-stmt parser checks T_FOR_IN_OF before entering expression
                // land for `for (var x in y)`, so consuming IN here doesn't affect that path.
                expr(8, true)
                exit(Shift.LEFT)
            } else {
                break
            }
        }
    }

    /**
     * `async` / `await` / `yield` lex as plain IDENT (so `var async = 1`, `{async: 1}`, `a.async`,
     * `var await = 5` keep working in script code). Their operator forms are out of scope: where one is
     * recognizable, say so instead of failing on the following token.
     */
    private fun rejectContextualKeywords() {
        val token = peekToken()
        if (token.type != IDENT || token.length != 5) return
        val c0 = sourceText[token.pos]
        if (c0 != 'a' && c0 != 'y') return
        val next = peekAhead(1)
        when {
            isIdentText(token, "async") -> {
                if (BaseParser.lineTerminatorFollows(token)) return // `async` is an identifier here
                val asyncFn = next.type == FUNCTION
                val arrow = (next.type == IDENT && peekAhead(2).type == EQ_GT) ||
                    (next.type == L_PAREN && looksLikeArrowFunction(position + 1))
                if (asyncFn) error("async functions are not supported")
                if (arrow) error("async arrow functions are not supported")
            }
            isIdentText(token, "await") ->
                if (operatorOperandFollows(token, next)) error("await is not supported (no async functions or modules)")
            isIdentText(token, "yield") ->
                if (operatorOperandFollows(token, next)) error("yield is not supported (no generators)")
        }
    }

    /** True if [next] starts an operand on the same line as [token]: `await x`, `yield 1`, ... (no valid identifier use). */
    private fun operatorOperandFollows(token: Token, next: Token): Boolean =
        next.type in T_OPERAND_AFTER_KEYWORD && !BaseParser.lineTerminatorFollows(token)

    /** ES 15.3: `ArrowParameters [no LineTerminator here] =>`: no ASI can repair it. */
    private fun lineTerminatorBeforeArrowIsAnError() {
        if (peekIf(EQ_GT) && !noLineTerminatorBefore()) {
            error("a line terminator before '=>' is not allowed — put '=>' on the same line as the parameters")
        }
    }

    /** consumeIf(IDENT) at a BindingIdentifier / LabelIdentifier / IdentifierReference. */
    private fun consumeIdentifier(): Boolean {
        if (!consumeIf(IDENT)) return false
        checkIdentifier(lastConsumedToken())
        return true
    }

    /**
     * §13.1.1: an identifier is never a ReservedWord spelled with escapes; words reserved only in strict
     * code are recorded for the early-error walk (strictness is not known yet).
     */
    private fun checkIdentifier(token: Token, allowThis: Boolean = false) {
        // the common case, no escape: compare the raw spelling and extract no text
        val name = if (token.hasEscape) token.text else null
        // QUIRK Q209 (fixed): upstream lexes `this`, `enum`, `debugger`, ... as plain identifiers and accepted
        // them as binding names and references.
        if (name == null && sourceText[token.pos].let { it == 't' || it == 'e' || it == 'd' || it == 'w' || it == 'i' }) {
            val raw = token.rawText
            if (raw in JsLexer.RESERVED_WORDS && !(allowThis && raw == "this")) error("'$raw' is a reserved word")
        }
        if (name != null && name in JsLexer.RESERVED_WORDS) error("keyword '$name' must not contain escape sequences")
        val first = if (name == null) sourceText[token.pos] else name[0]
        if (first != 'i' && first != 'l' && first != 'p' && first != 's' && first != 'y') return
        for (word in STRICT_RESERVED) {
            if (if (name == null) isIdentText(token, word) else name == word) {
                (strictReservedIdents ?: HashSet<Int>().also { strictReservedIdents = it }).add(token.index)
                return
            }
        }
    }

    private fun lastConsumedToken(): Token = markerNode().last().token

    /** The token just consumed is an IDENT spelled exactly [text]: a contextual keyword has no escaped form. */
    private fun lastConsumedIs(text: String): Boolean {
        val token = lastConsumedToken()
        return token.type == IDENT && isIdentText(token, text)
    }

    /** True if [token] is an unescaped IDENT spelling exactly [text] (compares against the source, no allocation). */
    private fun isIdentText(token: Token, text: String): Boolean {
        if (token.length != text.length) return false
        for (i in text.indices) if (sourceText[token.pos + i] != text[i]) return false
        return true
    }

    /** The primary token [offset] positions ahead of the cursor; [Token.EMPTY] (an EOF) past the end. */
    private fun peekAhead(offset: Int): Token = tokens.getOrElse(position + offset) { Token.EMPTY }

    private fun fnBody(): Boolean = block(true)

    /** An arrow-function body: a block or a concise expression. */
    private fun fnBodyOrExpr(): Boolean = block(false) || expr(-1, false)

    private fun fnArrowExpr(): Boolean {
        // Fast lookahead: avoids creating nodes that will be discarded on backtrack
        if (!looksLikeArrowFunction(position)) return false
        enter(NodeType.FN_ARROW_EXPR)
        // what started out looking like arrow function args may not be (e.g. "(function(){})"), so
        // fnDeclArgs() re-winds and parenExpr() is next in line in expr() to handle it
        if (fnDeclArgs()) {
            lineTerminatorBeforeArrowIsAnError()
            if (consumeIf(EQ_GT)) {
                if (fnBodyOrExpr()) return exit()
                error(NodeType.BLOCK, NodeType.EXPR)
            }
        }
        return exit(false, false)
    }

    /** Lookahead for an arrow function `(...) =>`, from token index [start], which must be a `(`. */
    private fun looksLikeArrowFunction(start: Int): Boolean {
        if (start >= tokens.size || tokens[start].type != L_PAREN) return false
        // Track both () and {} depth so destructured object params (`({a}) =>`) and default expressions
        // containing braces don't trip the early bail. A top-level SEMI is a hard bail.
        var parenDepth = 0
        var curlyDepth = 0
        val size = tokens.size
        for (i in start until size) {
            when (tokens[i].type) {
                L_PAREN -> parenDepth++
                R_PAREN -> if (--parenDepth == 0 && curlyDepth == 0) {
                    return i + 1 < size && tokens[i + 1].type == EQ_GT
                }
                L_CURLY -> curlyDepth++
                R_CURLY -> curlyDepth--
                EOF -> return false
                SEMI -> if (curlyDepth == 0) return false
                else -> {}
            }
        }
        return false
    }

    // ES 15.2: a FunctionDeclaration needs a BindingIdentifier; only `export default` (modules, out of
    // scope) may omit it.
    private fun fnDecl(): Boolean {
        if (peek() != FUNCTION) return false
        val nameAt = if (peekAhead(1).type == STAR) 2 else 1
        if (peekAhead(nameAt).type == L_PAREN) {
            if (leadingFunctionExpression && position == 0) return false // statement() falls through to an expression
            error("a function declaration requires a name")
        }
        return fnExpr()
    }

    private fun fnExpr(): Boolean {
        if (!enter(NodeType.FN_EXPR, FUNCTION)) return false
        if (peekIf(STAR)) {
            error("generator functions are not supported")
            consumeNext() // recovery mode only
        }
        consumeIdentifier()
        fnDeclArgs()
        fnBody()
        return exit()
    }

    private fun fnDeclArgs(): Boolean {
        if (!enter(NodeType.FN_DECL_ARGS, L_PAREN)) return false
        var hasParams = false
        while (true) {
            if (peekIf(R_PAREN) || peekIf(EOF)) break
            if (!fnDeclArg()) {
                if (errorRecoveryEnabled && hasParams) {
                    // Only error/recover after at least one param: if the first fails, this might be a
                    // paren expr, not arrow fn args
                    error("invalid function parameter")
                    recoverTo(R_PAREN, COMMA, EOF)
                    continue
                }
                break
            }
            hasParams = true
        }
        return exit(consumeIf(R_PAREN), false)
    }

    private fun fnDeclArg(): Boolean {
        enter(NodeType.FN_DECL_ARG)
        if (consumeIf(DOT_DOT_DOT)) {
            // BindingRestElement -> BindingIdentifier | BindingPattern (`...[a, b]`)
            if (!(consumeIdentifier() || litArray() || litObject())) error(IDENT, L_BRACKET, L_CURLY)
            if (!peekIf(R_PAREN)) error(R_PAREN)
            return exit()
        }
        var result = consumeIdentifier() || litArray() || litObject()
        if (result && consumeIf(EQ)) expr(-1, true)
        result = result && (consumeIf(COMMA) || peekIf(R_PAREN))
        return exit(result, false)
    }

    private fun fnCallArgs() {
        enter(NodeType.FN_CALL_ARGS)
        while (true) {
            if (peekIf(R_PAREN) || peekIf(EOF)) break
            if (!fnCallArg()) {
                if (errorRecoveryEnabled) {
                    error("invalid function argument")
                    recoverTo(R_PAREN, COMMA, EOF)
                    continue
                }
                break
            }
        }
        exit()
    }

    private fun fnCallArg(): Boolean {
        enter(NodeType.FN_CALL_ARG)
        consumeIf(DOT_DOT_DOT)
        var result = expr(-1, false)
        result = result && (consumeIf(COMMA) || peekIf(R_PAREN))
        return exit(result, false)
    }

    private fun newExpr(): Boolean {
        if (!enter(NodeType.NEW_EXPR, NEW)) return false
        if (peekIf(DOT)) error("new.target is not supported")
        expr(13, true)
        return exit()
    }

    /** `class` and `super` are out of scope: consume the keyword into an ERROR node (recovery mode) after reporting. */
    private fun unsupportedKeywordExpr(): Boolean {
        val what = when (peek()) {
            CLASS -> "class declarations and expressions are not supported"
            SUPER -> "super is not supported"
            else -> return false
        }
        error(what)
        enter(NodeType.ERROR)
        consumeNext()
        return exit()
    }

    private fun typeofExpr(): Boolean {
        if (!enter(NodeType.TYPEOF_EXPR, TYPEOF)) return false
        expr(13, true)
        return exit()
    }

    private fun refExpr(): Boolean {
        if (!enter(NodeType.REF_EXPR, IDENT)) return false
        val token = lastConsumedToken()
        if (!token.hasEscape && (isIdentText(token, "import") || isIdentText(token, "export"))) {
            error("modules (import/export) are not supported")
        }
        checkIdentifier(token, allowThis = true)
        lineTerminatorBeforeArrowIsAnError()
        if (enter(NodeType.FN_ARROW_EXPR, EQ_GT)) {
            if (fnBodyOrExpr()) {
                exit(Shift.LEFT) // change the node type
            } else {
                error(NodeType.BLOCK, NodeType.EXPR)
            }
        }
        return exit()
    }

    private fun litExpr(): Boolean {
        // Fast lookahead: skip if the current token can't start a literal
        if (!peekAnyOf(T_LIT_EXPR_START)) return false
        enter(NodeType.LIT_EXPR)
        val result = anyOf(T_LIT_EXPR) || litObject() || litArray() || litTemplate(tagged = false) || litRegex()
        return exit(result, false)
    }

    private fun litTemplate(tagged: Boolean): Boolean {
        if (!enter(NodeType.LIT_TEMPLATE, BACKTICK)) return false
        while (true) {
            if (peek() == EOF) { // unbalanced backticks
                error(BACKTICK)
                break
            }
            if (consumeIf(BACKTICK)) break
            val token = peekToken()
            if (token.type == T_STRING) {
                // An untagged template with an escape that has no cooked value is a SyntaxError; a tagged one
                // gets `undefined` as the cooked string.
                if (!tagged && JsLexer.cookTemplate(token.rawText) == null) {
                    errorAt(token, "invalid escape sequence in template literal")
                }
                consumeNext()
            } else if (consumeIf(DOLLAR_L_CURLY)) {
                // QUIRK Q206 (fixed): upstream took `${}` (no expression) and a single AssignmentExpression,
                // so `${a, b}` failed; a placeholder holds a full, mandatory Expression.
                exprList(true)
                consumeSoft(R_CURLY)
            }
        }
        return exit()
    }

    private fun unaryExpr(): Boolean {
        if (!enter(NodeType.UNARY_EXPR, T_UNARY_EXPR)) return false
        expr(13, true)
        return exit()
    }

    private fun mathPreExpr(): Boolean {
        if (!enter(NodeType.MATH_PRE_EXPR, T_MATH_PRE_EXPR)) return false
        if (!(expr(13, false) || consumeIf(NUMBER))) error(NodeType.EXPR)
        return exit()
    }

    private fun litObject(): Boolean {
        if (!enter(NodeType.LIT_OBJECT, L_CURLY)) return false
        // Same NoIn reset as parenExpr: `for (var x = {k: a in b}; ...)` nests `in` as relational.
        val prevNoIn = noIn
        noIn = false
        try {
            var hasElements = false
            while (true) {
                if (peekIf(R_CURLY) || peekIf(EOF)) break
                if (!objectElem()) {
                    if (errorRecoveryEnabled && hasElements) {
                        // Only error/recover after at least one element: if the first fails, this might be a block
                        error("invalid object element")
                        recoverTo(R_CURLY, COMMA, EOF)
                        continue
                    }
                    break
                }
                hasElements = true
            }
            return exit(consumeIf(R_CURLY), false)
        } finally {
            noIn = prevNoIn
        }
    }

    private fun objectElem(): Boolean {
        if (!enter(NodeType.OBJECT_ELEM, T_OBJECT_ELEM)) return false
        if (!sawProtoKey && isProtoKeyText(lastConsumed(), lastConsumedText())) {
            sawProtoKey = true // coarse gate; isProtoSetter decides the exact form later
        }
        // generator shorthand method `*name() {}`: out of scope
        if (lastConsumed() == STAR) {
            error("generator methods are not supported")
            return objectMethodElem()
        }
        // getter/setter `get name() {}` / `set name(v) {}`: `get`/`set` is an accessor keyword only when
        // followed by a property-name token; otherwise {get}, {get: 1}, {get() {}} stay regular entries.
        if ((lastConsumedIs("get") || lastConsumedIs("set")) && peekAnyOf(T_ACCESSOR_KEY_START)) {
            return objectMethodElem()
        }
        // `async name() {}`: out of scope; `async` is a modifier only when a name follows on the same line
        if (lastConsumedIs("async") && peekAnyOf(T_ACCESSOR_KEY_START) &&
            !BaseParser.lineTerminatorFollows(lastConsumedToken())
        ) {
            error("async methods are not supported")
            return objectMethodElem()
        }
        // computed key `[expr]: value` or `[expr](args) { body }`
        if (lastConsumed() == L_BRACKET) {
            expr(-1, true)
            if (!consumeIf(R_BRACKET)) {
                error(R_BRACKET)
                return exit(false, false)
            }
        }
        if (consumeIf(EQ)) expr(-1, true) // var / assignment destructuring
        // shorthand method `foo(args) { body }`: detected after the key token is consumed
        if (peekIf(L_PAREN)) {
            enter(NodeType.FN_EXPR)
            fnDeclArgs()
            fnBody()
            exit()
            if (!(consumeIf(COMMA) || peekIf(R_CURLY))) error(COMMA, R_CURLY)
            return exit()
        }
        if (consumeIf(COMMA) || peekIf(R_CURLY)) { // enhanced object literals
            val key = markerNode().first().token
            if (key.type == IDENT) {
                checkIdentifier(key) // shorthand: the key is also an IdentifierReference
            } else if (key.type.keyword && key.type != LET && key.type != OF) {
                error("'${key.text}' is a reserved word")
            } else if (!key.type.keyword) {
                error("invalid shorthand property: only an identifier may omit its value")
            }
            return exit()
        }
        var spread = false
        if (!consumeIf(COLON)) {
            if (lastConsumed() == DOT_DOT_DOT) { // spread: {...AssignmentExpression}
                spread = true
                expr(-1, true)
            } else {
                return exit(false, false) // could be a block
            }
        }
        if (!spread) expr(-1, true)
        if (!(consumeIf(COMMA) || peekIf(R_CURLY))) error(COMMA, R_CURLY)
        return exit()
    }

    /**
     * The tail of an object-literal accessor member (`get` / `set` already consumed): the property name (a
     * single name token or a computed `[expr]`), then the method body as a synthetic FN_EXPR, then the
     * element separator. The OBJECT_ELEM node is on the stack.
     */
    private fun objectMethodElem(): Boolean {
        if (consumeIf(L_BRACKET)) {
            expr(-1, true)
            if (!consumeIf(R_BRACKET)) {
                error(R_BRACKET)
                return exit(false, false)
            }
        } else if (!anyOf(T_ACCESSOR_KEY_START)) {
            error(IDENT, S_STRING)
            return exit(false, false)
        }
        enter(NodeType.FN_EXPR)
        fnDeclArgs()
        fnBody()
        exit()
        if (!(consumeIf(COMMA) || peekIf(R_CURLY))) error(COMMA, R_CURLY)
        return exit()
    }

    private fun litArray(): Boolean {
        if (!enter(NodeType.LIT_ARRAY, L_BRACKET)) return false
        val prevNoIn = noIn
        noIn = false
        try {
            while (true) {
                if (peekIf(R_BRACKET) || peekIf(EOF)) break
                if (!arrayElem()) {
                    if (errorRecoveryEnabled) {
                        error("invalid array element")
                        recoverTo(R_BRACKET, COMMA, EOF)
                        continue
                    }
                    break
                }
            }
            consumeSoft(R_BRACKET)
            return exit()
        } finally {
            noIn = prevNoIn
        }
    }

    private fun arrayElem(): Boolean {
        enter(NodeType.ARRAY_ELEM)
        consumeIf(DOT_DOT_DOT) // spread operator
        expr(-1, false) // optional for sparse array
        if (!(consumeIf(COMMA) || peekIf(R_BRACKET) || peekIf(EOF))) error(COMMA, R_BRACKET)
        return exit()
    }

    private fun litRegex(): Boolean {
        if (!enter(NodeType.LIT_REGEX, REGEX)) return false
        return exit()
    }

    private fun parenExpr(): Boolean {
        if (!enter(NodeType.PAREN_EXPR, L_PAREN)) return false
        // Parens reset the no-in restriction: `for (var x = (a in b); ...)` is a relational `in`.
        val prevNoIn = noIn
        noIn = false
        try {
            exprList(true)
        } finally {
            noIn = prevNoIn
        }
        consumeSoft(R_PAREN)
        return exit()
    }

    companion object {
        private val T_VAR_STMT = tokenSetOf(VAR, CONST, LET)
        private val T_ASSIGN_EXPR = tokenSetOf(
            EQ, PLUS_EQ, MINUS_EQ, STAR_EQ, SLASH_EQ, PERCENT_EQ, STAR_STAR_EQ, GT_GT_EQ, LT_LT_EQ, GT_GT_GT_EQ,
            AMP_EQ, PIPE_EQ, CARET_EQ, PIPE_PIPE_EQ, AMP_AMP_EQ, QUES_QUES_EQ,
        )
        private val T_LOGIC_EQ_EXPR = tokenSetOf(EQ_EQ_EQ, NOT_EQ_EQ, EQ_EQ, NOT_EQ)
        private val T_LOGIC_CMP_EXPR = tokenSetOf(LT, GT, LT_EQ, GT_EQ)
        private val T_LOGIC_SHIFT_EXPR = tokenSetOf(GT_GT, LT_LT, GT_GT_GT)
        private val T_MATH_ADD_EXPR = tokenSetOf(PLUS, MINUS)
        private val T_MATH_MUL_EXPR = tokenSetOf(STAR, SLASH, PERCENT)
        private val T_REF_DOT_EXPR = tokenSetOf(DOT, QUES_DOT)
        private val T_MATH_POST_EXPR = tokenSetOf(PLUS_PLUS, MINUS_MINUS)
        private val T_UNARY_EXPR = tokenSetOf(NOT, TILDE, VOID)
        private val T_MATH_PRE_EXPR = tokenSetOf(PLUS_PLUS, MINUS_MINUS, MINUS, PLUS)

        // PropertyName is an IdentifierName (identifier OR any reserved word) plus string/numeric literals,
        // a computed-key bracket and spread. STAR only so `*name() {}` gets a clear "not supported" error.
        private val T_OBJECT_ELEM = tokenSetOf(
            IDENT, S_STRING, D_STRING, NUMBER, DOT_DOT_DOT, L_BRACKET, STAR,
            *TokenType.entries.filter { it.keyword }.toTypedArray(),
        )
        private val T_ACCESSOR_KEY_START = tokenSetOf(
            IDENT, S_STRING, D_STRING, NUMBER, L_BRACKET,
            *TokenType.entries.filter { it.keyword }.toTypedArray(),
        )
        private val T_LIT_EXPR = tokenSetOf(S_STRING, D_STRING, NUMBER, TRUE, FALSE, NULL)
        private val T_FOR_IN_OF = tokenSetOf(IN, OF)

        // Lookahead sets. CLASS and SUPER start an expression only to be rejected with a clear message.
        private val T_EXPR_START = tokenSetOf(
            IDENT, S_STRING, D_STRING, NUMBER, TRUE, FALSE, NULL, // literals & ref
            L_CURLY, L_BRACKET, BACKTICK, REGEX, // compound literals
            FUNCTION, CLASS, SUPER, L_PAREN, NEW, TYPEOF, VOID, DELETE, // keywords & grouping
            NOT, TILDE, PLUS_PLUS, MINUS_MINUS, MINUS, PLUS, // unary operators
        )
        private val T_LIT_EXPR_START = tokenSetOf(
            S_STRING, D_STRING, NUMBER, TRUE, FALSE, NULL, // simple literals
            L_CURLY, L_BRACKET, BACKTICK, REGEX, // compound literals
        )

        // Tokens that make `await x` / `yield x` unambiguously an operator use: none can follow an identifier.
        private val T_OPERAND_AFTER_KEYWORD = tokenSetOf(
            IDENT, S_STRING, D_STRING, NUMBER, TRUE, FALSE, NULL, FUNCTION, NEW, TYPEOF, VOID, DELETE, NOT, TILDE,
            CLASS, SUPER,
        )

        private val STRICT_RESERVED = arrayOf(
            "implements", "interface", "let", "package", "private", "protected", "public", "static", "yield",
        )

        // Recovery points for statements
        private val STMT_RECOVERY = arrayOf(
            IF, FOR, WHILE, DO, SWITCH, TRY, RETURN, THROW, BREAK, CONTINUE,
            VAR, LET, CONST, FUNCTION, L_CURLY, R_CURLY, SEMI, EOF,
        )

        private const val PROTO_KEY = "__proto__"

        private fun isEvalOrArguments(s: String): Boolean = s == "eval" || s == "arguments"

        /**
         * True if an OBJECT_ELEM is the B.3.1 proto-setter form: a plain `__proto__` key (identifier or
         * string literal) followed by `:`. Shorthand, computed keys, methods, accessors and spread stay
         * ordinary own properties. Shared with the interpreter's object-literal evaluation so the early error
         * and the evaluation agree on one definition.
         */
        fun isProtoSetter(elem: Node): Boolean {
            if (elem.size < 3 || !elem[1].isToken || elem[1].token.type != COLON) return false
            val key = elem.first()
            if (!key.isToken) return false
            return isProtoKeyText(key.token.type, key.text)
        }

        /** `__proto__` spelled as an identifier or a quoted string key: the two spellings B.3.1 treats alike. */
        private fun isProtoKeyText(type: TokenType, text: String): Boolean {
            if (type == IDENT) return text == PROTO_KEY
            if ((type != S_STRING && type != D_STRING) || text.length < 2) return false
            // B.3.1 compares the StringValue, so escaped spellings ("__proto__") count
            return JsLexer.unescapeStringLiteral(text.substring(1, text.length - 1)) == PROTO_KEY
        }

        /**
         * True if a VAR_STMT's leading keyword token is `let` / `const` (a LexicalDeclaration) rather than
         * `var`. Sloppy-mode subtlety: `let` is not reserved, so `let` followed by a LineTerminator is the
         * identifier `let` as an ExpressionStatement (`if (x) let\n y = 1` is `let; y = 1`); `const` has no
         * such escape.
         */
        private fun isLexicalVarStmt(varStmt: Node): Boolean {
            for (i in 0 until varStmt.size) {
                val child = varStmt[i]
                if (child.isToken) {
                    val tt = child.token.type
                    if (tt == CONST) return true
                    return tt == LET && !BaseParser.lineTerminatorFollows(child.token)
                }
            }
            return false
        }

        /**
         * LexicallyDeclaredNames of the `let` / `const` declarations among a scope's direct STATEMENT
         * children: the names the runtime instantiates uninitialized (TDZ) on entry to a Block, CaseBlock
         * clause, function body or Script. Appends each name to [names] and, in parallel, whether it is a
         * `const` to [consts]. FunctionDeclarations are left out (bound by hoisting). Same predicates as the
         * redeclaration early error, so the two never disagree on what a scope declares.
         */
        fun lexicalDeclarations(scope: Node, names: MutableList<String>, consts: MutableList<Boolean>) {
            for (i in 0 until scope.size) {
                val stmt = scope[i]
                if (stmt.isToken || stmt.type != NodeType.STATEMENT) continue
                val d = firstNonToken(stmt) ?: continue
                if (d.type == NodeType.VAR_STMT && isLexicalVarStmt(d)) {
                    val before = names.size
                    for (j in 0 until d.size) {
                        val ch = d[j]
                        if (!ch.isToken && ch.type == NodeType.VAR_DECL) collectBindingBoundNames(ch, names)
                    }
                    val isConst = d.firstToken.type == CONST
                    for (j in before until names.size) consts.add(isConst)
                }
            }
        }

        /**
         * BoundNames of one VAR_DECL (or FN_DECL_ARG): the binding target before any initializer, a simple
         * identifier or every identifier a destructuring pattern binds.
         */
        fun boundNames(declarator: Node, out: MutableList<String>) = collectBindingBoundNames(declarator, out)

        /** Scans a PROGRAM / BLOCK's leading directive prologue for an unescaped `"use strict"` / `'use strict'`. */
        private fun hasUseStrictPrologue(body: Node): Boolean {
            for (i in 0 until body.size) {
                val child = body[i]
                if (child.isToken) continue // structural L_CURLY / R_CURLY / EOF: keep scanning
                if (child.type != NodeType.STATEMENT) return false
                val dir = directiveString(child) ?: return false // first non-directive statement ends the prologue
                if (dir == "\"use strict\"" || dir == "'use strict'") return true
                // a different directive (e.g. "use asm"): keep scanning the prologue
            }
            return false
        }

        /**
         * If [stmt] is an expression statement of exactly one string literal, its raw token text (quotes
         * included); else null. Shape: STATEMENT > EXPR_LIST(1) > EXPR(1) > LIT_EXPR(1) > TOKEN. A
         * parenthesized string is a PAREN_EXPR, so it correctly does not count.
         */
        private fun directiveString(stmt: Node): String? {
            if (stmt.size == 0) return null
            val exprList = stmt.first()
            if (exprList.type != NodeType.EXPR_LIST || exprList.size != 1) return null
            val expr = exprList.first()
            if (expr.type != NodeType.EXPR || expr.size != 1) return null
            val lit = expr.first()
            if (lit.type != NodeType.LIT_EXPR || lit.size != 1) return null
            val tok = lit.first()
            if (!tok.isToken) return null
            val tt = tok.token.type
            return if (tt == S_STRING || tt == D_STRING) tok.token.rawText else null
        }

        /** True if the function's own body block opens with a `"use strict"` prologue (a concise arrow body never does). */
        private fun fnBodyHasUseStrict(fn: Node): Boolean {
            for (i in 0 until fn.size) {
                val child = fn[i]
                if (!child.isToken && child.type == NodeType.BLOCK) return hasUseStrictPrologue(child)
            }
            return false
        }

        /**
         * A FormalParameter is non-simple if it is a destructuring pattern, carries a default initializer,
         * or is a rest element: any of which makes the whole list non-simple.
         */
        private fun isNonSimpleParam(arg: Node): Boolean {
            for (i in 0 until arg.size) {
                val ch = arg[i]
                if (ch.isToken) {
                    if (ch.token.type == EQ || ch.token.type == DOT_DOT_DOT) return true
                } else if (ch.type == NodeType.LIT_ARRAY || ch.type == NodeType.LIT_OBJECT) {
                    return true
                }
            }
            return false
        }

        /** The direct STATEMENT children of a PROGRAM / BLOCK (its StatementList), skipping structural braces / EOF. */
        private fun directStatements(scope: Node): List<Node> {
            val out = ArrayList<Node>()
            for (i in 0 until scope.size) {
                val ch = scope[i]
                if (!ch.isToken && ch.type == NodeType.STATEMENT) out.add(ch)
            }
            return out
        }

        /** The first non-token child of a node, or null. A STATEMENT wraps exactly one inner statement, so this unwraps it. */
        private fun firstNonToken(node: Node): Node? {
            for (i in 0 until node.size) {
                val ch = node[i]
                if (!ch.isToken) return ch
            }
            return null
        }

        /** The bound name of an FN_EXPR declaration: the IDENT between `function` and the parameter list; null if anonymous. */
        private fun declarationName(decl: Node): String? {
            for (i in 0 until decl.size) {
                val ch = decl[i]
                if (ch.isToken) {
                    val tt = ch.token.type
                    if (tt == IDENT) return ch.text
                    if (tt == L_CURLY || tt == L_PAREN) return null // reached body / params: anonymous
                } else {
                    return null // reached FN_DECL_ARGS: anonymous
                }
            }
            return null
        }

        /**
         * VarDeclaredNames within a scope's StatementList: `var` bindings reachable without crossing a
         * nested function boundary (vars hoist through plain blocks and control structures).
         */
        private fun collectVarNames(node: Node, out: MutableList<String>) {
            if (node.isToken) return
            when (node.type) {
                NodeType.FN_EXPR, NodeType.FN_ARROW_EXPR -> return // nested function scope: its vars belong to it
                NodeType.VAR_STMT -> {
                    if (!isLexicalVarStmt(node)) { // a `var` statement
                        for (i in 0 until node.size) {
                            val ch = node[i]
                            if (!ch.isToken && ch.type == NodeType.VAR_DECL) collectBindingBoundNames(ch, out)
                        }
                    }
                    return
                }
                else -> {}
            }
            for (i in 0 until node.size) collectVarNames(node[i], out)
        }

        /**
         * Bound names of one FN_DECL_ARG / VAR_DECL: the binding target before any `= default` initializer
         * (the default expression binds nothing). Handles simple idents, rest (`...r`), and patterns.
         */
        private fun collectBindingBoundNames(binding: Node, out: MutableList<String>) {
            for (i in 0 until binding.size) {
                val ch = binding[i]
                if (ch.isToken) {
                    if (ch.token.type == EQ) return // default initializer follows: target already collected
                    if (ch.token.type == IDENT) out.add(ch.text) // simple binding, or the ...rest ident
                } else {
                    collectBoundNames(ch, out) // LIT_ARRAY / LIT_OBJECT pattern
                }
            }
        }

        /**
         * BoundNames of a binding target, mirroring the binding structure so a default value or property key
         * contributes nothing.
         */
        private fun collectBoundNames(n: Node?, out: MutableList<String>) {
            if (n == null) return
            if (n.isToken) {
                if (n.token.type == IDENT) out.add(n.text)
                return
            }
            when (n.type) {
                NodeType.EXPR, NodeType.EXPR_LIST, NodeType.LIT_EXPR, NodeType.PAREN_EXPR ->
                    for (i in 0 until n.size) collectBoundNames(n[i], out)
                NodeType.REF_EXPR -> {
                    val f = n.first()
                    if (f.isToken && f.token.type == IDENT) out.add(f.text)
                }
                // A destructuring default `target = value`: only the target binds.
                NodeType.ASSIGN_EXPR -> if (n.size > 0) collectBoundNames(n.first(), out)
                NodeType.LIT_OBJECT -> for (i in 0 until n.size) {
                    val ch = n[i]
                    if (!ch.isToken && ch.type == NodeType.OBJECT_ELEM) collectObjectElemBoundNames(ch, out)
                }
                NodeType.LIT_ARRAY -> for (i in 0 until n.size) {
                    val ch = n[i]
                    if (ch.isToken || ch.type != NodeType.ARRAY_ELEM) continue
                    // skip the leading `...` / trailing `,`, recurse into the target (a hole binds nothing)
                    for (j in 0 until ch.size) {
                        val sub = ch[j]
                        if (!sub.isToken) collectBoundNames(sub, out)
                    }
                }
                else -> {}
            }
        }

        /**
         * BoundNames of one object-pattern property: `{a}` / `{a = d}` bind `a`; `{k: target}` binds
         * BoundNames(target); `{...r}` binds `r`. The key and any default initializer contribute nothing.
         * A property that is really a method/accessor (carries an FN_EXPR) is not a binding.
         */
        private fun collectObjectElemBoundNames(elem: Node, out: MutableList<String>) {
            var colonIdx = -1
            var restIdx = -1
            for (i in 0 until elem.size) {
                val ch = elem[i]
                if (ch.isToken) {
                    if (ch.token.type == COLON) colonIdx = i else if (ch.token.type == DOT_DOT_DOT) restIdx = i
                } else if (ch.type == NodeType.FN_EXPR) {
                    return // method / accessor: not a binding element
                }
            }
            if (colonIdx >= 0 || restIdx >= 0) {
                // `key: target` or `...rest`: bind the first node after the marker
                for (i in (if (colonIdx >= 0) colonIdx else restIdx) + 1 until elem.size) {
                    val ch = elem[i]
                    if (!ch.isToken) {
                        collectBoundNames(ch, out)
                        return
                    }
                }
                return
            }
            // Shorthand `{a}` or `{a = default}`: the first IDENT token is the bound name.
            for (i in 0 until elem.size) {
                val ch = elem[i]
                if (ch.isToken && ch.token.type == IDENT) {
                    out.add(ch.text)
                    return
                }
            }
        }

        /** First duplicate element in [names], or null if all are distinct. */
        private fun firstDuplicate(names: List<String>): String? {
            val seen = HashSet<String>()
            for (name in names) if (!seen.add(name)) return name
            return null
        }

        /** Detect the CoverInitializedName shape in an OBJECT_ELEM: an EQ at the top, not after a COLON. */
        private fun hasCoverInitForm(objElem: Node): Boolean {
            for (i in 0 until objElem.size) {
                val ch = objElem[i]
                if (!ch.isToken) continue
                val t = ch.token.type
                if (t == EQ) return true
                if (t == COLON) return false
            }
            return false
        }

        /** Strip thin EXPR / EXPR_LIST single-child wrappers; returns the node once they run out. */
        private fun stripExprWrappers(node: Node?): Node? {
            var n = node
            while (n != null && n.size == 1 && (n.type == NodeType.EXPR || n.type == NodeType.EXPR_LIST)) n = n[0]
            return n
        }
    }
}
