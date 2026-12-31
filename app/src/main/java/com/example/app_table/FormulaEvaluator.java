package com.example.app_table;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Map;

/** Безопасный вычислитель арифметических формул без eval/скриптов. */
public final class FormulaEvaluator {
    private static final MathContext MC = MathContext.DECIMAL64;
    private final String source;
    private final Map<String, String> variables;
    private int position;

    private FormulaEvaluator(String source, Map<String, String> variables) {
        this.source = source;
        this.variables = variables;
    }

    public static String evaluate(String expression, Map<String, String> variables) {
        if (expression == null || !expression.trim().startsWith("=")) {
            throw new IllegalArgumentException("Формула должна начинаться со знака =");
        }
        FormulaEvaluator parser = new FormulaEvaluator(expression.trim().substring(1), variables);
        BigDecimal result = parser.parseExpression();
        parser.skipSpaces();
        if (parser.position != parser.source.length()) {
            throw new IllegalArgumentException("Лишний символ в формуле: " + parser.source.charAt(parser.position));
        }
        return result.stripTrailingZeros().toPlainString();
    }

    private BigDecimal parseExpression() {
        BigDecimal value = parseTerm();
        while (true) {
            skipSpaces();
            if (take('+')) value = value.add(parseTerm(), MC);
            else if (take('-')) value = value.subtract(parseTerm(), MC);
            else return value;
        }
    }

    private BigDecimal parseTerm() {
        BigDecimal value = parseFactor();
        while (true) {
            skipSpaces();
            if (take('*')) value = value.multiply(parseFactor(), MC);
            else if (take('/')) {
                BigDecimal divisor = parseFactor();
                if (divisor.compareTo(BigDecimal.ZERO) == 0) throw new IllegalArgumentException("Деление на ноль");
                value = value.divide(divisor, MC);
            } else return value;
        }
    }

    private BigDecimal parseFactor() {
        skipSpaces();
        if (take('+')) return parseFactor();
        if (take('-')) return parseFactor().negate(MC);
        if (take('(')) {
            BigDecimal value = parseExpression();
            skipSpaces();
            if (!take(')')) throw new IllegalArgumentException("Не закрыта скобка");
            return value;
        }
        if (take('[')) return parseReference();
        return parseNumber();
    }

    private BigDecimal parseReference() {
        int start = position;
        while (position < source.length() && source.charAt(position) != ']') position++;
        if (position >= source.length()) throw new IllegalArgumentException("Не закрыта ссылка [название]");
        String name = source.substring(start, position).trim();
        position++;
        if (name.isEmpty()) throw new IllegalArgumentException("Пустая ссылка");
        String value = variables.get(name.toLowerCase(java.util.Locale.ROOT));
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException("Не найдено значение: [" + name + "]");
        try { return new BigDecimal(value.trim().replace(',', '.')); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Значение [" + name + "] не является числом"); }
    }

    private BigDecimal parseNumber() {
        skipSpaces();
        int start = position;
        boolean dot = false;
        while (position < source.length()) {
            char c = source.charAt(position);
            if (Character.isDigit(c)) position++;
            else if ((c == '.' || c == ',') && !dot) { dot = true; position++; }
            else break;
        }
        if (start == position) throw new IllegalArgumentException("Ожидалось число, ссылка или скобка");
        try { return new BigDecimal(source.substring(start, position).replace(',', '.')); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Некорректное число"); }
    }

    private boolean take(char expected) {
        if (position < source.length() && source.charAt(position) == expected) { position++; return true; }
        return false;
    }

    private void skipSpaces() { while (position < source.length() && Character.isWhitespace(source.charAt(position))) position++; }
}
