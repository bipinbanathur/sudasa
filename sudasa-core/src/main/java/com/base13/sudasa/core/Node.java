package com.base13.sudasa.core;

import java.time.Instant;

/**
 * One entry of the navigation tree. {@code file} is set only for documents, relative to the documents folder.
 * {@code view} names the page a built-in item opens, such as plans.year; null for the rest.
 */
public record Node(long id, Long parentId, String module, Kind kind, String title, String file,
                   int position, String view, Instant createdAt, Instant updatedAt) {

    public enum Kind { ACTIVITY, FOLDER, DOCUMENT }

    public boolean isDocument() { return kind == Kind.DOCUMENT; }
}
