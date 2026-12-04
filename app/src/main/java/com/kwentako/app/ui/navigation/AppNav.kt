package com.kwentako.app.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.graphicsLayer
import androidx.navigation.NavBackStackEntry
import com.kwentako.app.ui.components.Motion
import com.kwentako.app.ui.components.withTapFeedback
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kwentako.app.R
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.screens.balances.BalancesScreen
import com.kwentako.app.ui.screens.expense.CategoriesScreen
import com.kwentako.app.ui.screens.expense.ExpenseEditorScreen
import com.kwentako.app.ui.screens.expense.ExpenseListScreen
import com.kwentako.app.ui.screens.home.HomeScreen
import com.kwentako.app.ui.screens.inventory.ItemDetailScreen
import com.kwentako.app.ui.screens.inventory.ItemEditScreen
import com.kwentako.app.ui.screens.inventory.ItemListScreen
import com.kwentako.app.ui.screens.onboarding.OnboardingScreen
import com.kwentako.app.ui.screens.party.PartyDetailScreen
import com.kwentako.app.ui.screens.party.PartyListScreen
import com.kwentako.app.ui.screens.settings.SettingsScreen
import com.kwentako.app.ui.screens.more.MoreScreen
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.currentBackStackEntryAsState
import com.kwentako.app.ui.screens.settings.BackupScreen
import com.kwentako.app.ui.screens.reports.ReportsScreen
import com.kwentako.app.ui.screens.transaction.TransactionDetailScreen
import com.kwentako.app.ui.screens.transaction.TransactionEditorScreen
import com.kwentako.app.ui.screens.transaction.TransactionsScreen

/** Sale or purchase: the two transaction screens share one implementation. */
enum class TxnMode { SALE, PURCHASE }

/** Customer or supplier. */
enum class PartyKind { CUSTOMER, SUPPLIER }

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val ITEMS = "items"
    const val ITEM = "item/{id}"
    const val ITEM_EDIT = "item_edit?id={id}"
    const val EDITOR = "editor/{mode}?id={id}&partyId={partyId}"
    const val DETAIL = "detail/{mode}/{id}"
    const val PARTIES = "parties/{kind}"
    const val PARTY = "party/{kind}/{id}"
    const val BALANCES = "balances?tab={tab}"
    const val TRANSACTIONS = "transactions"
    const val EXPENSE_EDITOR = "expense_editor?id={id}&saleId={saleId}&purchaseId={purchaseId}&copyFrom={copyFrom}"
    const val EXPENSES = "expenses"
    const val CATEGORIES = "categories"
    const val SETTINGS = "settings"
    const val MORE = "more"
    const val REPORTS = "reports"
    const val BACKUP = "backup"

    fun item(id: Long) = "item/$id"
    fun itemEdit(id: Long? = null) = "item_edit?id=${id ?: -1}"
    fun newTxn(mode: TxnMode, partyId: Long? = null) = "editor/${mode.name}?id=-1&partyId=${partyId ?: -1}"
    fun editTxn(mode: TxnMode, id: Long) = "editor/${mode.name}?id=$id&partyId=-1"
    fun detail(mode: TxnMode, id: Long) = "detail/${mode.name}/$id"
    fun parties(kind: PartyKind) = "parties/${kind.name}"
    fun party(kind: PartyKind, id: Long) = "party/${kind.name}/$id"
    fun balances(tab: PartyKind = PartyKind.CUSTOMER) = "balances?tab=${tab.name}"
    fun expenseEditor(id: Long? = null, saleId: Long? = null, purchaseId: Long? = null, copyFrom: Long? = null) =
        "expense_editor?id=${id ?: -1}&saleId=${saleId ?: -1}&purchaseId=${purchaseId ?: -1}&copyFrom=${copyFrom ?: -1}"
}

/** Nav arguments where -1 means "none". */
fun Long.orNull(): Long? = takeIf { it >= 0 }

private val optionalId = navArgument("id") { type = NavType.LongType; defaultValue = -1L }
private val requiredId = navArgument("id") { type = NavType.LongType }
private fun optionalArg(name: String) = navArgument(name) { type = NavType.LongType; defaultValue = -1L }

