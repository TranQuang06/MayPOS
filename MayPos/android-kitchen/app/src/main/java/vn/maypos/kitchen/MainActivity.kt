package vn.maypos.kitchen

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.ViewModelProvider
import vn.maypos.kitchen.config.KitchenConfig
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import vn.maypos.kitchen.data.KitchenRepository
import vn.maypos.kitchen.ui.KitchenApp
import vn.maypos.kitchen.ui.KitchenNotificationCue
import vn.maypos.kitchen.ui.KitchenViewModel

class MainActivity : ComponentActivity() {
    private lateinit var kitchen: KitchenViewModel
    private var notificationCue: KitchenNotificationCue? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        kitchen = ViewModelProvider(this, object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass == KitchenViewModel::class.java)
                @Suppress("UNCHECKED_CAST")
                return KitchenViewModel(KitchenRepository(KitchenConfig.load(applicationContext))) as T
            }
        })[KitchenViewModel::class.java]
        setContent { KitchenApp(kitchen) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                kitchen.state.collect {
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && kitchen.consumeNotificationCue()) {
                        val cue = notificationCue ?: KitchenNotificationCue(this@MainActivity).also { notificationCue = it }
                        cue.play()
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        kitchen.setVisible(true)
    }

    override fun onStop() {
        kitchen.setVisible(false)
        notificationCue?.close()
        notificationCue = null
        super.onStop()
    }
}
