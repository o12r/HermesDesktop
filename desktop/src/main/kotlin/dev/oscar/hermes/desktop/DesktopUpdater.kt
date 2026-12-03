package dev.oscar.hermes.desktop

import dev.oscar.hermes.Hotfix
import dev.oscar.hermes.UpdateInfo
import dev.oscar.hermes.Updater
import java.io.File

/**
 * Update mechanism stub. [check] reports "no update" and [install] throws until the release pipeline exists
 * (GitHub Releases + MSI). The interface is the one the UI uses, so only this class changes later.
 */
class DesktopUpdater(private val dataDir: File) : Updater {
    override val currentCode: Int = 1
    override val currentName: String = "1.0.0"

    override suspend fun check(): UpdateInfo? = null

    override suspend fun hotfix(): Hotfix = Hotfix.NONE

    override suspend fun install(u: UpdateInfo, progress: (Int) -> Unit) {
        throw UnsupportedOperationException("In-app update install is not implemented on desktop yet")
    }

    override fun downloadedSize(): Long = 0L

    override fun deleteFiles() {
        File(dataDir, "update").deleteRecursively()
    }
}