@Composable
fun KwentaKoRoot(
    messenger: UserMessenger,
    startDestination: String,
    pendingRoute: String? = null,
    onRouteHandled: () -> Unit = {},
) {
    val nav = rememberNavController()
    // Opened from a notification: go to that screen on top of Home, so Back returns to Home.
    LaunchedEffect(pendingRoute) {
        val route = pendingRoute ?: return@LaunchedEffect
        runCatching { nav.navigate(route) { launchSingleTop = true } }
        onRouteHandled()
    }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(messenger) {
        messenger.messages.collect { msg ->
            val result = snackbar.showSnackbar(
                message = msg.text.resolve(context),
                actionLabel = if (msg.undo != null) context.getString(R.string.action_undo) else null,
                duration = if (msg.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
                withDismissAction = msg.undo == null,
            )
            if (result == SnackbarResult.ActionPerformed) msg.undo?.let(messenger::runUndo)
        }
    }
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val showBar = route in BottomTab.entries.map { it.route }
    Scaffold(
        bottomBar = {
            // The bar slides away on inner screens (an item, a sale) and back up on the four tabs.
            AnimatedVisibility(
                visible = showBar,
                enter = slideInVertically(Motion.SlideSpring) { it },
                exit = slideOutVertically(Motion.SlideSpring) { it },
            ) { BottomBar(route) { tab -> nav.navigateToTab(tab.route) } }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        // Only the bottom bar's own height comes from here; each screen handles the system bars itself.
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            AppNavHost(nav, startDestination)
        }
    }
}

/** The four always-visible tabs. Sales shows sales and purchases. */
enum class BottomTab(val route: String, val label: Int, val icon: ImageVector) {
    HOME(Routes.HOME, R.string.tab_home, Icons.Default.Home),
    SALES(Routes.TRANSACTIONS, R.string.tab_sales, Icons.AutoMirrored.Filled.ReceiptLong),
    EXPENSES(Routes.EXPENSES, R.string.tab_expenses, Icons.Default.Wallet),
    MORE(Routes.MORE, R.string.tab_more, Icons.Default.Menu),
}

@Composable
private fun BottomBar(currentRoute: String?, onSelect: (BottomTab) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        BottomTab.entries.forEach { tab ->
            val selected = currentRoute == tab.route
            // The chosen tab's icon gives a small springy pop.
            val iconScale = animateFloatAsState(
                if (selected) 1.12f else 1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                label = "tab-icon",
            )
            NavigationBarItem(
                selected = selected,
                onClick = withTapFeedback { onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.graphicsLayer { scaleX = iconScale.value; scaleY = iconScale.value }) },
                label = { Text(stringResource(tab.label), style = MaterialTheme.typography.labelMedium) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            )
        }
    }
}

