package org.eblocker.server.common.developer;

public class DeveloperCertificateInfo {

    private final String subject;
    private final String sha256Fingerprint;
    private final String serial;
    private final long notBefore;
    private final long notAfter;
    private final boolean pemAvailable;

    public DeveloperCertificateInfo(String subject, String sha256Fingerprint, String serial,
                                    long notBefore, long notAfter, boolean pemAvailable) {
        this.subject = subject;
        this.sha256Fingerprint = sha256Fingerprint;
        this.serial = serial;
        this.notBefore = notBefore;
        this.notAfter = notAfter;
        this.pemAvailable = pemAvailable;
    }

    public String getSubject() {
        return subject;
    }

    public String getSha256Fingerprint() {
        return sha256Fingerprint;
    }

    public String getSerial() {
        return serial;
    }

    public long getNotBefore() {
        return notBefore;
    }

    public long getNotAfter() {
        return notAfter;
    }

    public boolean isPemAvailable() {
        return pemAvailable;
    }
}
