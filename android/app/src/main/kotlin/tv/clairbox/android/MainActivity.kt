package tv.clairbox.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import tv.clairbox.android.ui.ClairboxRoot
import tv.clairbox.android.ui.theme.ClairboxTheme

/** The only activity: every step is a Compose screen driven by [ClairboxViewModel]. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val dependencies = AppContainer.get(this)
        setContent {
            ClairboxTheme {
                val model: ClairboxViewModel = viewModel(factory = ClairboxViewModel.factory(dependencies))
                ClairboxRoot(model)
            }
        }
    }
}
