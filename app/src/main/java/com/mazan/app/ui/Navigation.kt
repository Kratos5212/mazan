package com.mazan.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mazan.app.MazanApp
import com.mazan.app.R
import com.mazan.app.data.AppSettings
import com.mazan.app.ui.home.HomeScreen
import com.mazan.app.ui.importer.ImportScreen
import com.mazan.app.ui.jobs.JobEditorScreen
import com.mazan.app.ui.jobs.JobsScreen
import com.mazan.app.ui.onboarding.OnboardingScreen
import com.mazan.app.ui.pay.PayScreen
import com.mazan.app.ui.pay.PayslipCheckScreen
import com.mazan.app.ui.pay.PayslipEditorScreen
import com.mazan.app.ui.payments.PaymentEditorScreen
import com.mazan.app.ui.payments.PaymentsScreen
import com.mazan.app.ui.settings.LawParamsScreen
import com.mazan.app.ui.settings.SettingsScreen
import com.mazan.app.ui.shifts.ShiftEditorScreen
import com.mazan.app.ui.shifts.ShiftsScreen
import com.mazan.app.ui.theme.MazanTheme
import kotlinx.coroutines.flow.MutableStateFlow

private data class Tab(val route: String, val label: Int, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab("home", R.string.tab_home, Icons.Outlined.Home, Icons.Filled.Home),
    Tab("shifts", R.string.tab_shifts, Icons.Outlined.AccessTime, Icons.Filled.AccessTime),
    Tab("pay", R.string.tab_pay, Icons.Outlined.AccountBalanceWallet, Icons.Filled.AccountBalanceWallet),
    Tab("payments", R.string.tab_payments, Icons.Outlined.ReceiptLong, Icons.Filled.ReceiptLong),
)

/** Navigation helpers shared by screens. */
object Routes {
    fun shift(id: Long = 0, date: String? = null, jobId: Long = 0, kind: String = "") = "shift?id=$id&date=${date ?: ""}&jobId=$jobId&kind=$kind"
    fun job(id: Long = 0) = "job?id=$id"
    fun payment(id: Long = 0, insurance: Boolean = false) = "payment?id=$id&insurance=$insurance"
    fun payslip(id: Long = 0, jobId: Long = 0, month: String = "") = "payslip?id=$id&jobId=$jobId&month=$month"
    fun payslipCheck(id: Long) = "payslip_check/$id"
    fun law(year: Int) = "law/$year"
}

@Composable
fun MazanRoot(pendingRoute: MutableStateFlow<String?>) {
    val app = LocalContext.current.applicationContext as MazanApp
    val settings by app.container.settings.settings.collectAsState(initial = null)
    val s = settings
    MazanTheme(s?.themeMode ?: com.mazan.app.data.ThemeMode.SYSTEM) {
        Surface(color = MaterialTheme.colorScheme.background) {
            if (s != null) AppNav(s, pendingRoute)
        }
    }
}

@Composable
private fun AppNav(settings: AppSettings, pendingRoute: MutableStateFlow<String?>) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    val route by pendingRoute.collectAsState()

    LaunchedEffect(route, settings.onboardingDone) {
        val r = route ?: return@LaunchedEffect
        if (!settings.onboardingDone) return@LaunchedEffect
        pendingRoute.value = null
        if (tabs.any { it.route == r }) nav.navigateTab(r) else nav.navigate(r)
    }

    val start = androidx.compose.runtime.remember { if (settings.onboardingDone) "home" else "onboarding" }

    Scaffold(
        bottomBar = {
            if (tabs.any { it.route == current }) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    tabs.forEach { t ->
                        val selected = current == t.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = { nav.navigateTab(t.route) },
                            icon = { Icon(if (selected) t.selectedIcon else t.icon, null) },
                            label = { Text(stringResource(t.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = start,
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
        ) {
            composable("onboarding") {
                OnboardingScreen(onDone = {
                    nav.navigate("home") { popUpTo("onboarding") { inclusive = true } }
                })
            }
            composable("home") { HomeScreen(nav) }
            composable("shifts") { ShiftsScreen(nav) }
            composable("pay") { PayScreen(nav) }
            composable("payments") { PaymentsScreen(nav) }
            composable(
                "shift?id={id}&date={date}&jobId={jobId}&kind={kind}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("date") { type = NavType.StringType; defaultValue = "" },
                    navArgument("jobId") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("kind") { type = NavType.StringType; defaultValue = "" },
                ),
            ) {
                ShiftEditorScreen(
                    id = it.arguments!!.getLong("id"),
                    date = it.arguments!!.getString("date").orEmpty(),
                    jobId = it.arguments!!.getLong("jobId"),
                    presetKind = it.arguments!!.getString("kind").orEmpty(),
                    onDone = { nav.popBackStack() },
                )
            }
            composable("jobs") { JobsScreen(nav) }
            composable("job?id={id}", arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = 0L })) {
                JobEditorScreen(id = it.arguments!!.getLong("id"), onDone = { nav.popBackStack() })
            }
            composable(
                "payment?id={id}&insurance={insurance}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("insurance") { type = NavType.BoolType; defaultValue = false },
                ),
            ) {
                PaymentEditorScreen(id = it.arguments!!.getLong("id"), insurance = it.arguments!!.getBoolean("insurance"), onDone = { nav.popBackStack() })
            }
            composable(
                "payslip?id={id}&jobId={jobId}&month={month}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("jobId") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("month") { type = NavType.StringType; defaultValue = "" },
                ),
            ) {
                PayslipEditorScreen(
                    id = it.arguments!!.getLong("id"), jobId = it.arguments!!.getLong("jobId"),
                    month = it.arguments!!.getString("month").orEmpty(),
                    onDone = { savedId -> nav.popBackStack(); if (savedId > 0) nav.navigate(Routes.payslipCheck(savedId)) },
                )
            }
            composable("payslip_check/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                PayslipCheckScreen(it.arguments!!.getLong("id"), nav)
            }
            composable("settings") { SettingsScreen(nav) }
            composable("law/{year}", arguments = listOf(navArgument("year") { type = NavType.IntType })) {
                LawParamsScreen(it.arguments!!.getInt("year"), onDone = { nav.popBackStack() })
            }
            composable("import") { ImportScreen(nav) }
        }
    }
}

fun androidx.navigation.NavController.navigateTab(route: String) {
    navigate(route) {
        popUpTo("home") { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
