package uback.rodvieirasilva.github.io;

/**
 * Progress events streamed from the root process back to the app.
 * Lightweight primitives only - never file bytes or file lists.
 */
interface IBackupCallback {
    void onProgress(int processed, int total, long bytesDone, String currentFile);
    void onFinished(int status, int transferred, int skipped, int failed, String errorsJson);
}
