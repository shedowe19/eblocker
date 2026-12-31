package org.eblocker.server.http.service.diagnostics;

public final class PreviewSnippet {
    private final String id;
    private final String title;
    private final String content;
    private final boolean truncated;

    public PreviewSnippet(String id, String title, String content, boolean truncated) {
        this.id = id;
        this.title = title;
        this.content = content;
        this.truncated = truncated;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }

    public boolean isTruncated() {
        return truncated;
    }
}
