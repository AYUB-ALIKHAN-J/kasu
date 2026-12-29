package com.example.expensetracker.ui.upi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.expensetracker.data.prefs.ThemePreference
import com.example.expensetracker.ui.theme.ExpenseTrackerTheme
import kotlinx.coroutines.launch

class UpiOcrDebugActivity : ComponentActivity() {
    private val themePreference by lazy { ThemePreference(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ExpenseTrackerTheme {
                UpiOcrDebugScreen(
                    onBack = ::finish,
                    onHideDiagnostics = {
                        lifecycleScope.launch {
                            themePreference.setDiagnosticsUnlocked(false)
                            finish()
                        }
                    },
                )
            }
        }
    }
}
