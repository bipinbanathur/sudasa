package com.base13.sudasa.core;

import java.time.Instant;

/**
 * One entry of the navigation tree. {@code file} is set only for documents, relative to the documents folder.
 * {@code view} names the page a built-in item opens, such as plans.year; null for the rest.
 */
public record Node(long id, Long parentId, String module, Kind kind, String title, String file,
                   int position, String view, Instant createdAt, Instant updatedAt) {

    public enum Kind { ACTIVITY, FOLDER, DOCUMENT }

    /**
     * An entry that is not stored as a node: a website, a project, or a folder or file on the computer. {@code view} says which.
     * Its id is below zero and the same each time, and its parent is the closest stored node.
     */
    public static Node virtual(Node parent, Kind kind, String title, String view) {
        long id = view.hashCode() * 31L * 31 * 31 * 31 * 31 + new StringBuilder(view).reverse().toString().hashCode();
        return new Node(-2 - (id & 0x3fffffffffffffffL), parent.isVirtual() ? parent.parentId() : Long.valueOf(parent.id()), parent.module(), kind, title, null, 0, view, Instant.EPOCH, Instant.EPOCH);
    }

    public boolean isVirtual() { return id < 0; }

    public boolean isDocument() { return kind == Kind.DOCUMENT; }
}
