package com.kwentako.app.ui.screens.expense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.local.entity.ExpenseCategory
import com.kwentako.app.data.repository.ExpenseRepository
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.ManageExpenseCategoryUseCase
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.TextInput
import com.kwentako.app.ui.components.UiText
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.asString
import com.kwentako.app.ui.components.toUiText
import com.kwentako.app.ui.components.uiText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CategoriesViewModel @Inject constructor(
    repo: ExpenseRepository,
    private val manage: ManageExpenseCategoryUseCase,
    private val messenger: UserMessenger,
) : ViewModel() {
    val categories = repo.allCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Adds or renames; returns the error to show in the dialog, or null on success. */
    suspend fun save(id: Long?, name: String): UiText? {
        val r = if (id == null) manage.add(name) else manage.rename(id, name)
        return (r as? SaveResult.Invalid)?.toUiText()
    }

    fun setArchived(c: ExpenseCategory, archived: Boolean) = viewModelScope.launch {
        manage.setArchived(c.id, archived)
        if (archived) messenger.showUndo(uiText(R.string.msg_category_archived, c.name)) { manage.setArchived(c.id, false) }
    }

    fun delete(c: ExpenseCategory) = viewModelScope.launch {
        when (val r = manage.delete(c.id)) {
            is SaveResult.Success -> messenger.show(uiText(R.string.msg_deleted))
            is SaveResult.Invalid -> messenger.show(r.toUiText())
        }
    }

    /** Moves an active category up (-1) or down (+1) in the picker order. */
    fun move(c: ExpenseCategory, delta: Int) = viewModelScope.launch {
        val active = categories.value.filter { !it.isArchived }.toMutableList()
        val i = active.indexOfFirst { it.id == c.id }
        val j = i + delta
        if (i < 0 || j !in active.indices) return@launch
        active.add(j, active.removeAt(i))
        manage.reorder(active.map { it.id })
    }
}

@Composable
fun CategoriesScreen(onBack: () -> Unit, vm: CategoriesViewModel = hiltViewModel()) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ExpenseCategory?>(null) }
    var adding by remember { mutableStateOf(false) }
    val active = categories.filter { !it.isArchived }
    val archived = categories.filter { it.isArchived }
    Scaffold(
        topBar = { KTopBar(stringResource(R.string.categories_title), onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(stringResource(R.string.new_category)) })
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(stringResource(R.string.categories_hint), style = MaterialTheme.typography.bodyMedium) }
            items(active, key = { it.id }) { c ->
                SectionCard(modifier = Modifier.animateItem(fadeInSpec = null)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.move(c, -1) }) { Icon(Icons.Default.ArrowUpward, stringResource(R.string.action_move_up)) }
                        IconButton(onClick = { vm.move(c, 1) }) { Icon(Icons.Default.ArrowDownward, stringResource(R.string.action_move_down)) }
                        IconButton(onClick = { editing = c }) { Icon(Icons.Default.Edit, stringResource(R.string.action_rename)) }
                        IconButton(onClick = { vm.setArchived(c, true) }) { Icon(Icons.Default.Archive, stringResource(R.string.action_archive)) }
                    }
                }
            }
            if (archived.isNotEmpty()) item { Text(stringResource(R.string.categories_archived), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
            items(archived, key = { it.id }) { c ->
                SectionCard(modifier = Modifier.animateItem(fadeInSpec = null)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.setArchived(c, false) }) { Icon(Icons.Default.Unarchive, stringResource(R.string.action_unarchive)) }
                        IconButton(onClick = { vm.delete(c) }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
                    }
                }
            }
        }
    }
    if (adding || editing != null) {
        val target = editing
        CategoryNameDialog(
            initial = target?.name.orEmpty(),
            title = stringResource(if (target == null) R.string.new_category else R.string.action_rename),
            onDismiss = { adding = false; editing = null },
            onSave = { name -> vm.save(target?.id, name) },
        )
    }
}

@Composable
private fun CategoryNameDialog(initial: String, title: String, onDismiss: () -> Unit, onSave: suspend (String) -> UiText?) {
    var name by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<UiText?>(null) }
    var submit by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(submit) {
        if (submit > 0) {
            error = onSave(name)
            if (error == null) onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(stringResource(R.string.new_category_name), name, { name = it; error = null })
                error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { submit++ }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
