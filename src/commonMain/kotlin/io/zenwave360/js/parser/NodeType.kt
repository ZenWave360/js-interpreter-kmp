// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

/**
 * Kind of a parse-tree [Node]. [TOKEN] nodes are leaves wrapping one lexer [Token].
 *
 * [expectedChildren] is the initial child-list capacity (upstream tuned it with measured child counts:
 * outgrowing it costs a copy chain, over-sizing wastes a few slots).
 *
 * Dropped vs upstream (syntax out of scope, D38/OQ21): Gherkin `G_*`, class (`CLASS_*`, `SUPER_EXPR`,
 * `PRIVATE_NAME_EXPR`), `AWAIT_EXPR`, `YIELD_EXPR`.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/NodeType.java
 */
internal enum class NodeType {
    TOKEN,
    ERROR,
    ROOT,
    PROGRAM,
    STATEMENT,
    IF_STMT,
    VAR_STMT,
    VAR_NAMES,
    VAR_DECL,
    RETURN_STMT,
    TRY_STMT,
    THROW_STMT,
    FOR_STMT,
    WHILE_STMT,
    DO_WHILE_STMT,
    SWITCH_STMT,
    CASE_BLOCK,
    DEFAULT_BLOCK,
    BREAK_STMT,
    CONTINUE_STMT,
    LABELLED_STMT,
    DELETE_EXPR,
    BLOCK,
    EOS,
    EXPR,
    EXPR_LIST,
    FN_EXPR,
    FN_ARROW_EXPR,
    FN_DECL_ARGS,
    FN_DECL_ARG,
    NEW_EXPR,
    TYPEOF_EXPR,
    INSTANCEOF_EXPR,
    IN_EXPR,
    FN_CALL_EXPR,
    FN_CALL_ARGS,
    FN_CALL_ARG,
    FN_TAGGED_TEMPLATE_EXPR,
    ASSIGN_EXPR,
    LOGIC_EXPR,
    LOGIC_AND_EXPR,
    LOGIC_NULLISH_EXPR,
    LOGIC_TERN_EXPR,
    LOGIC_BIT_EXPR,
    MATH_ADD_EXPR,
    MATH_MUL_EXPR,
    MATH_EXP_EXPR,
    MATH_POST_EXPR,
    MATH_PRE_EXPR,
    PATH_EXPR,
    REF_EXPR,
    REF_DOT_EXPR,
    REF_BRACKET_EXPR,
    UNARY_EXPR,
    LIT_OBJECT,
    OBJECT_ELEM,
    LIT_ARRAY,
    ARRAY_ELEM,
    LIT_EXPR,
    PAREN_EXPR,
    LIT_TEMPLATE,
    PLACEHOLDER,
    LIT_REGEX,
    ;

    val expectedChildren: Int
        get() = when (this) {
        TOKEN -> 0
        // structural single-child wrappers
        EXPR, REF_EXPR, LIT_EXPR, EOS -> 1
        // operator + operand
        UNARY_EXPR, TYPEOF_EXPR, MATH_PRE_EXPR, MATH_POST_EXPR, LIT_REGEX, BREAK_STMT, CONTINUE_STMT,
        PLACEHOLDER, FN_DECL_ARG, FN_CALL_ARG, ARRAY_ELEM, FN_TAGGED_TEMPLATE_EXPR, STATEMENT, EXPR_LIST,
        -> 2
        // left, operator, right; VAR_DECL = name = value; LABELLED_STMT = ident : statement
        REF_DOT_EXPR, INSTANCEOF_EXPR, IN_EXPR, VAR_DECL, LABELLED_STMT -> 3
        LOGIC_TERN_EXPR, FN_CALL_ARGS -> 5
        FN_DECL_ARGS -> 6
        PROGRAM -> 8
        // C-style for header: init ; test ; update + body + punctuation
        FOR_STMT -> 9
        LIT_OBJECT, LIT_ARRAY -> 12
        // wide-range containers
        ROOT, BLOCK, CASE_BLOCK, DEFAULT_BLOCK, LIT_TEMPLATE -> 16
        else -> 4
    }
}