/** Switches tab like Android's own apps: one copy of each tab, Back from a tab goes Home. */
private fun NavHostController.navigateToTab(route: String) = navigate(route) {
    popUpTo(Routes.HOME) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun AppNavHost(nav: NavHostController, startDestination: String) {
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(
        nav,
        startDestination = startDestination,
        enterTransition = { if (isTabSwitch()) tabEnter() else forwardEnter() },
        exitTransition = { if (isTabSwitch()) tabExit() else forwardExit() },
        popEnterTransition = { if (isTabSwitch()) tabEnter() else backEnter() },
        popExitTransition = { if (isTabSwitch()) tabExit() else backExit() },
    ) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onFinished = { reviewCategories ->
                    nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                    if (reviewCategories) nav.navigate(Routes.CATEGORIES)
                },
            )
        }
        composable(Routes.HOME) { HomeScreen(nav) }
        composable(Routes.ITEMS) { ItemListScreen(onBack = back, onOpen = { nav.navigate(Routes.item(it)) }, onAdd = { nav.navigate(Routes.itemEdit()) }) }
        composable(Routes.ITEM, listOf(requiredId)) {
            ItemDetailScreen(onBack = back, onEdit = { nav.navigate(Routes.itemEdit(it)) })
        }
        composable(Routes.ITEM_EDIT, listOf(optionalId)) {
            ItemEditScreen(onBack = back, onSaved = { back() })
        }
        composable(
            Routes.EDITOR,
            listOf(navArgument("mode") { type = NavType.StringType }, optionalId, navArgument("partyId") { type = NavType.LongType; defaultValue = -1L }),
        ) {
            TransactionEditorScreen(
                onBack = back,
                onSaved = { mode, id, wasEdit ->
                    nav.popBackStack()
                    if (!wasEdit) nav.navigate(Routes.detail(mode, id))
                },
                onAddItem = { nav.navigate(Routes.itemEdit()) },
            )
        }
        composable(Routes.DETAIL, listOf(navArgument("mode") { type = NavType.StringType }, requiredId)) {
            TransactionDetailScreen(
                onBack = back,
                onEdit = { mode, id -> nav.navigate(Routes.editTxn(mode, id)) },
                onOpenParty = { kind, id -> nav.navigate(Routes.party(kind, id)) },
                onAddTransport = { mode, id ->
                    nav.navigate(if (mode == TxnMode.SALE) Routes.expenseEditor(saleId = id) else Routes.expenseEditor(purchaseId = id))
                },
                onOpenExpense = { nav.navigate(Routes.expenseEditor(id = it)) },
            )
        }
        composable(Routes.PARTIES, listOf(navArgument("kind") { type = NavType.StringType })) {
            PartyListScreen(onBack = back, onOpen = { kind, id -> nav.navigate(Routes.party(kind, id)) })
        }
        composable(Routes.PARTY, listOf(navArgument("kind") { type = NavType.StringType }, requiredId)) {
            PartyDetailScreen(
                onBack = back,
                onOpenTxn = { mode, id -> nav.navigate(Routes.detail(mode, id)) },
                onNewTxn = { mode, partyId -> nav.navigate(Routes.newTxn(mode, partyId)) },
            )
        }
        composable(Routes.BALANCES, listOf(navArgument("tab") { type = NavType.StringType; defaultValue = PartyKind.CUSTOMER.name })) {
            BalancesScreen(onBack = back, onOpen = { kind, id -> nav.navigate(Routes.party(kind, id)) })
        }
        composable(Routes.TRANSACTIONS) {
            TransactionsScreen(onOpen = { mode, id -> nav.navigate(Routes.detail(mode, id)) }, onNew = { mode -> nav.navigate(Routes.newTxn(mode)) })
        }
        composable(Routes.EXPENSE_EDITOR, listOf(optionalId, optionalArg("saleId"), optionalArg("purchaseId"), optionalArg("copyFrom"))) {
            ExpenseEditorScreen(onBack = back, onSaved = back, onManageCategories = { nav.navigate(Routes.CATEGORIES) })
        }
        composable(Routes.EXPENSES) {
            ExpenseListScreen(
                onOpen = { nav.navigate(Routes.expenseEditor(it)) },
                onAdd = { nav.navigate(Routes.expenseEditor()) },
            )
        }
        composable(Routes.CATEGORIES) { CategoriesScreen(onBack = back) }
        composable(Routes.MORE) { MoreScreen(onNavigate = { nav.navigate(it) }) }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = back, onManageCategories = { nav.navigate(Routes.CATEGORIES) }, onBackup = { nav.navigate(Routes.BACKUP) })
        }
        composable(Routes.REPORTS) { ReportsScreen(onBack = back) }
        composable(Routes.BACKUP) { BackupScreen(onBack = back) }
    }
}

/*
 * Page transitions. Opening a screen slides it in from the right over the old one, and Back slides it
 * away to the right (so "deeper" always feels like the same direction; with Android's predictive back
 * the screen follows the finger). Switching between the bottom tabs is a quick fade, because tabs are
 * side by side, not deeper.
 */
private val NavBackStackEntry.isTab get() = BottomTab.entries.any { it.route == destination.route }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch() = initialState.isTab && targetState.isTab

private fun tabEnter(): EnterTransition =
    fadeIn(tween(210, delayMillis = 60, easing = Motion.Decelerate)) +
        scaleIn(spring(dampingRatio = 1f, stiffness = 500f), initialScale = 0.96f)

private fun tabExit(): ExitTransition = fadeOut(tween(90, easing = Motion.Accelerate))

// Shared axis: the new screen glides in from the right on a spring while the old one eases a little to
// the left and dims; Back plays the same motion in reverse.
private fun forwardEnter(): EnterTransition =
    slideInHorizontally(Motion.SlideSpring) { it / 4 } + fadeIn(tween(Motion.MEDIUM - 60, easing = Motion.Decelerate))

private fun forwardExit(): ExitTransition =
    slideOutHorizontally(Motion.SlideSpring) { -it / 12 } + fadeOut(tween(Motion.MEDIUM, easing = Motion.Accelerate), targetAlpha = 0.3f)

private fun backEnter(): EnterTransition =
    slideInHorizontally(Motion.SlideSpring) { -it / 12 } + fadeIn(tween(Motion.MEDIUM, easing = Motion.Decelerate), initialAlpha = 0.3f)

private fun backExit(): ExitTransition =
    slideOutHorizontally(Motion.SlideSpring) { it / 4 } + fadeOut(tween(Motion.MEDIUM - 100, delayMillis = 40, easing = Motion.Accelerate))
