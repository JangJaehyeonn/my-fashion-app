package com.fashionapp.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.fashionapp.ui.navigation.Route
import com.fashionapp.ui.theme.WearonColors

// subRoutes: screens opened from the tab that keep the tab selected (e.g. fitting from the shopping home)
data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val subRoutes: List<String> = emptyList()
) {
    fun matches(route: String?) = route == this.route || route in subRoutes
}

@Composable
fun BottomNavBar(navController: NavController) {
    val items = listOf(
        BottomNavItem(Route.HOME, "코디", Icons.Default.AutoAwesome),
        BottomNavItem(Route.CLOSET, "옷장", Icons.Default.Checkroom),
        BottomNavItem(Route.SHOPPING, "비교", Icons.Default.CameraAlt, subRoutes = listOf(Route.FITTING)),
        BottomNavItem(Route.MYPAGE, "마이", Icons.Default.Person),
    )

    val currentRoute by navController.currentBackStackEntryAsState().let {
        val state = it.value
        androidx.compose.runtime.remember(state) { androidx.compose.runtime.mutableStateOf(state?.destination?.route) }
    }

    Column {
    Box(Modifier.fillMaxWidth().height(1.dp).background(WearonColors.Line))
    NavigationBar(containerColor = WearonColors.White, tonalElevation = 0.dp) {
        items.forEach { item ->
            NavigationBarItem(
                selected = item.matches(currentRoute),
                onClick = {
                    if (item.matches(currentRoute)) {
                        // Tapping the selected tab from one of its sub screens goes back to the tab root
                        if (currentRoute != item.route) navController.popBackStack(item.route, inclusive = false)
                    } else {
                        navController.navigate(item.route) {
                            popUpTo(Route.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                },
                icon = { Icon(item.icon, contentDescription = item.label) },
                label = { Text(item.label, fontSize = 11.sp, fontWeight = FontWeight.Medium) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = WearonColors.Accent,
                    selectedTextColor = WearonColors.Accent,
                    indicatorColor = Color.Transparent,
                    unselectedIconColor = WearonColors.SubText,
                    unselectedTextColor = WearonColors.SubText
                )
            )
        }
    }
    }
}
