package com.base13.sudasa.core.ai;

/** A model's answer. {@code complete} is false when it was cut off at the length limit. */
public record AiReply(String text, String model, long inputTokens, long outputTokens, boolean complete) { }
