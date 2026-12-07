package com.asyncapi.kmp.jsinterpreter.parser

/** Exposes [BaseParser]'s protected API to tests (the real grammar is `JsParser`, J.004). */
internal class TestParser(
    text: String,
    recovery: Boolean = false,
) : BaseParser(Source(text), JsLexer.tokenize(Source(text)), recovery) {

    val root: Node get() = markerNode()
    val cursor: Int get() = position

    fun doEnter(type: NodeType) = enter(type)
    fun doEnter(type: NodeType, token: TokenType) = enter(type, token)
    fun doEnter(type: NodeType, tokens: TokenSet) = enter(type, tokens)
    fun doEnterIf(type: NodeType, tokens: TokenSet?) = enterIf(type, tokens)
    fun doExit() = exit()
    fun doExit(result: Boolean, mandatory: Boolean = false) = exit(result, mandatory)
    fun doExitSoft() = exitSoft()
    fun doExitLeft() = exit(Shift.LEFT)
    fun doExitRight() = exit(Shift.RIGHT)
    fun doPeek() = peek()
    fun doConsume(token: TokenType) = consume(token)
    fun doConsumeIf(token: TokenType) = consumeIf(token)
    fun doConsumeSoft(token: TokenType) = consumeSoft(token)
    fun doConsumeNext() = consumeNext()
    fun doAnyOf(tokens: TokenSet) = anyOf(tokens)
    fun doPeekAnyOf(tokens: TokenSet) = peekAnyOf(tokens)
    fun doNoLineTerminatorBefore() = noLineTerminatorBefore()
    fun doRecoverTo(vararg tokens: TokenType) = recoverTo(*tokens)
    fun doError(message: String) = error(message)
    fun doErrorExpected(vararg types: NodeType) = error(*types)
    fun doErrorExpected(vararg types: TokenType) = error(*types)
    fun doLastConsumed() = lastConsumed()
    fun doLastConsumedText() = lastConsumedText()
    fun doIsCallerType(type: NodeType) = isCallerType(type)
    fun skip(count: Int) = repeat(count) { consumeNext() }

    /** Pop the root so tests can inspect what was attached to it. */
    fun consumedTexts(): List<String> = (0 until root.size).map { root[it].text }
}
