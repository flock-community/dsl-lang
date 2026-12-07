package community.flock.dsl.language.syntax

/**
 * Parses a script of a DSL in the syntax of Kotlin: calls with arguments and trailing blocks, which is what the
 * parser understands: `name(arguments) { statements }`, string, number and name expressions, `a.b`
 * selections, and a name with an index or a name between brackets, `a[0]` and `a["b"]`. A statement that is only a name, such as `strict`, is a call without arguments. It is made for an editor, so it never gives up: it reports what is wrong as a
 * [SyntaxError], skips what it cannot read, and still returns everything that it could.
 */
class Parser(private val text: String) {
    private val tokens = Lexer(text).tokenize()
    private val code = tokens.filterNot { it.kind.isComment }
    private val errors = mutableListOf<SyntaxError>()
    private var index = 0

    fun parse(): Script = Script(text, tokens, statements(inBlock = false), errors.toList())

    private val current: Token get() = code[index]

    private val previous: Token get() = code[(index - 1).coerceAtLeast(0)]

    private fun lookahead(ahead: Int): Token = code[(index + ahead).coerceAtMost(code.lastIndex)]

    private fun at(kind: TokenKind): Boolean = current.kind == kind

    private fun advance(): Token = current.also { if (index < code.lastIndex) index++ }

    private fun error(range: TextRange, message: String) {
        errors += SyntaxError(range, message)
    }

    private fun statements(inBlock: Boolean): List<Expression> = buildList {
        // A statement ends at a line break or a semicolon: two on one line need a semicolon between them
        var separated = true
        while (true) {
            val token = current
            when (token.kind) {
                TokenKind.EndOfFile -> return@buildList
                TokenKind.RightBrace -> {
                    if (inBlock) return@buildList
                    error(token.range, "Unexpected '}': there is no '{' that it closes")
                    advance()
                    continue
                }

                TokenKind.Semicolon -> {
                    advance()
                    separated = true
                    continue
                }

                else -> Unit
            }
            if (!token.startsExpression()) {
                error(token.range, "Unexpected ${token.describe()}")
                advance()
                continue
            }
            if (!separated && !token.lineBreakBefore) {
                error(token.range, "Expected a line break or ';' before ${token.describe()}")
            }
            val expression = expression()
            // A name on its own is a call that leaves out its parentheses, but for true, false and null
            add(if (expression is NameReference && expression.index == null && token.text !in literals) Call(expression.identifier, null, null, expression.range) else expression)
            separated = false
        }
    }

    private fun Token.startsExpression(): Boolean = kind in expressionStarts

    private fun expression(): Expression {
        var expression = primary()
        while (at(TokenKind.Dot)) {
            val dot = advance()
            val selector = if (at(TokenKind.Identifier)) callOrName() else null
            if (selector == null) error(dot.range, "Expected a name after '.'")
            expression = QualifiedExpression(expression, selector, expression.range.cover(selector?.range ?: dot.range))
            if (selector == null) break
        }
        return expression
    }

    private fun primary(): Expression {
        val token = current
        return when (token.kind) {
            TokenKind.Identifier -> callOrName()
            TokenKind.String -> {
                advance()
                if (!token.terminated) error(token.range, if (token.raw) "Missing '\"\"\"' to end the string" else "Missing '\"' to end the string")
                StringLiteral(token)
            }

            TokenKind.Number -> NumberLiteral(advance())
            TokenKind.LeftBrace -> block()
            else -> error("Only called at the start of an expression, not at ${token.kind}")
        }
    }

    private fun callOrName(): Expression {
        val token = advance()
        if (!token.terminated) error(token.range, "Missing '`' to end the name")
        val callee = Identifier(token.value, token.range)
        // Kotlin starts the arguments on the same line as the name; a lambda may start on the next line
        val arguments = if (at(TokenKind.LeftParen) && !current.lineBreakBefore) arguments() else null
        val lambda = if (at(TokenKind.LeftBrace)) block() else null
        if (arguments == null && lambda == null) {
            return NameReference(callee, if (at(TokenKind.LeftBracket) && !current.lineBreakBefore) index() else null)
        }
        val end = lambda?.range ?: arguments!!.range
        return Call(callee, arguments, lambda, callee.range.cover(end))
    }

