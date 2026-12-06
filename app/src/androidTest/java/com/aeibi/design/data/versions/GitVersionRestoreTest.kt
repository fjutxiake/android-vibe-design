package com.aeibi.design.data.versions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.aeibi.design.data.projects.ProjectRepository
import com.aeibi.design.data.versions.git.Libgit2Repository
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class GitVersionRestoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun restorePreservesIgnoredFilesUnderUnchangedRules() = runTest {
        val (projectId, workspace, storage) = fixture()
        File(workspace, ".gitignore").writeText("settings.local\ncache/\n")
        File(workspace, "index.html").writeText("historical page")
        val snapshot = storage.snapshot(projectId, "initial", VersionTrigger.INIT)

        File(workspace, "index.html").writeText("new page")
        storage.snapshot(projectId, "updated page", VersionTrigger.MANUAL)
        val localSettings = File(workspace, "settings.local").apply { writeText("local settings") }
        val nested = File(workspace, "cache/outer/inner.bin").apply {
            parentFile?.mkdirs()
            writeText("local cache")
        }

        storage.restore(projectId, snapshot.id, "restore")

        assertEquals("historical page", File(workspace, "index.html").readText())
        assertEquals("local settings", localSettings.readText())
        assertEquals("local cache", nested.readText())
        val restored = restoredTree(projectId, workspace, storage)
        assertFalse(File(restored, "settings.local").exists())
        assertFalse(File(restored, "cache").exists())
        assertFalse(storage.hasUncommittedChanges(projectId))
    }

    @Test
    fun restoreRejectsCollisionWithAnIgnoredFile() = runTest {
        val (projectId, workspace, storage) = fixture()
        val path = File(workspace, "settings.local")
        path.writeText("tracked value")
        val snapshot = storage.snapshot(projectId, "initial", VersionTrigger.INIT)
        check(path.delete())
        val rules = File(workspace, ".gitignore").apply { writeText("settings.local\n") }
        storage.snapshot(projectId, "ignore settings", VersionTrigger.MANUAL)
        path.writeText("local settings")
        assertFalse(storage.hasUncommittedChanges(projectId))
        val original = storage.listVersions(projectId)

        val error = runCatching { storage.restore(projectId, snapshot.id, "restore") }.exceptionOrNull()

        assertTrue(error?.message.orEmpty(), error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("settings.local conflicts with the snapshot"))
        assertEquals("local settings", path.readText())
        assertEquals("settings.local\n", rules.readText())
        assertEquals(original, storage.listVersions(projectId))
        assertFalse(storage.hasUncommittedChanges(projectId))
    }

    @Test
    fun restoreRejectsOlderRulesThatExposeAnIgnoredFile() = runTest {
        val (projectId, workspace, storage) = fixture()
        File(workspace, "index.html").writeText("historical page")
        val snapshot = storage.snapshot(projectId, "initial", VersionTrigger.INIT)
        File(workspace, "index.html").writeText("new page")
        val rules = File(workspace, ".gitignore").apply { writeText("settings.local\n") }
        storage.snapshot(projectId, "ignore settings", VersionTrigger.MANUAL)
        val local = File(workspace, "settings.local").apply { writeText("local settings") }
        assertFalse(storage.hasUncommittedChanges(projectId))
        val original = storage.listVersions(projectId)

        val error = runCatching { storage.restore(projectId, snapshot.id, "restore") }.exceptionOrNull()

        assertTrue(error?.message.orEmpty(), error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("settings.local would no longer be ignored"))
        assertEquals("local settings", local.readText())
        assertEquals("settings.local\n", rules.readText())
        assertEquals("new page", File(workspace, "index.html").readText())
        assertEquals(original, storage.listVersions(projectId))
        assertFalse(storage.hasUncommittedChanges(projectId))
    }

    @Test
    fun restoreRejectsAnIgnoredNestedRepositoryItCannotEnumerate() = runTest {
        val (projectId, workspace, storage) = fixture()
        File(workspace, ".gitignore").writeText("local-copy/\n")
        val snapshot = storage.snapshot(projectId, "initial", VersionTrigger.INIT)
        val local = File(workspace, "local-copy")
        val gitDir = File(local, ".git")
        Libgit2Repository.openOrInit(local, gitDir).use { nested ->
            File(local, "notes.txt").writeText("local notes")
            nested.commitAll("local snapshot")
        }
        assertFalse(storage.hasUncommittedChanges(projectId))
        val original = storage.listVersions(projectId)

        val error = runCatching { storage.restore(projectId, snapshot.id, "restore") }.exceptionOrNull()

        assertTrue(error?.message.orEmpty(), error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("local-copy could not be fully enumerated"))
        assertEquals("local notes", File(local, "notes.txt").readText())
        assertTrue(gitDir.isDirectory)
        assertEquals(original, storage.listVersions(projectId))
        assertFalse(storage.hasUncommittedChanges(projectId))
    }

    @Test
    fun restoreRecordsFilesTrackedByTargetEvenIfTheyMatchItsIgnoreRules() = runTest {
        val (projectId, workspace, storage) = fixture()
        val tracked = File(workspace, "settings.local").apply { writeText("tracked value") }
        storage.snapshot(projectId, "track settings", VersionTrigger.INIT)
        File(workspace, ".gitignore").writeText("settings.local\n")
        val snapshot = storage.snapshot(projectId, "ignore other settings", VersionTrigger.MANUAL)
        check(tracked.delete())
        storage.snapshot(projectId, "remove settings", VersionTrigger.MANUAL)

        storage.restore(projectId, snapshot.id, "restore")

        assertEquals("tracked value", tracked.readText())
        assertEquals("tracked value", File(restoredTree(projectId, workspace, storage), "settings.local").readText())
        assertFalse(storage.hasUncommittedChanges(projectId))
    }

    private suspend fun fixture(): Triple<String, File, GitVersionStorage> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dispatcher = UnconfinedTestDispatcher()
        val repository = ProjectRepository(
            temporaryFolder.newFolder(),
            context.contentResolver,
            context.assets,
            dispatcher
        )
        val project = repository.createProject("Test project", "", null)
        repository.markInitialized(project.id)
        return Triple(project.id, repository.workspaceDirectory(project.id), GitVersionStorage(repository, dispatcher))
    }

    private suspend fun restoredTree(projectId: String, workspace: File, storage: GitVersionStorage): File {
        val head = storage.listVersions(projectId).first()
        assertEquals(VersionTrigger.RESTORE, head.trigger)
        val target = temporaryFolder.newFolder()
        Libgit2Repository.openOrInit(workspace, File(workspace.parentFile, "versions.git")).use { repo ->
            repo.checkoutTreeTo(head.id, target)
        }
        return target
    }
}
