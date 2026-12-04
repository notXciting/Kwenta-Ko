package com.kwentako.app.ui.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.ItemInput
import com.kwentako.app.domain.usecase.SaveItemUseCase
import com.kwentako.app.domain.usecase.UnitInput
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.MoneyField
import com.kwentako.app.ui.components.NumberField
import com.kwentako.app.ui.components.TextInput
import com.kwentako.app.ui.components.UiText
import com.kwentako.app.ui.components.asString
import com.kwentako.app.ui.components.parseQty
import com.kwentako.app.ui.components.toUiText
import com.kwentako.app.util.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * First-launch setup in short steps: business name, first item (optional), done.
 * The first item gets two units: a sack of the chosen size and the base unit (e.g. kilo).
 */
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val saveItem: SaveItemUseCase,
) : ViewModel() {
    var step by mutableIntStateOf(0)
    var businessName by mutableStateOf("")
    var itemName by mutableStateOf("")
    var baseUnit by mutableStateOf(context.getString(R.string.default_base_unit))
    var sackName by mutableStateOf(context.getString(R.string.default_big_unit))
    var sackSize by mutableStateOf("50")
    var buyPerSack by mutableStateOf("")
    var sellPerSack by mutableStateOf("")
    var sellPerBase by mutableStateOf("")
    var openingSacks by mutableStateOf("")
    var error by mutableStateOf<UiText?>(null)
    var finished by mutableStateOf<Boolean?>(null) // value = wants to review categories

    fun next() { error = null; step++ }
    fun back() { if (step > 0) step-- }

    /** Saves the business name and the first item (if a name was typed), then marks setup done. */
    fun saveItemAndContinue() = viewModelScope.launch {
        error = null
        if (itemName.isNotBlank()) {
            val size = parseQty(sackSize) ?: 0.0
            val buy = Money.parse(buyPerSack) ?: 0
            val units = buildList {
                if (size > 1.0) add(UnitInput(unitName = context.getString(R.string.unit_name_sized, sackName.trim(), sackSize.trim(), baseUnit.trim()), conversionToBaseUnit = size, defaultBuyPrice = buy, defaultSellPrice = Money.parse(sellPerSack) ?: 0))
                add(UnitInput(unitName = baseUnit.trim(), conversionToBaseUnit = 1.0, defaultBuyPrice = if (size > 0) Math.round(buy / size) else 0, defaultSellPrice = Money.parse(sellPerBase) ?: 0))
            }
            val opening = (parseQty(openingSacks) ?: 0.0) * size.coerceAtLeast(1.0)
            val result = saveItem.create(
                ItemInput(name = itemName, baseUnit = baseUnit, units = units),
                openingStock = opening,
                openingCostPerBaseUnit = if (size > 0) buy / size else 0.0,
            )
            if (result is SaveResult.Invalid) { error = result.toUiText(); return@launch }
        }
        step = 2
    }

    fun finish(reviewCategories: Boolean) = viewModelScope.launch {
        settings.update { it.copy(businessName = businessName.trim(), onboardingDone = true) }
        finished = reviewCategories
    }
}

@Composable
fun OnboardingScreen(onFinished: (reviewCategories: Boolean) -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    LaunchedEffect(vm.finished) { vm.finished?.let(onFinished) }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (vm.step) {
            0 -> {
                Header(Icons.Default.Storefront, stringResource(R.string.welcome_title), stringResource(R.string.welcome_body))
                Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                TextInput(stringResource(R.string.onboarding_business_name), vm.businessName, { vm.businessName = it })
                BigButton(stringResource(R.string.action_next), vm::next)
            }
            1 -> {
                Header(Icons.Default.Category, stringResource(R.string.onboarding_item_title), stringResource(R.string.onboarding_item_body))
                TextInput(stringResource(R.string.item_name_hint), vm.itemName, { vm.itemName = it })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextInput(stringResource(R.string.field_base_unit), vm.baseUnit, { vm.baseUnit = it }, Modifier.weight(1f))
                    TextInput(stringResource(R.string.onboarding_big_unit), vm.sackName, { vm.sackName = it }, Modifier.weight(1f))
                }
                NumberField(stringResource(R.string.onboarding_big_unit_size, vm.baseUnit), vm.sackSize, { vm.sackSize = it }, suffix = vm.baseUnit)
                MoneyField(stringResource(R.string.onboarding_buy_per_big, vm.sackName), vm.buyPerSack, { vm.buyPerSack = it })
                MoneyField(stringResource(R.string.onboarding_sell_per_big, vm.sackName), vm.sellPerSack, { vm.sellPerSack = it })
                MoneyField(stringResource(R.string.onboarding_sell_per_base, vm.baseUnit), vm.sellPerBase, { vm.sellPerBase = it })
                NumberField(stringResource(R.string.onboarding_opening_stock, vm.sackName), vm.openingSacks, { vm.openingSacks = it })
                vm.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
                BigButton(stringResource(if (vm.itemName.isBlank()) R.string.action_skip else R.string.action_save_continue), { vm.saveItemAndContinue() })
                OutlinedButton(onClick = vm::back) { Text(stringResource(R.string.action_back)) }
            }
            else -> {
                Header(Icons.Default.Check, stringResource(R.string.onboarding_done_title), stringResource(R.string.onboarding_done_body))
                BigButton(stringResource(R.string.onboarding_start), { vm.finish(false) })
                BigButton(
                    stringResource(R.string.onboarding_review_categories), { vm.finish(true) },
                    container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun Header(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Column(Modifier.padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(72.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}
