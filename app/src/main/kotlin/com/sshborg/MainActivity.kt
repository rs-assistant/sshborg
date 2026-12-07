package com.sshborg

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.sshborg.data.ConnectionAuthorization
import com.sshborg.ui.common.hideKeyboard
import com.sshborg.ui.lock.SystemLockScreen
import com.sshborg.ui.theme.SshBorgTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var appContent: ComposeView
    private lateinit var lockContent: ComposeView
    private var unlockJob: Job? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) lock()
        }
    }

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val app = application as SshBorgApp
        app.lockGateUp = true
        ConnectionAuthorization.register(this)
        ContextCompat.registerReceiver(
            this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        appContent = ComposeView(this).apply {
            id = R.id.protected_app_content
            visibility = View.INVISIBLE
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val nightMode by app.appPreferences.nightMode.collectAsState(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                val navController = rememberNavController()
                val screenState = rememberSaveableStateHolder()
                SshBorgTheme(nightMode = nightMode) {
                    // Compose dialogs own separate windows. Remove the protected content
                    // from composition while locked so none of its dialogs can stay open.
                    if (!app.lockGateUp) screenState.SaveableStateProvider("navigation") {
                        AppNavigation(navController)
                    }
                }
            }
        }
        lockContent = ComposeView(this).apply {
            id = R.id.biometric_lock_content
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val nightMode by app.appPreferences.nightMode.collectAsState(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                SshBorgTheme(nightMode = nightMode) {
                    SystemLockScreen(onUnlock = ::requestUnlock)
                    BackHandler(enabled = app.lockGateUp) { moveTaskToBack(true) }
                }
            }
        }
        setContentView(FrameLayout(this).apply {
            addView(appContent, FrameLayout.LayoutParams(-1, -1))
            addView(lockContent, FrameLayout.LayoutParams(-1, -1))
        })
    }

    override fun onPostResume() {
        super.onPostResume()
        if (lockContent.visibility == View.VISIBLE) lockContent.post { requestUnlock() }
    }

    override fun onStop() {
        lock()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(screenOff)
        ConnectionAuthorization.unregister(this)
        super.onDestroy()
    }

    private fun lock() {
        (application as SshBorgApp).lockGateUp = true
        unlockJob?.cancel()
        ConnectionAuthorization.lock(this)
        appContent.clearFocus()
        hideKeyboard(appContent)
        // Sessions are owned by the application. Hide the view immediately, before recomposition.
        appContent.visibility = View.INVISIBLE
        lockContent.visibility = View.VISIBLE
    }

    private fun requestUnlock() {
        if (lockContent.visibility != View.VISIBLE || unlockJob?.isActive == true) return
        unlockJob = lifecycleScope.launch {
            if (!ConnectionAuthorization.unlockApp()) return@launch
            (application as SshBorgApp).lockGateUp = false
            appContent.visibility = View.VISIBLE
            lockContent.visibility = View.GONE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED &&
                !getPreferences(MODE_PRIVATE).getBoolean("asked_notifications", false)
            ) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notifications", true).apply()
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
