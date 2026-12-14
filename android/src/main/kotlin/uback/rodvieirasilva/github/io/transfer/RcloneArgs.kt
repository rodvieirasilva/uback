package uback.rodvieirasilva.github.io.transfer

/**
 * Pure argument construction for the optional rclone engine.
 *
 * Precedence: generated args (source/destination/config) < `[rclone].args` <
 * per-job `rclone_args`. rclone lets the last occurrence of a flag win, so
 * user-provided flags override the generated ones by design. The root flag
 * follows: per-job `rclone_root` > `[rclone].root` > false.
 */
object RcloneArgs {
    const val ENGINE_SMB = "smb"
    const val ENGINE_RCLONE = "rclone"

    /** The engine a window should use once the build/config gates are applied. */
    fun resolveEngine(
        jobEngine: String?,
        rcloneEnabled: Boolean,
        binaryAvailable: Boolean,
    ): String = if (
        jobEngine == ENGINE_RCLONE && rcloneEnabled && binaryAvailable
    ) {
        ENGINE_RCLONE
    } else {
        ENGINE_SMB
    }

    /** Per-job root flag: job override > global > false. */
    fun useRoot(jobRoot: Boolean?, globalRoot: Boolean): Boolean = jobRoot ?: globalRoot

    /**
     * argv for `rclone copy` (the binary itself excluded). [source] is the local
     * root directory, [remoteDest] the SMB target of that root.
     */
    fun copyArgs(
        localSource: String,
        remoteDest: String,
        configPath: String,
        cacheDir: String,
        globalArgs: List<String> = emptyList(),
        jobArgs: List<String> = emptyList(),
    ): List<String> = buildList {
        add("copy")
        add(localSource)
        add(remoteDest)
        add("--config"); add(configPath)
        add("--cache-dir"); add(cacheDir)
        add("--use-json-log")
        add("-v")
        add("--stats"); add("5s")
        add("--stats-one-line")
        addAll(globalArgs)
        addAll(jobArgs)
    }

    /** argv for the post-copy read-back `rclone check --one-way` (content comparison). */
    fun checkArgs(
        localSource: String,
        remoteDest: String,
        configPath: String,
        cacheDir: String,
        globalArgs: List<String> = emptyList(),
        jobArgs: List<String> = emptyList(),
    ): List<String> = buildList {
        add("check")
        add(localSource)
        add(remoteDest)
        add("--one-way")
        add("--config"); add(configPath)
        add("--cache-dir"); add(cacheDir)
        add("--use-json-log")
        addAll(globalArgs.filter { it != "--immutable" })
        addAll(jobArgs.filter { it != "--immutable" })
    }
}
