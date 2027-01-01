package com.base13.sudasa.core.ai;

import java.util.List;
import java.util.OptionalDouble;

/** US dollars per million tokens, from the Anthropic and OpenAI price pages in December 2026. Used for estimates and the limit. */
public final class Prices {

    private record Price(String model, double input, double output) { }

    private static final List<Price> KNOWN = List.of(
            new Price("claude-opus-5-6", 4, 20), new Price("claude-opus-5-5", 4, 20), new Price("claude-opus-5", 5, 25),
            new Price("claude-opus-4-8", 5, 25), new Price("claude-sonnet-5-6", 2, 10), new Price("claude-sonnet-5-5", 2, 10),
            new Price("claude-sonnet-5", 2, 10), new Price("claude-haiku-5-5", 0.10, 0.50), new Price("claude-fable-5-2", 8, 40),
            new Price("gpt-6.3-astra", 8, 40), new Price("gpt-6.2-astra", 8, 40), new Price("gpt-6.2-sol", 2, 10),
            new Price("gpt-6.1-sol", 2, 10), new Price("gpt-6.1-terra", 1, 5), new Price("gpt-6-luna", 0.10, 0.50));

    private Prices() { }

    /** Models offered in Settings; any other name can be typed. */
    public static List<String> models(boolean claude) {
        return claude ? List.of("claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5")
                : List.of("gpt-6.2-sol", "gpt-6.1-terra", "gpt-6-luna", "gpt-6.3-astra");
    }

    /** Empty when the price isn't known. Dated names such as gpt-6.2-sol-2026-11-01 count as their model. */
    public static OptionalDouble cost(String model, long input, long output) {
        return KNOWN.stream().filter(p -> model.equals(p.model()) || model.matches(java.util.regex.Pattern.quote(p.model()) + "-\\d{4}.*"))
                .mapToDouble(p -> (input * p.input() + output * p.output()) / 1e6).findFirst();
    }
}
