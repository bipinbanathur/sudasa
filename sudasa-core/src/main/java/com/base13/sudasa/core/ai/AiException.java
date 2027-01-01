package com.base13.sudasa.core.ai;

import java.io.IOException;

/** A failure explained so that the user knows what to do. */
public class AiException extends IOException {
    private static final long serialVersionUID = 1L;
    public AiException(String message) { super(message); }
    public AiException(String message, Throwable cause) { super(message, cause); }
}
