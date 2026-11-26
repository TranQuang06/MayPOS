package vn.maypos.kitchen

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import vn.maypos.kitchen.config.KitchenConfig
import vn.maypos.kitchen.data.KitchenRepository
import vn.maypos.kitchen.ui.KitchenApp
import vn.maypos.kitchen.ui.KitchenViewModel

class MainActivity : ComponentActivity() {
    private lateinit var kitchen: KitchenViewModel
    private var notificationsEnabled by mutableStateOf(false)
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsEnabled = kitchen.notificationsEnabled()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        kitchen = ViewModelProvider(this, object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass == KitchenViewModel::class.java)
                @Suppress("UNCHECKED_CAST")
                return KitchenViewModel(KitchenRepository(KitchenConfig.load(applicationContext)), applicationContext) as T
            }
        })[KitchenViewModel::class.java]
        kitchen.openNotification(intent)
        notificationsEnabled = kitchen.notificationsEnabled()
        setContent { KitchenApp(kitchen, notificationsEnabled, ::enableNotifications) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        kitchen.openNotification(intent)
    }

    private fun enableNotifications() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val preferences = getSharedPreferences("notification_permission", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !preferences.getBoolean("requested", false)
        ) {
            // User initiated, explained inline, never a surprise prompt at login or each resume.
            preferences.edit().putBoolean("requested", true).apply()
            permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startActivity(kitchen.notificationSettingsIntent())
        }
    }

    override fun onResume() {
        super.onResume()
        notificationsEnabled = kitchen.notificationsEnabled()
    }

    override fun onStart() {
        super.onStart()
        kitchen.setVisible(true)
    }

    override fun onStop() {
        kitchen.setVisible(false)
        super.onStop()
    }
}
