# Optional desktop JVM classes referenced by smbj / mbassador / BouncyCastle not used on Android
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn org.bouncycastle.**

# Keep SMBJ & MBassador reflective handlers used at runtime for SMB2/SMB3
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }

-keep class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**

# WorkManager instantiates its Room database and workers reflectively.
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# libsu: the root service is loaded by app_process, not the app class loader.
-keep class com.topjohnwu.superuser.** { *; }
-keep class uback.rodvieirasilva.github.io.backup.BackupRootService { *; }
-keep class uback.rodvieirasilva.github.io.IBackupRootService { *; }
-keep class uback.rodvieirasilva.github.io.IBackupRootService$* { *; }
-keep class uback.rodvieirasilva.github.io.IBackupCallback { *; }
-keep class uback.rodvieirasilva.github.io.IBackupCallback$* { *; }
