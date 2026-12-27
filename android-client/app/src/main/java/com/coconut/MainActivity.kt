package com.coconut

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import com.coconut.ui.AppThemeMode
import com.coconut.ui.CoconutApp
import com.coconut.ui.LemonTheme
import com.coconut.ui.MainViewModel
import com.coconut.ui.ThemePreferences
import com.coconut.ui.theme.LemonParityTheme

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val mode by ThemePreferences.themeModeFlow.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (mode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> systemDark
            }
            LemonTheme {
                LemonParityTheme(darkTheme = isDark) {
                    CoconutApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
        (application as? CoconutApplication)?.triggerInstantSync(delayMs = 150L)
    }
}
