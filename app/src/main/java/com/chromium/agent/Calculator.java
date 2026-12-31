package com.chromium.agent;
/** Small safe arithmetic parser; never evaluates arbitrary code. */
        public final class Calculator {
    private final String s;
    private int p;
    private Calculator(String s) {
        this.s = s;
    }
    public static double eval(String s) {
        Calculator c = new Calculator(s);
        double v = c.expr();
        c.ws();
        if (c.p != c.s.length())throw new IllegalArgumentException("Unexpected input");
        if (Double.isNaN(v) || Double.isInfinite(v))throw new IllegalArgumentException(
                "Invalid result");
        return v;
    }
    private void ws() {
        while (p<s.length() && Character.isWhitespace(s.charAt(p)))p++;
    }
    private boolean eat(char c) {
        ws();
        if (p<s.length() && s.charAt(p) == c) {
            p++;
            return true;
        }
        return false;
    }
    private double expr() {
        double x = term();
        for (; ; ) {
            if (eat('+'))x += term();
            else if (eat('-'))x -= term();
            else return x;
        }
    }
    private double term() {
        double x = power();
        for (; ; ) {
            if (eat('*'))x *= power();
            else if (eat('/'))x /= power();
            else if (eat('%'))x %= power();
            else return x;
        }
    }
    private double power() {
        double x = unary();
        if (eat('^'))x = Math.pow(x, power());
        return x;
    }
    private double unary() {
        if (eat('+'))return unary();
        if (eat('-'))return -unary();
        if (eat('(')) {
            double x = expr();
            if (!eat(')'))throw new IllegalArgumentException("Missing )");
            return x;
        }
        ws();
        int a = p;
        while (p<s.length() && (Character.isDigit(s.charAt(p)) || s.charAt(p) == '.'))p++;
        if (a == p)throw new IllegalArgumentException("Expected number");
        return Double.parseDouble(s.substring(a, p));
    }
}
