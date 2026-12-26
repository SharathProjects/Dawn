package app.dawn.launcher;

/** Tiny calculator for the search box: + - * / % ^ and brackets. */
final class Calc {
    private final String s;
    private int i;

    private Calc(String s) { this.s = s; }

    /** Returns the formatted result, or null when the text is not a sum. */
    static String eval(String text) {
        String t = text.replace(" ", "").replace('×', '*').replace('÷', '/').replace(",", "");
        if (!t.matches("[-+(]*[0-9.].*[-+*/%^].*[0-9.)]")) return null;
        try {
            Calc c = new Calc(t);
            double v = c.sum();
            if (c.i != t.length() || Double.isNaN(v) || Double.isInfinite(v)) return null;
            return new java.math.BigDecimal(v).round(new java.math.MathContext(12)).stripTrailingZeros().toPlainString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean eat(char c) {
        if (i < s.length() && s.charAt(i) == c) { i++; return true; }
        return false;
    }

    private double sum() {
        double v = product();
        while (true) {
            if (eat('+')) v += product();
            else if (eat('-')) v -= product();
            else return v;
        }
    }

    private double product() {
        double v = sign();
        while (true) {
            if (eat('*')) v *= sign();
            else if (eat('/')) v /= sign();
            else if (eat('%')) v %= sign();
            else return v;
        }
    }

    private double sign() {
        if (eat('-')) return -sign();
        if (eat('+')) return sign();
        double base = atom();
        return eat('^') ? Math.pow(base, sign()) : base;
    }

    private double atom() {
        if (eat('(')) {
            double v = sum();
            if (!eat(')')) throw new IllegalArgumentException();
            return v;
        }
        int from = i;
        while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
        return Double.parseDouble(s.substring(from, i));
    }
}
