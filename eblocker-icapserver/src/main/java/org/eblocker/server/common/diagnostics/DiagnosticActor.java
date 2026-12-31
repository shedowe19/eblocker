package org.eblocker.server.common.diagnostics;

public class DiagnosticActor {

    private final String user;
    private final String session;

    public DiagnosticActor(String user, String session) {
        this.user = user;
        this.session = session;
    }

    public static DiagnosticActor adminconsole() {
        return new DiagnosticActor("admin", "adminconsole");
    }

    public static DiagnosticActor system() {
        return new DiagnosticActor("system", "system");
    }

    public String getUser() {
        return user;
    }

    public String getSession() {
        return session;
    }
}
