package com.novaone.agent.autonomy

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class WorkspacePathPolicyTest {
    private val root = Files.createTempDirectory("nova-workspace-test").toFile()

    @After fun cleanUp() {
        root.deleteRecursively()
    }

    @Test fun acceptsRelativeProjectFile() {
        val resolved = WorkspacePathPolicy.resolve(root, "project/scripts/main.gd")
        assertNotNull(resolved)
        assertEquals(File(root, "project/scripts/main.gd").canonicalFile, resolved)
    }

    @Test fun rejectsParentTraversalOutsideWorkspace() {
        assertNull(WorkspacePathPolicy.resolve(root, "../../outside.txt"))
    }

    @Test fun rejectsAbsolutePaths() {
        assertNull(WorkspacePathPolicy.resolve(root, File(root, "outside.txt").absolutePath))
    }

    @Test fun rejectsDriveAndUriLikePaths() {
        assertNull(WorkspacePathPolicy.resolve(root, "C:/private/data.txt"))
        assertNull(WorkspacePathPolicy.resolve(root, "content://provider/item"))
    }

    @Test fun permitsNormalizedPathThatRemainsInsideWorkspace() {
        val resolved = WorkspacePathPolicy.resolve(root, "project/temp/../main.gd")
        assertEquals(File(root, "project/main.gd").canonicalFile, resolved)
    }
}
