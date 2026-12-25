package com.nullcost.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.ProvidePrivacyMask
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
import com.nullcost.feature.settings.CategoryTagRepository
import com.nullcost.feature.settings.MigrationBackupRepository
import com.nullcost.feature.settings.SETTINGS_ROUTE
import com.nullcost.feature.settings.SettingsRoute
import com.nullcost.feature.stats.STATS_ROUTE
import com.nullcost.feature.stats.StatsRepository
import com.nullcost.feature.stats.StatsRoute

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as NullCostApplication).container
        setContent {
            NullCostTheme {
                val privacyController = rememberPrivacyMaskController()
                ProvidePrivacyMask(controller = privacyController) {
                    NullCostAppShell(
                        ledgerRepository = container.ledgerRepository,
                        receiptOcrRecognizer = container.receiptOcrRecognizer,
                        receiptScreenshotArchiver = container.receiptScreenshotArchiver,
                        statsRepository = container.statsRepository,
                        safArtifactExporter = container.safArtifactExporter,
                        assetsRepository = container.assetsRepository,
                        savingsPlanRepository = container.savingsPlanRepository,
                        loanRepository = container.loanRepository,
                        categoryTagRepository = container.categoryTagRepository,
                        migrationBackupRepository = container.migrationBackupRepository,
                    )
                }
            }
        }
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
    ledgerRepository: LedgerRepository? = null,
    receiptOcrRecognizer: ReceiptOcrRecognizer? = null,
    receiptScreenshotArchiver: ReceiptScreenshotArchiver? = null,
    statsRepository: StatsRepository? = null,
    safArtifactExporter: SafArtifactExporter? = null,
    assetsRepository: AssetsRepository? = null,
    savingsPlanRepository: SavingsPlanRepository? = null,
    loanRepository: LoanRepository? = null,
    categoryTagRepository: CategoryTagRepository? = null,
    migrationBackupRepository: MigrationBackupRepository? = null,
) {
    val navController = rememberNavController()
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
                LedgerRoute(
                    repository = ledgerRepository,
                    receiptOcrRecognizer = receiptOcrRecognizer,
                    safArtifactExporter = safArtifactExporter,
                    receiptArchiver = receiptScreenshotArchiver,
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
                    migrationBackupRepository = migrationBackupRepository,
                )
            }
        }
    }
}