    /** The `[0]` or `["main"]` after a name: which of several it is, by its place or by its name. */
    private fun index(): Index {
        val open = advance()
        if (at(TokenKind.String) && !current.lineBreakBefore) {
            val token = advance()
            if (!token.terminated) error(token.range, "Missing '\"' to end the string")
            val closed = token.terminated && at(TokenKind.RightBracket) && !current.lineBreakBefore
            val end = if (closed) advance().range else token.range
            if (!closed && token.terminated) error(token.range, "Missing ']' after the name")
            return Index(null, token.range, open.range.cover(end), closed, StringLiteral(token))
        }
        val number = if (at(TokenKind.Number) && !current.lineBreakBefore) advance() else null
        val value = number?.text?.takeIf { text -> text.all { it in '0'..'9' } }?.toIntOrNull()
        when {
            number == null -> error(open.range, "Expected a name between quotes or a number after '['")
            value == null -> error(number.range, "Expected a whole number between '[' and ']'")
        }
        val end = number?.range ?: open.range
        if (at(TokenKind.RightBracket) && !current.lineBreakBefore) {
            return Index(value, number?.range, open.range.cover(advance().range), closed = true)
        }
        error(end, "Missing ']' after the number")
        return Index(value, number?.range, open.range.cover(end), closed = false)
    }

    private fun arguments(): ArgumentList {
        val open = advance()
        val arguments = mutableListOf<Argument>()
        fun unclosed(): ArgumentList {
            // A string that runs to the end of the line took the ')' with it, which its own error already says
            if (previous.kind != TokenKind.String || previous.terminated) {
                error(previous.range, "Missing ')' to end the arguments of the call")
            }
            return ArgumentList(open.range.cover(previous.range), arguments, closed = false)
        }
        while (true) {
            when {
                at(TokenKind.RightParen) -> {
                    val close = advance()
                    return ArgumentList(open.range.cover(close.range), arguments, closed = true)
                }

                at(TokenKind.EndOfFile) || at(TokenKind.RightBrace) -> return unclosed()
            }
            val argument = argument()
            if (argument == null) {
                error(current.range, "Unexpected ${current.describe()} in the arguments")
                advance()
                continue
            }
            arguments += argument
            when {
                at(TokenKind.Comma) -> advance()
                at(TokenKind.RightParen) -> Unit
                // What follows on a new line is most likely the next statement, after a forgotten ')'
                at(TokenKind.EndOfFile) || at(TokenKind.RightBrace) || current.lineBreakBefore -> return unclosed()
                else -> error(current.range, "Expected ',' or ')' before ${current.describe()}")
            }
        }
    }

    private fun argument(): Argument? {
        if (at(TokenKind.Identifier) && lookahead(1).kind == TokenKind.Equals) {
            val token = advance()
            val name = Identifier(token.value, token.range)
            val equals = advance()
            if (!current.startsExpression()) {
                error(equals.range, "Expected a value after '='")
                return Argument(name, null, name.range.cover(equals.range))
            }
            val value = expression()
            return Argument(name, value, name.range.cover(value.range))
        }
        if (!current.startsExpression()) return null
        val value = expression()
        return Argument(null, value, value.range)
    }

    private fun block(): Block {
        val open = advance()
        val statements = statements(inBlock = true)
        if (at(TokenKind.RightBrace)) {
            val close = advance()
            return Block(open.range.cover(close.range), statements, closed = true)
        }
        error(open.range, "Missing '}' to close this block")
        val end = statements.lastOrNull()?.range ?: open.range
        return Block(open.range.cover(end), statements, closed = false)
    }

    private fun Token.describe(): String = when (kind) {
        TokenKind.EndOfFile -> "end of file"
        TokenKind.String -> "string"
        TokenKind.Number -> "number '$text'"
        else -> "'$text'"
    }

    private companion object {
        /** Kotlin literals that read as a name. */
        val literals = setOf("true", "false", "null")
        val expressionStarts = setOf(TokenKind.Identifier, TokenKind.String, TokenKind.Number, TokenKind.LeftBrace)
    }
}
