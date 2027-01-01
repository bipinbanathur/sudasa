package com.base13.sudasa.core.ai;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A service or program that answers questions. */
interface AiProvider {
    /** Longest answer to allow, thinking included. */
    long MAX_OUTPUT = 32_000;

    /**
     * Sends the request and passes the answer on piece by piece. Blocks until it ends.
     * Checks {@code cancelled} between pieces and then stops with an InterruptedIOException.
     */
    AiReply ask(AiRequest request, String model, Consumer<String> piece, BooleanSupplier cancelled) throws IOException;
}
