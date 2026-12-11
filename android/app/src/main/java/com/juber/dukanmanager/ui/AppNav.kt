package com.juber.dukanmanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.juber.dukanmanager.ui.theme.InkOnGreen
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.PanelBorder
import com.juber.dukanmanager.ui.theme.PanelSurface
import com.juber.dukanmanager.ui.theme.TextMuted
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.juber.dukanmanager.sync.AuthState

/**
 * App ka entry: Firebase configure hai aur login nahi → pehle LoginScreen.
 * Local mode (Firebase nahi) ya login ke baad → seedha MainTabs.
 */
@Composable
fun DukanManagerApp() {
    val authViewModel: AuthViewModel = viewModel()
    val authState by authViewModel.state.collectAsState()

    when (authState) {
        is AuthState.NotConfigured -> MainTabs()
        is AuthState.SignedIn -> MainTabs()
        else -> LoginScreen(authViewModel)
    }
}

@Composable
private fun MainTabs() {
    val navController = rememberNavController()
    val dashboardViewModel: DashboardViewModel = viewModel()
    val partsViewModel: PartsViewModel = viewModel()
    val customersViewModel: CustomersViewModel = viewModel()
    val billingViewModel: BillingViewModel = viewModel()
    val reportsViewModel: ReportsViewModel = viewModel()
    val settingsViewModel: SettingsViewModel = viewModel()
    val vehiclesViewModel: VehiclesViewModel = viewModel()
    val aiViewModel: AiViewModel = viewModel()

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    // UI_SPEC 3: neeche 4 side tabs + beech me 68dp ka BILL FAB.
    val sideTabs = listOf(
        Triple("home", "Home", Icons.Filled.Home),
        Triple("stock", "Parts", Icons.Filled.Inventory2),
        Triple("customers", "Graahak", Icons.Filled.People),
        Triple("ai", "Sahayak", Icons.Filled.SmartToy),
    )
    val tabRoutes = sideTabs.map { it.first } + "billNew"
    val showBottomBar = currentRoute in tabRoutes || currentRoute == "stock/{filter}"

    fun goTab(route: String) {
        navController.navigate(route) {
            popUpTo("home") { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PanelSurface)
                        .border(width = 1.dp, color = PanelBorder)
                        .height(72.dp),
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        sideTabs.take(2).forEach { (route, label, icon) ->
                            TabItem(route, label, icon, currentRoute, Modifier.weight(1f)) { goTab(route) }
                        }
                        // Beech ki jagah FAB ke liye
                        Box(modifier = Modifier.weight(1f))
                        sideTabs.drop(2).forEach { (route, label, icon) ->
                            TabItem(route, label, icon, currentRoute, Modifier.weight(1f)) { goTab(route) }
                        }
                    }
                    // Central BILL FAB — 68dp gol, bar se 12dp upar utha hua.
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = (-14).dp)
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(NeonGreen)
                            .clickable { goTab("billNew") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "₹",
                                color = InkOnGreen,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                text = "BILL",
                                color = InkOnGreen,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(padding),
        ) {
            composable("home") {
                DashboardScreen(
                    viewModel = dashboardViewModel,
                    onOpenReport = { navController.navigate("report") },
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenAi = { navController.navigate("ai") },
                    onQuickAction = { route -> navController.navigate(route) },
                    onBillClick = { remoteId -> navController.navigate("billDetail/$remoteId") },
                )
            }
            composable("report") {
                ReportsScreen(viewModel = reportsViewModel)
            }
            composable("settings") {
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onDone = { navController.popBackStack() },
                )
            }
            composable("ai") {
                AiScreen(viewModel = aiViewModel)
            }

            // ---------- Billing ----------
            composable("billNew") {
                NewBillScreen(
                    viewModel = billingViewModel,
                    onOpenBills = { navController.navigate("bills") },
                )
            }
            composable("bills") {
                BillsScreen(
                    viewModel = billingViewModel,
                    onBillClick = { remoteId -> navController.navigate("billDetail/$remoteId") },
                )
            }
            composable(
                route = "billDetail/{remoteId}",
                arguments = listOf(navArgument("remoteId") { type = NavType.StringType }),
            ) { entry ->
                BillDetailScreen(
                    viewModel = billingViewModel,
                    billRemoteId = entry.arguments?.getString("remoteId") ?: "",
                    onDone = { navController.popBackStack() },
                    onEdit = { navController.navigate("billEdit") },
                )
            }
            composable("billEdit") {
                NewBillScreen(
                    viewModel = billingViewModel,
                    onOpenBills = { navController.navigate("bills") },
                    onEditDone = { navController.popBackStack() },
                )
            }

            // ---------- Parts / Stock ----------
            composable("stock") {
                PartsScreen(
                    viewModel = partsViewModel,
                    onAddPart = { navController.navigate("partAdd") },
                    onPartClick = { id -> navController.navigate("partDetail/$id") },
                    onOpenPurchases = { navController.navigate("purchases") },
                )
            }
            composable(
                route = "stock/{filter}",
                arguments = listOf(navArgument("filter") { type = NavType.StringType }),
            ) { entry ->
                PartsScreen(
                    viewModel = partsViewModel,
                    onAddPart = { navController.navigate("partAdd") },
                    onPartClick = { id -> navController.navigate("partDetail/$id") },
                    onOpenPurchases = { navController.navigate("purchases") },
                    initialFilter = entry.arguments?.getString("filter") ?: "ALL",
                )
            }
            composable(
                route = "partDetail/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                PartDetailScreen(
                    viewModel = partsViewModel,
                    partId = entry.arguments?.getLong("id") ?: 0L,
                    onEdit = { id -> navController.navigate("partEdit/$id") },
                    onStockIn = { id -> navController.navigate("stockIn/$id") },
                    onDone = { navController.popBackStack() },
                )
            }
            composable("partAdd") {
                PartFormScreen(
                    viewModel = partsViewModel,
                    partId = 0L,
                    onDone = { navController.popBackStack() },
                    onStockIn = { id -> navController.navigate("stockIn/$id") },
                )
            }
            composable(
                route = "partEdit/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                PartFormScreen(
                    viewModel = partsViewModel,
                    partId = entry.arguments?.getLong("id") ?: 0L,
                    onDone = { navController.popBackStack() },
                    onStockIn = { id -> navController.navigate("stockIn/$id") },
                )
            }
            composable(
                route = "stockIn/{partId}",
                arguments = listOf(navArgument("partId") { type = NavType.LongType }),
            ) { entry ->
                StockInScreen(
                    viewModel = partsViewModel,
                    partId = entry.arguments?.getLong("partId") ?: 0L,
                    onDone = { navController.popBackStack() },
                )
            }
            composable("purchases") {
                PurchasesScreen(viewModel = partsViewModel)
            }

            // ---------- Customers ----------
            composable("customers") {
                CustomersScreen(
                    viewModel = customersViewModel,
                    onAddCustomer = { navController.navigate("customerAdd") },
                    onCustomerClick = { id -> navController.navigate("customerDetail/$id") },
                    onOpenVehicles = { navController.navigate("vehicles") },
                )
            }

            // ---------- Vehicles ----------
            composable("vehicles") {
                VehiclesScreen(
                    viewModel = vehiclesViewModel,
                    onAddVehicle = { navController.navigate("vehicleAdd") },
                    onVehicleClick = { id -> navController.navigate("vehicleDetail/$id") },
                )
            }
            composable("vehicleAdd") {
                VehicleFormScreen(
                    viewModel = vehiclesViewModel,
                    vehicleId = 0L,
                    onDone = { navController.popBackStack() },
                )
            }
            composable(
                route = "vehicleEdit/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                VehicleFormScreen(
                    viewModel = vehiclesViewModel,
                    vehicleId = entry.arguments?.getLong("id") ?: 0L,
                    onDone = { navController.popBackStack() },
                )
            }
            composable(
                route = "vehicleDetail/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                VehicleDetailScreen(
                    viewModel = vehiclesViewModel,
                    vehicleId = entry.arguments?.getLong("id") ?: 0L,
                    onEdit = { id -> navController.navigate("vehicleEdit/$id") },
                    onBillClick = { remoteId -> navController.navigate("billDetail/$remoteId") },
                )
            }
            composable("customerAdd") {
                CustomerFormScreen(
                    viewModel = customersViewModel,
                    customerId = 0L,
                    onDone = { navController.popBackStack() },
                )
            }
            composable(
                route = "customerEdit/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                CustomerFormScreen(
                    viewModel = customersViewModel,
                    customerId = entry.arguments?.getLong("id") ?: 0L,
                    onDone = { navController.popBackStack() },
                )
            }
            composable(
                route = "customerDetail/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                CustomerDetailScreen(
                    viewModel = customersViewModel,
                    customerId = entry.arguments?.getLong("id") ?: 0L,
                    onEdit = { id -> navController.navigate("customerEdit/$id") },
                )
            }
        }
    }
}

/** Bottom bar ka ek side tab — active ho to neon green, warna Mist (UI_SPEC 3). */
@Composable
private fun TabItem(
    route: String,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    currentRoute: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val active = currentRoute == route
    val tint = if (active) NeonGreen else TextMuted
    Column(
        modifier = modifier
            .height(72.dp)
            .clickable { onClick() }
            .padding(top = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(26.dp))
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
