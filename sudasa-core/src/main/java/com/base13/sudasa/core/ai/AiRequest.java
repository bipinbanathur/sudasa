package com.base13.sudasa.core.ai;

import java.util.List;

/** One question to a model: standing instructions, earlier turns if any, and the message itself. */
public record AiRequest(String instructions, List<Turn> earlier, String message) {

    public record Turn(String question, String answer) { }

    /** A rough size. English is about four characters a token; other scripts need more, so this leans high. */
    public long roughTokens() {
        long total = weigh(instructions) + weigh(message);
        for (Turn t : earlier) total += weigh(t.question()) + weigh(t.answer());
        return total;
    }

    private static long weigh(String text) {
        long plain = text.chars().filter(c -> c < 0x250).count();
        return plain / 3 + (text.length() - plain) + 4;
    }
}
