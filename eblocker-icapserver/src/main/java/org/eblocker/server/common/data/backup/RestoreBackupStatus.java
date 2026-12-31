package org.eblocker.server.common.data.backup;

import java.util.ArrayList;
import java.util.List;

/**
 * Result of the start-restore (USB/external disk) import workflow.
 */
public class RestoreBackupStatus {
    private boolean backupAvailable;
    private boolean importCompleted;
    private List<BackupWarning> warnings = new ArrayList<>();

    public boolean isBackupAvailable() {
        return backupAvailable;
    }

    public void setBackupAvailable(boolean backupAvailable) {
        this.backupAvailable = backupAvailable;
    }

    public boolean isImportCompleted() {
        return importCompleted;
    }

    public void setImportCompleted(boolean importCompleted) {
        this.importCompleted = importCompleted;
    }

    public List<BackupWarning> getWarnings() {
        return warnings;
    }

    public void setWarnings(List<BackupWarning> warnings) {
        this.warnings = warnings != null ? new ArrayList<>(warnings) : new ArrayList<>();
    }
}
