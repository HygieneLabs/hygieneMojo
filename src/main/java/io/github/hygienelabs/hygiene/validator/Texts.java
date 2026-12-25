package io.github.hygienelabs.hygiene.validator;

final class Texts {

    private Texts() {}

    // never cuts an emoji in half, because half of one can't be written as utf-8 and breaks the reports
    static String truncate(String text, int max) {
        if (text.length() <= max) return text;
        int end = text.offsetByCodePoints(0, text.codePointCount(0, max - 3));
        return text.substring(0, end) + "...";
    }
}
