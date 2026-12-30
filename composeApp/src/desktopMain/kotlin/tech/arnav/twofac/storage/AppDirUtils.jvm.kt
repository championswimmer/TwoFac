package tech.arnav.twofac.storage

import ca.gosyer.appdirs.AppDirs
import io.github.xxfast.kstore.KStore
import io.github.xxfast.kstore.file.FileCodec
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import tech.arnav.twofac.lib.storage.StoredAccount
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.Path as JavaPath

private val appDirs = AppDirs {
    appName = "TwoFac"
    appAuthor = "tech.arnav"
    macOS.useSpaceBetweenAuthorAndApp = false
}

actual fun createAccountsStore(): KStore<List<StoredAccount>> {
    val dir = appDirs.getUserDataDir()
    val directory = JavaPath.of(dir)
    SystemFileSystem.createDirectories(Path(dir))
    restrictPermissions(directory, "rwx------")

    val filePath = Path(dir, ACCOUNTS_STORAGE_FILE)
    ensureStorageFileExists(filePath)
    restrictPermissions(JavaPath.of(filePath.toString()), "rw-------")
    val delegate = FileCodec(
        file = filePath,
        tempFile = Path(dir, "$ACCOUNTS_STORAGE_FILE.tmp"),
        json = Json { ignoreUnknownKeys = true },
        serializer = ListSerializer(StoredAccount.serializer()),
    )
    return KStore(
        default = emptyList(),
        enableCache = false,
        codec = LockedFileCodec(delegate, JavaPath.of(dir, "$ACCOUNTS_STORAGE_FILE.lock")),
    )
}

actual fun getStoragePath(): String {
    val dir = appDirs.getUserDataDir()
    return Path(dir, ACCOUNTS_STORAGE_FILE).toString()
}

actual suspend fun deleteAccountsStorage(): Boolean {
    val dir = appDirs.getUserDataDir()
    val lockPath = JavaPath.of(dir, "$ACCOUNTS_STORAGE_FILE.lock")
    Files.createDirectories(lockPath.parent)
    return try {
        java.nio.channels.FileChannel.open(
            lockPath,
            java.nio.file.StandardOpenOption.CREATE,
            java.nio.file.StandardOpenOption.WRITE,
        ).use { channel ->
            channel.lock().use {
                deleteStorageFile(Path(dir, ACCOUNTS_STORAGE_FILE))
            }
        }
    } catch (_: Exception) {
        false
    }
}

private fun restrictPermissions(path: JavaPath, permissions: String) {
    try {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions))
    } catch (_: UnsupportedOperationException) {
        // Windows ACLs are enforced by the per-user AppData directory.
    }
}
