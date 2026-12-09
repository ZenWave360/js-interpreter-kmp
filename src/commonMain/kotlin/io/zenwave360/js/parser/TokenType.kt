// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

/**
 * Token kinds produced by [JsLexer].
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/TokenType.java (Gherkin `G_*` kinds and the unused
 * `THIS` dropped: `this` lexes as [IDENT], as upstream).
 */
internal enum class TokenType(val keyword: Boolean = false) {
    WS_LF,
    WS,
    EOF,
    BACKTICK,
    L_CURLY,
    R_CURLY,
    L_BRACKET,
    R_BRACKET,
    L_PAREN,
    R_PAREN,
    COMMA,
    COLON,
    SEMI,
    DOT_DOT_DOT,
    QUES_DOT,
    DOT,

    // keywords
    NULL(true),
    TRUE(true),
    FALSE(true),
    FUNCTION(true),
    RETURN(true),
    TRY(true),
    CATCH(true),
    FINALLY(true),
    THROW(true),
    NEW(true),
    VAR(true),
    LET(true),
    CONST(true),
    IF(true),
    ELSE(true),
    TYPEOF(true),
    INSTANCEOF(true),
    DELETE(true),
    FOR(true),
    IN(true),
    OF(true),
    DO(true),
    WHILE(true),
    SWITCH(true),
    CASE(true),
    DEFAULT(true),
    BREAK(true),
    CONTINUE(true),
    VOID(true),
    CLASS(true),
    EXTENDS(true),
    SUPER(true),

    EQ_EQ_EQ,
    EQ_EQ,
    EQ,
    EQ_GT, // arrow
    LT_LT_EQ,
    LT_LT,
    LT_EQ,
    LT,
    GT_GT_GT_EQ,
    GT_GT_GT,
    GT_GT_EQ,
    GT_GT,
    GT_EQ,
    GT,

    NOT_EQ_EQ,
    NOT_EQ,
    NOT,
    PIPE_PIPE_EQ,
    PIPE_PIPE,
    PIPE_EQ,
    PIPE,
    AMP_AMP_EQ,
    AMP_AMP,
    AMP_EQ,
    AMP,
    CARET_EQ,
    CARET,
    QUES_QUES_EQ,
    QUES_QUES,
    QUES,

    PLUS_PLUS,
    PLUS_EQ,
    PLUS,
    MINUS_MINUS,
    MINUS_EQ,
    MINUS,
    STAR_STAR_EQ,
    STAR_STAR,
    STAR_EQ,
    STAR,
    SLASH_EQ,
    SLASH,
    PERCENT_EQ,
    PERCENT,
    TILDE,

    L_COMMENT,
    B_COMMENT,
    S_STRING,
    D_STRING,
    NUMBER,
    BIGINT,
    IDENT,

    /** ES2022 `#name`; text includes the `#`. */
    PRIVATE_NAME,

    REGEX,
    DOLLAR_L_CURLY,
    T_STRING,
    ;

    /** False for whitespace and comments; [EOF] is primary. */
    val primary: Boolean get() = this != L_COMMENT && this != B_COMMENT && this != WS && this != WS_LF

    /**
     * Whether a `/` after this token starts a regex literal (true) or is division (false); null = unchanged.
     * Context-free default: [JsLexer] decides `}` / `)` from its context stack (`}` of a block allows a regex,
     * of an object literal it does not; `)` of an `if` / `while` / `for` head allows one), keywords after `.`
     * and the closing [BACKTICK] of a template (always false). [AsiHint] reads `false` as "ends an operand".
     */
    val regexAllowed: Boolean?
        get() = when (this) {
            L_PAREN, L_BRACKET, L_CURLY, COMMA, SEMI, COLON, R_CURLY, EQ, EQ_EQ, EQ_EQ_EQ, NOT_EQ, NOT_EQ_EQ, LT, LT_EQ, GT,
            GT_EQ, PLUS, PLUS_EQ, MINUS, MINUS_EQ, STAR, STAR_EQ, STAR_STAR, STAR_STAR_EQ, SLASH_EQ, PERCENT,
            PERCENT_EQ, AMP, AMP_EQ, AMP_AMP, AMP_AMP_EQ, PIPE, PIPE_EQ, PIPE_PIPE, PIPE_PIPE_EQ, CARET, CARET_EQ,
            QUES, QUES_QUES, QUES_QUES_EQ, TILDE, NOT, RETURN, TYPEOF, VOID, DELETE, INSTANCEOF, IN, DO, IF, ELSE,
            CASE, DEFAULT, THROW, EQ_GT, DOLLAR_L_CURLY, LT_LT, LT_LT_EQ, GT_GT, GT_GT_EQ, GT_GT_GT, GT_GT_GT_EQ,
            DOT_DOT_DOT,
            -> true
            R_PAREN, R_BRACKET, IDENT, PRIVATE_NAME, NUMBER, BIGINT, S_STRING, D_STRING, TRUE, FALSE, NULL,
            REGEX,
            -> false
            else -> null
        }
}
