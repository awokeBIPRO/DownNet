package com.downnet.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstallStatusTest {

    @Test
    fun `installer status codes map to user-meaningful failures`() {
        // PackageInstaller.STATUS_FAILURE_* values
        assertEquals(UpdateFailure.Kind.INSTALL_BLOCKED, InstallStatus.failure(2, null).kind)
        assertEquals(UpdateFailure.Kind.INSTALL_INVALID, InstallStatus.failure(4, null).kind)
        assertEquals(UpdateFailure.Kind.INSTALL_CONFLICT, InstallStatus.failure(5, "conflict").kind)
        assertEquals(UpdateFailure.Kind.INSTALL_STORAGE, InstallStatus.failure(6, null).kind)
        assertEquals(UpdateFailure.Kind.INSTALL_INCOMPATIBLE, InstallStatus.failure(7, null).kind)
        assertEquals(UpdateFailure.Kind.INSTALL_TIMEOUT, InstallStatus.failure(8, null).kind)
        assertEquals(UpdateFailure.Kind.INSTALL_FAILED, InstallStatus.failure(1, " ").kind)
        assertEquals("conflict", InstallStatus.failure(5, "conflict").detail)
        assertNull(InstallStatus.failure(1, " ").detail)
    }
}
