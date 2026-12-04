package no.drageridder.levels.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { DrageridderTheme { App() } }
    }
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF8B5A2B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF2DFC4),
    onPrimaryContainer = Color(0xFF2E1B08),
    secondary = Color(0xFF6B7F3A),
    secondaryContainer = Color(0xFFE2EBC6),
    background = Color(0xFFFBF7F0),
    surface = Color(0xFFFBF7F0),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE7B88A),
    onPrimary = Color(0xFF462A0F),
    primaryContainer = Color(0xFF6A4321),
    onPrimaryContainer = Color(0xFFFFDDBF),
    secondary = Color(0xFFC3D18F),
    background = Color(0xFF1E1B18),
    surface = Color(0xFF1E1B18),
)

@Composable
fun DrageridderTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Level", Icons.Default.Home),
    Tab("Cards", Icons.Default.Build),
    Tab("Monsters", Icons.Default.Face),
    Tab("Saved", Icons.Default.List),
)

@Composable
fun App(vm: AppViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val bottomBar: @Composable () -> Unit = {
        NavigationBar {
            tabs.forEachIndexed { i, t ->
                NavigationBarItem(
                    selected = tab == i,
                    onClick = { tab = i },
                    icon = { Icon(t.icon, t.label) },
                    label = { Text(t.label) },
                )
            }
        }
    }
    when (tab) {
        0 -> LevelScreen(vm, snackbar, bottomBar)
        1 -> CardsScreen(vm, bottomBar)
        2 -> ContentScreen(vm, bottomBar)
        else -> SavedScreen(vm, onOpen = { tab = 0 }, bottomBar = bottomBar)
    }
}
