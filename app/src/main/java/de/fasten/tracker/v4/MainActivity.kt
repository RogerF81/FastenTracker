package de.fasten.tracker.v4

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import de.fasten.tracker.v4.platform.Reminders
import de.fasten.tracker.v4.ui.AppViewModel
import de.fasten.tracker.v4.ui.MainScreen
import de.fasten.tracker.v4.ui.theme.FastenTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent { FastenTheme { MainScreen(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    private fun handleIntent(i: Intent?) {
        val type = i?.getStringExtra(Reminders.EXTRA_OPEN) ?: return
        i.removeExtra(Reminders.EXTRA_OPEN)
        vm.handleOpenExtra(type)
    }
}
