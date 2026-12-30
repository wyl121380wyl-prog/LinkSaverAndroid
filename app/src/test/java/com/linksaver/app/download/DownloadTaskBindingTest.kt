package com.linksaver.app.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadTaskBindingTest {
    private fun task(id: String, status: String) = DownloadRepository.Task(
        id = id,
        title = "file.mp4",
        status = status,
        progress = if (status == "已完成") 100 else 0,
        downloadedBytes = 0L,
        totalBytes = 0L,
        mimeType = "video/mp4",
        localUri = null
    )

    @Test
    fun removesCandidateBindingsWhenLibraryTaskWasDeleted() {
        val bindings = mapOf(
            "https://cdn.example/a.mp4" to "task-a",
            "https://cdn.example/b.mp3" to "task-b"
        )
        val existing = listOf(task("task-b", "下载中"))

        assertEquals(
            mapOf("https://cdn.example/b.mp3" to "task-b"),
            retainExistingCandidateTaskIds(bindings, existing)
        )
    }

    @Test
    fun keepsExistingCompletedTaskUntilItsRecordIsRemoved() {
        val bindings = mapOf("https://cdn.example/a.jpg" to "task-a")
        val existing = listOf(task("task-a", "已完成"))

        assertEquals(bindings, retainExistingCandidateTaskIds(bindings, existing))
    }

    @Test
    fun emptyTaskListClearsAllStaleCandidateBindings() {
        val bindings = mapOf("https://cdn.example/a.mp4" to "deleted-task")
        assertEquals(emptyMap<String, String>(), retainExistingCandidateTaskIds(bindings, emptyList()))
    }
}
