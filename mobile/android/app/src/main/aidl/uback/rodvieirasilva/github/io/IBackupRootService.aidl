package uback.rodvieirasilva.github.io;

import uback.rodvieirasilva.github.io.IBackupCallback;

/**
 * Interface of the backup engine running inside the root process.
 * The job configuration travels as a file path, never over Binder.
 */
interface IBackupRootService {
    void startJob(String configPath);
    void cancelJob();
    void registerCallback(IBackupCallback callback);
    void unregisterCallback(IBackupCallback callback);
}
