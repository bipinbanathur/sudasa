package sudasa.core;

import java.time.Instant;

/** One entry of the navigation tree. {@code file} is set only for documents, relative to the documents folder. */
public record Node(long id, Long parentId, String module, Kind kind, String title, String file,
                   int position, Instant createdAt, Instant updatedAt) {

    public enum Kind { ACTIVITY, FOLDER, DOCUMENT }

    public boolean isDocument() { return kind == Kind.DOCUMENT; }
}
