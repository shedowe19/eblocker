package org.eblocker.server.common.developer;

public class DeveloperLogsResponse {

    private final String source;
    private final int lines;
    private final String text;

    public DeveloperLogsResponse(String source, int lines, String text) {
        this.source = source;
        this.lines = lines;
        this.text = text;
    }

    public String getSource() {
        return source;
    }

    public int getLines() {
        return lines;
    }

    public String getText() {
        return text;
    }
}
