package tech.arnav.twofac.cli.storage

import kotlinx.io.Buffer
import kotlinx.io.buffered
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

enum class CliStorageBackend(val cliValue: String) {
    AUTO("auto"),
    DESKTOP("desktop"),
    STANDALONE("standalone");

    companion object {
        fun fromCliValue(value: String?): CliStorageBackend? {
            return entries.firstOrNull { it.cliValue == value }
        }
    }
}

data class CliConfig(
    val storageBackend: CliStorageBackend = CliStorageBackend.AUTO,
    val issuerIconsEnabled: Boolean = true,
)

object CliConfigStore {
    private val backendRegex = Regex("\"storageBackend\"\\s*:\\s*\"([^\"]+)\"")
    private val issuerIconsEnabledRegex = Regex("\"issuerIconsEnabled\"\\s*:\\s*(true|false)")

    fun read(): CliConfig {
        val path = AppDirUtils.getCliConfigFilePath()
        if (!SystemFileSystem.exists(path)) return CliConfig()

        return runCatching {
            val raw = readFile(path)
            val backend = backendRegex.find(raw)?.groupValues?.getOrNull(1)
            val issuerIconsEnabled = issuerIconsEnabledRegex.find(raw)?.groupValues?.getOrNull(1)?.toBooleanStrictOrNull()
            CliConfig(
                storageBackend = CliStorageBackend.fromCliValue(backend) ?: CliStorageBackend.AUTO,
                issuerIconsEnabled = issuerIconsEnabled ?: true,
            )
        }.getOrDefault(CliConfig())
    }

    fun write(config: CliConfig): Boolean {
        val path = AppDirUtils.getCliConfigFilePath(forceCreate = true)
        val json = """
            {
              "storageBackend": "${config.storageBackend.cliValue}",
              "issuerIconsEnabled": ${config.issuerIconsEnabled}
            }
        """.trimIndent()

        return runCatching {
            SystemFileSystem.sink(path).buffered().use { sink ->
                sink.write(json.encodeToByteArray())
                sink.flush()
            }
            true
        }.getOrDefault(false)
    }

    private fun readFile(path: kotlinx.io.files.Path): String {
        val buffer = Buffer()
        SystemFileSystem.source(path).buffered().use { source ->
            source.transferTo(buffer)
        }
        return buffer.readByteArray().decodeToString()
    }
}
