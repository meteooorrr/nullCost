package com.nullcost.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.ui.LocalSuppressNextPrivacyRelock
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.ThemeController
import com.nullcost.core.ui.rememberPrivacyMaskController
import com.nullcost.feature.assets.ASSETS_ROUTE
import com.nullcost.feature.assets.AssetsRepository
import com.nullcost.feature.assets.AssetsRoute
import com.nullcost.feature.assets.LoanRepository
import com.nullcost.feature.assets.SavingsPlanRepository
import com.nullcost.feature.ledger.LEDGER_ROUTE
import com.nullcost.feature.ledger.LedgerRepository
import com.nullcost.feature.ledger.LedgerRoute
import com.nullcost.feature.ledger.ReceiptOcrRecognizer
import com.nullcost.feature.ledger.ReceiptScreenshotArchiver
import com.nullcost.feature.settings.BillImportRepository
import com.nullcost.feature.settings.CategoryTagRepository
import com.nullcost.feature.settings.MigrationBackupRepository
import com.nullcost.feature.settings.PrivacyLockController
import com.nullcost.feature.settings.PrivacyLockOverlay
import com.nullcost.feature.settings.SETTINGS_ROUTE
import com.nullcost.feature.settings.SettingsRoute
import com.nullcost.feature.stats.STATS_ROUTE
import com.nullcost.feature.stats.StatsRepository
import com.nullcost.feature.stats.StatsRoute

class MainActivity : FragmentActivity() {
    private lateinit var privacyLockController: PrivacyLockController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as NullCostApplication).container
        privacyLockController = container.privacyLockController
        val initialLockState = privacyLockController.state.value
        applyWindowSecurityFlag(initialLockState.flagSecureEnabled || initialLockState.isLocked)

        setContent {
            val themePreferences by container.themeController.preferences.collectAsState()
            val isDarkTheme = themePreferences.resolveDarkTheme(systemInDarkTheme = isSystemInDarkTheme())

            NullCostTheme(
                darkTheme = isDarkTheme,
                themePreset = themePreferences.preset,
            ) {
                val statusBarColor = MaterialTheme.colorScheme.surface.toArgb()
                val navigationBarColor = MaterialTheme.colorScheme.surfaceContainer.toArgb()
                SideEffect {
                    syncSystemBars(
                        isDarkTheme = isDarkTheme,
                        statusBarColor = statusBarColor,
                        navigationBarColor = navigationBarColor,
                    )
                }

                // Hoist NavController and PrivacyMaskController above the lock gate so lock/unlock
                // preserves the active tab/back-stack and eye-mask preference without composing any
                // financial screens while locked.
                val navController = rememberNavController()
                val privacyController = rememberPrivacyMaskController()
                val lockState by privacyLockController.state.collectAsState()
                val shouldSecureWindow = lockState.flagSecureEnabled || lockState.isLocked
                LaunchedEffect(shouldSecureWindow) {
                    applyWindowSecurityFlag(shouldSecureWindow)
                }

                if (lockState.isLocked) {
                    PrivacyLockOverlay(controller = privacyLockController)
                } else {
                    CompositionLocalProvider(
                        LocalSuppressNextPrivacyRelock provides {
                            privacyLockController.suppressNextRelock()
                        },
                    ) {
                        ProvidePrivacyMask(controller = privacyController) {
                            NullCostAppShell(
                                navController = navController,
                                ledgerRepository = container.ledgerRepository,
                                receiptOcrRecognizer = container.receiptOcrRecognizer,
                                receiptScreenshotArchiver = container.receiptScreenshotArchiver,
                                statsRepository = container.statsRepository,
                                safArtifactExporter = container.safArtifactExporter,
                                assetsRepository = container.assetsRepository,
                                savingsPlanRepository = container.savingsPlanRepository,
                                loanRepository = container.loanRepository,
                                categoryTagRepository = container.categoryTagRepository,
                                billImportRepository = container.billImportRepository,
                                migrationBackupRepository = container.migrationBackupRepository,
                                privacyLockController = privacyLockController,
                                themeController = container.themeController,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        privacyLockController.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            privacyLockController.onAppBackgrounded()
        }
    }

    private fun applyWindowSecurityFlag(secure: Boolean) {
        if (secure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    @Suppress("DEPRECATION")
    private fun syncSystemBars(
        isDarkTheme: Boolean,
        statusBarColor: Int,
        navigationBarColor: Int,
    ) {
        window.statusBarColor = statusBarColor
        window.navigationBarColor = navigationBarColor
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDarkTheme
        controller.isAppearanceLightNavigationBars = !isDarkTheme
    }
}

private enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    LEDGER(LEDGER_ROUTE, "记账", Icons.Filled.ReceiptLong),
    STATS(STATS_ROUTE, "统计", Icons.Filled.BarChart),
    ASSETS(ASSETS_ROUTE, "资产", Icons.Filled.AccountBalanceWallet),
    SETTINGS(SETTINGS_ROUTE, "设置", Icons.Filled.Settings),
}

@Composable
fun NullCostAppShell(
    navController: NavHostController = rememberNavController(),
    ledgerRepository: LedgerRepository? = null,
    receiptOcrRecognizer: ReceiptOcrRecognizer? = null,
    receiptScreenshotArchiver: ReceiptScreenshotArchiver? = null,
    statsRepository: StatsRepository? = null,
    safArtifactExporter: SafArtifactExporter? = null,
    assetsRepository: AssetsRepository? = null,
    savingsPlanRepository: SavingsPlanRepository? = null,
    loanRepository: LoanRepository? = null,
    categoryTagRepository: CategoryTagRepository? = null,
    billImportRepository: BillImportRepository? = null,
    migrationBackupRepository: MigrationBackupRepository? = null,
    privacyLockController: PrivacyLockController? = null,
    themeController: ThemeController? = null,
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    LaunchedEffect(categoryTagRepository) {
        categoryTagRepository?.ensureDefaultCategoriesSeeded()
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                TopDestination.entries.forEach { dest ->
                    NavigationBarItem(
                        selected = currentRoute == dest.route,
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.startDestinationId) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(imageVector = dest.icon, contentDescription = dest.label) },
                        label = { Text(text = dest.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = LEDGER_ROUTE,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            composable(LEDGER_ROUTE) {
                val suppressNextRelock = LocalSuppressNextPrivacyRelock.current
                LedgerRoute(
                    repository = ledgerRepository,
                    receiptOcrRecognizer = receiptOcrRecognizer,
                    safArtifactExporter = safArtifactExporter,
                    receiptArchiver = receiptScreenshotArchiver,
                    onBeforeLaunchPhotoPicker = suppressNextRelock,
                )
            }
            composable(STATS_ROUTE) {
                StatsRoute(
                    repository = statsRepository,
                    safArtifactExporter = safArtifactExporter,
                )
            }
            composable(ASSETS_ROUTE) {
                AssetsRoute(
                    repository = assetsRepository,
                    savingsPlanRepository = savingsPlanRepository,
                    loanRepository = loanRepository,
                )
            }
            composable(SETTINGS_ROUTE) {
                SettingsRoute(
                    repository = categoryTagRepository,
                    billImportRepository = billImportRepository,
                    migrationBackupRepository = migrationBackupRepository,
                    privacyLockController = privacyLockController,
                    themeController = themeController,
                )
            }
        }
    }
}
