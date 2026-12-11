package com.securepad.app;

import java.util.Arrays;
import java.util.regex.Pattern;

final class DocumentMetrics {
    private static final Pattern WORD = Pattern.compile("\\S+", Pattern.UNICODE_CHARACTER_CLASS);
    private final int[] newlines;
    private final int[] trailingSurrogates;
    private final int words;
    private final int characters;

    DocumentMetrics(String text) {
        int lineBreaks = 0;
        int pairs = 0;
        for (int offset = 0; offset < text.length(); offset++) {
            char current = text.charAt(offset);
            if (current == '\n') {
                lineBreaks++;
            } else if (Character.isLowSurrogate(current)) {
                pairs++;
            }
        }
        newlines = new int[lineBreaks];
        trailingSurrogates = new int[pairs];
        int newlineIndex = 0;
        int surrogateIndex = 0;
        for (int offset = 0; offset < text.length(); offset++) {
            char current = text.charAt(offset);
            if (current == '\n') {
                newlines[newlineIndex++] = offset;
            } else if (Character.isLowSurrogate(current)) {
                trailingSurrogates[surrogateIndex++] = offset;
            }
        }
        int wordCount = 0;
        var matcher = WORD.matcher(text);
        while (matcher.find()) {
            wordCount++;
        }
        words = wordCount;
        characters = text.length() - pairs;
    }

    int words() {
        return words;
    }

    int characters() {
        return characters;
    }

    record Location(int line, int column) {}

    Location location(int caret) {
        int breaks = countBefore(newlines, caret);
        int lineStart = breaks == 0 ? 0 : newlines[breaks - 1] + 1;
        int pairs = countBefore(trailingSurrogates, caret) - countBefore(trailingSurrogates, lineStart);
        return new Location(breaks + 1, caret - lineStart - pairs + 1);
    }

    private static int countBefore(int[] offsets, int position) {
        int index = Arrays.binarySearch(offsets, position);
        return index < 0 ? -index - 1 : index;
    }
}
