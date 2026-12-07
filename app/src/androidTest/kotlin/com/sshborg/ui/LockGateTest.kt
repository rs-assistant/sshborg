package com.sshborg.ui

import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sshborg.MainActivity
import com.sshborg.R
import com.sshborg.TestApp
import com.sshborg.data.AppPreferences
import com.sshborg.service.SessionManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LockGateTest {
    @Before fun arrange() = TestApp.asReturningUser()

    @Test fun legacyDeviceCredentialPreferenceCannotExposeTheApp() {
        try {
            runBlocking { TestApp.app.appPreferences.setLockMode(AppPreferences.LOCK_DEVICE) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(View.INVISIBLE, activity.findViewById<View>(R.id.protected_app_content).visibility)
                    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.biometric_lock_content).visibility)
                }
            }
        } finally {
            runBlocking { TestApp.app.appPreferences.setLockMode(AppPreferences.LOCK_NONE) }
        }
    }

    @Test fun lockingAndReturningKeepsTheRegisteredSession() {
        val manager = TestApp.app.sessionManager
        val id = manager.create(-1, "Lock lifecycle fixture", SessionManager.SessionType.Sftp)
        manager.update(id) { it.copy(status = SessionManager.Status.Connected) }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.moveToState(Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                scenario.onActivity { activity ->
                    assertEquals(View.INVISIBLE, activity.findViewById<View>(R.id.protected_app_content).visibility)
                    assertEquals(SessionManager.Status.Connected, manager.get(id)?.status)
                }
            }
        } finally {
            manager.remove(id)
        }
    }
}
