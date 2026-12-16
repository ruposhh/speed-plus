package com.speedplus.app

import kotlinx.coroutines.delay
import com.speedplus.app.ui.theme.AppPrefs
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import com.speedplus.app.ui.i18n.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.speedplus.app.ui.dns.DnsScreen
import com.speedplus.app.ui.home.HomeScreen
import com.speedplus.app.ui.modes.ModesScreen
import com.speedplus.app.ui.optimize.OptimizeScreen
import com.speedplus.app.ui.settings.SettingsScreen
import com.speedplus.app.ui.speed.SpeedScreen
import com.speedplus.app.ui.theme.SpColors
import com.speedplus.app.ui.theme.SpeedPlusTheme

private data class NavTab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    NavTab("Home", Icons.Filled.Home),
    NavTab("Speed", Icons.Filled.Refresh),
    NavTab("DNS", Icons.Filled.Search),
    NavTab("Modes", Icons.Filled.Star),
    NavTab("Settings", Icons.Filled.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppPrefs.load(this)
        com.speedplus.app.core.network.Endpoints.load(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            SpeedPlusTheme {
                var selected by rememberSaveable { mutableIntStateOf(0) }
                var showOptimize by rememberSaveable { mutableStateOf(false) }
                var intro by rememberSaveable { mutableStateOf(true) }
                if (intro) {
                    val fade = remember { Animatable(0f) }
                    LaunchedEffect(Unit) {
                        fade.animateTo(1f, tween(600))
                        delay(800)
                        intro = false
                    }
                    Box(
                        Modifier.fillMaxSize().background(SpColors.Background),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.sp_wordmark),
                            contentDescription = "Speed Plus",
                            modifier = Modifier
                                .fillMaxWidth(0.7f)
                                .alpha(fade.value)
                                .scale(0.85f + 0.15f * fade.value)
                        )
                    }
                } else Scaffold(
                    containerColor = SpColors.Background,
                    bottomBar = {
                        if (!showOptimize) NavigationBar(containerColor = SpColors.Surface) {
                            tabs.forEachIndexed { index, tab ->
                                NavigationBarItem(
                                    selected = selected == index,
                                    onClick = { selected = index },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = SpColors.Accent,
                                        selectedTextColor = SpColors.Accent,
                                        indicatorColor = SpColors.SurfaceHigh,
                                        unselectedIconColor = SpColors.TextSecondary,
                                        unselectedTextColor = SpColors.TextSecondary
                                    )
                                )
                            }
                        }
                    }
                ) { padding ->
                    val m = Modifier.padding(padding)
                    if (showOptimize) {
                        OptimizeScreen(modifier = m, onClose = { showOptimize = false })
                    } else when (selected) {
                        0 -> HomeScreen(modifier = m, onOptimize = { showOptimize = true })
                        1 -> SpeedScreen(modifier = m)
                        2 -> DnsScreen(modifier = m)
                        3 -> ModesScreen(modifier = m)
                        else -> SettingsScreen(modifier = m)
                    }
                }
            }
        }
    }
}
