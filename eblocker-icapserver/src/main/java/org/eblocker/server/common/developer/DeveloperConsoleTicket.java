package org.eblocker.server.common.developer;

public class DeveloperConsoleTicket {

    private final String ticket;
    private final int expiresInSeconds;

    public DeveloperConsoleTicket(String ticket, int expiresInSeconds) {
        this.ticket = ticket;
        this.expiresInSeconds = expiresInSeconds;
    }

    public String getTicket() {
        return ticket;
    }

    public int getExpiresInSeconds() {
        return expiresInSeconds;
    }
}
