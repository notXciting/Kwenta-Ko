package com.kwentako.app.ui.screens.transaction

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.local.dao.ListingDao
import com.kwentako.app.data.local.dao.PaymentDao
import com.kwentako.app.data.local.entity.PaymentType
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.AddPaymentUseCase
import com.kwentako.app.domain.usecase.RecordPurchaseUseCase
import com.kwentako.app.domain.usecase.RecordSaleUseCase
import com.kwentako.app.data.repository.ExpenseRepository
import com.kwentako.app.domain.logic.DeliveryCostCalculator
import com.kwentako.app.data.export.FileSharing
import com.kwentako.app.data.export.shareFailed
import com.kwentako.app.data.export.ReceiptRenderer
import com.kwentako.app.ui.components.DocumentPreview
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.kwentako.app.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.combine
import androidx.compose.material.icons.filled.LocalShipping
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.ConfirmDialog
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.PaymentDialog
import com.kwentako.app.ui.components.PurchaseStatusBadge
import com.kwentako.app.ui.components.SaleStatusBadge
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.formatQty
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.components.toUiText
import com.kwentako.app.ui.components.uiText
import com.kwentako.app.ui.navigation.PartyKind
import com.kwentako.app.ui.navigation.TxnMode
import com.kwentako.app.util.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** Mode-independent view of a sale or purchase for the detail screen. */
data class TxnView(
    val partyId: Long?,
    val partyName: String?,
    val date: LocalDate,
    val dueDate: LocalDate?,
    val total: Long,
    val paid: Long,
    val deliveryFee: Long,
    val notes: String?,
    val deleted: Boolean,
    val saleStatus: com.kwentako.app.data.local.entity.SaleStatus? = null,
    val purchaseStatus: com.kwentako.app.data.local.entity.PurchaseStatus? = null,
) {
    val balance get() = (total - paid).coerceAtLeast(0)
}

data class LineView(val text: String, val quantity: Double, val unitName: String, val price: Long, val total: Long, val cost: Long?)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TransactionDetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    listing: ListingDao,
    paymentDao: PaymentDao,
    private val payments: AddPaymentUseCase,
    private val sales: RecordSaleUseCase,
    private val purchases: RecordPurchaseUseCase,
    private val messenger: UserMessenger,
    expenseRepo: ExpenseRepository,
    private val receipts: ReceiptRenderer,
    private val settings: SettingsRepository,
    clock: AppClock,
) : ViewModel() {
    private val shares = Channel<Pair<File, String>>(Channel.BUFFERED)
    /** Receipt files ready for the share sheet. */
    val shareRequests = shares.receiveAsFlow()

    /** The receipt shown on screen before sharing; null when the preview is closed. */
    var receiptPreview by mutableStateOf<ImageBitmap?>(null)
        private set

    fun previewReceipt() = viewModelScope.launch {
        val data = receipts.load(id, settings.current().businessName) ?: return@launch
        receiptPreview = try {
            withContext(Dispatchers.Default) { receipts.bitmap(data, scale = 3f).asImageBitmap() }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            messenger.show(uiText(R.string.msg_backup_failed)); null
        }
    }

    fun closeReceiptPreview() { receiptPreview = null }

    /** Builds the sale receipt as a PNG image or a PDF and hands it to the share sheet. */
    fun shareReceipt(asImage: Boolean) = viewModelScope.launch {
        val data = receipts.load(id, settings.current().businessName) ?: return@launch
        val file = try {
            withContext(Dispatchers.IO) { if (asImage) receipts.writePng(data) else receipts.writePdf(data) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            messenger.show(uiText(R.string.msg_backup_failed)); return@launch
        }
        shares.send(file to if (asImage) FileSharing.PNG else FileSharing.PDF)
    }

    val mode = TxnMode.valueOf(checkNotNull(handle["mode"]))
    val id: Long = checkNotNull(handle["id"])
    val today: LocalDate = clock.today()
    private val paymentType = if (mode == TxnMode.SALE) PaymentType.RECEIVED_FROM_CUSTOMER else PaymentType.PAID_TO_SUPPLIER

    val view = when (mode) {
        TxnMode.SALE -> listing.sale(id).mapLatest { s ->
            s?.let { TxnView(it.customerId, it.customerName, it.date, it.dueDate, it.totalAmount, it.amountPaid, it.deliveryFeeCharged, it.notes, it.deletedAt != null, saleStatus = it.status) }
        }
        TxnMode.PURCHASE -> listing.purchase(id).mapLatest { p ->
            p?.let { TxnView(it.supplierId, it.supplierName, it.date, it.dueDate, it.totalAmount, it.amountPaid, 0, it.notes, it.deletedAt != null, purchaseStatus = it.status) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val lines = when (mode) {
        TxnMode.SALE -> listing.saleLines(id).mapLatest { l -> l.map { LineView(it.itemName, it.line.quantity, it.unitName, it.line.unitPrice, it.line.lineTotal, it.line.costAtSale) } }
        TxnMode.PURCHASE -> listing.purchaseLines(id).mapLatest { l -> l.map { LineView(it.itemName, it.line.quantity, it.unitName, it.line.unitCost, it.line.lineTotal, null) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val paymentList = paymentDao.observeForReference(paymentType, id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Expenses recorded for this sale's delivery or this purchase's pickup (e.g. gas). */
    val linkedCosts = (if (mode == TxnMode.SALE) expenseRepo.linkedTo(saleId = id) else expenseRepo.linkedTo(purchaseId = id))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Net delivery cost for a sale (costs − fee charged), pickup cost for a purchase; null if none. */
    val transportCost = combine(view, linkedCosts) { v, costs ->
        val total = costs.sumOf { it.expense.amount }
        when {
            total == 0L -> null
            mode == TxnMode.SALE -> DeliveryCostCalculator.netDeliveryCost(total, v?.deliveryFee ?: 0)
            else -> total
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun addPayment(amount: Long, date: LocalDate, note: String, onDone: () -> Unit) = viewModelScope.launch {
        val r = if (mode == TxnMode.SALE) payments.receiveForSale(id, amount, date, note) else payments.payForPurchase(id, amount, date, note)
        when (r) {
            is SaveResult.Success -> { messenger.show(uiText(R.string.msg_payment_saved)); onDone() }
            is SaveResult.Invalid -> messenger.show(r.toUiText())
        }
    }

    fun deletePayment(paymentId: Long) = viewModelScope.launch {
        if (payments.deletePayment(paymentId) is SaveResult.Success) {
            messenger.showUndo(uiText(R.string.msg_payment_deleted)) {
                (payments.restorePayment(paymentId) as? SaveResult.Invalid)?.let { messenger.show(it.toUiText()) }
            }
        }
    }

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        val r = if (mode == TxnMode.SALE) sales.delete(id) else purchases.delete(id)
        if (r is SaveResult.Success) {
            messenger.showWarnings(r.warnings)
            messenger.showUndo(uiText(if (mode == TxnMode.SALE) R.string.msg_sale_deleted else R.string.msg_purchase_deleted)) {
                if (mode == TxnMode.SALE) sales.restore(id) else purchases.restore(id)
            }
            onDone()
        }
    }
}

@Composable
fun TransactionDetailScreen(
    onBack: () -> Unit,
    onEdit: (TxnMode, Long) -> Unit,
    onOpenParty: (PartyKind, Long) -> Unit,
    onAddTransport: (TxnMode, Long) -> Unit,
    onOpenExpense: (Long) -> Unit,
    vm: TransactionDetailViewModel = hiltViewModel(),
) {
    val v by vm.view.collectAsStateWithLifecycle()
    val lines by vm.lines.collectAsStateWithLifecycle()
    val paymentList by vm.paymentList.collectAsStateWithLifecycle()
    val transport by vm.transportCost.collectAsStateWithLifecycle()
    val linkedCosts by vm.linkedCosts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.action_share)
    LaunchedEffect(vm) { vm.shareRequests.collect { (file, mime) -> if (!FileSharing.share(context, file, mime, shareTitle)) shareFailed(context) } }
    var showPay by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val isSale = vm.mode == TxnMode.SALE
    Scaffold(
        topBar = {
            KTopBar(stringResource(if (isSale) R.string.sale_title else R.string.purchase_title), onBack) {
                if (v?.deleted == false) {
                    IconButton(onClick = { onEdit(vm.mode, vm.id) }) { Icon(Icons.Default.Edit, stringResource(R.string.action_edit)) }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
                }
            }
        },
    ) { padding ->
        val t = v ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (t.deleted) item { Text(stringResource(R.string.txn_deleted), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium) }
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val name = t.partyName ?: stringResource(R.string.walk_in_customer)
                        if (t.partyId != null) {
                            TextButton(onClick = { onOpenParty(if (isSale) PartyKind.CUSTOMER else PartyKind.SUPPLIER, t.partyId) }, modifier = Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.titleLarge)
                            }
                        } else Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        t.saleStatus?.let { SaleStatusBadge(it) }
                        t.purchaseStatus?.let { PurchaseStatusBadge(it) }
                    }
                    InfoRow(stringResource(R.string.field_date), t.date.display())
                    t.dueDate?.let { InfoRow(stringResource(R.string.field_due_date), it.display(), valueColor = if (t.balance > 0 && !it.isAfter(vm.today)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.field_lines)) {
                    lines.forEach { l ->
                        Text(l.text, style = MaterialTheme.typography.titleMedium)
                        InfoRow(stringResource(R.string.line_detail, formatQty(l.quantity), l.unitName, money(l.price)), money(l.total))
                    }
                    if (t.deliveryFee > 0) InfoRow(stringResource(R.string.field_delivery_fee), money(t.deliveryFee))
                    InfoRow(stringResource(R.string.total), money(t.total), bold = true)
                    InfoRow(stringResource(R.string.paid), money(t.paid))
                    InfoRow(stringResource(R.string.balance), money(t.balance), bold = true,
                        valueColor = if (t.balance > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    if (isSale) {
                        val profit = lines.sumOf { it.total - (it.cost ?: 0) }
                        InfoRow(stringResource(R.string.gross_profit), money(profit), valueColor = if (profit < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item {
                SectionCard(title = stringResource(if (isSale) R.string.delivery_title else R.string.pickup_title)) {
                    linkedCosts.forEach { c ->
                        TextButton(onClick = { onOpenExpense(c.expense.id) }) {
                            InfoRow("${c.expense.name} · ${c.expense.date.display()}", money(c.expense.amount))
                        }
                    }
                    transport?.let { cost ->
                        InfoRow(stringResource(if (isSale) R.string.net_delivery_cost else R.string.pickup_cost), money(cost), bold = true)
                    }
                    if (!t.deleted) BigButton(
                        stringResource(if (isSale) R.string.action_add_delivery_cost else R.string.action_add_pickup_cost),
                        { onAddTransport(vm.mode, vm.id) }, icon = Icons.Default.LocalShipping,
                        container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            if (isSale && !t.deleted) item {
                BigButton(stringResource(R.string.action_share_receipt), { vm.previewReceipt() }, icon = Icons.Default.Receipt,
                    container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            if (t.balance > 0 && !t.deleted) item {
                BigButton(stringResource(if (isSale) R.string.action_receive_payment else R.string.action_pay_supplier), { showPay = true }, icon = Icons.Default.Payments)
            }
            if (paymentList.isNotEmpty()) item {
                SectionCard(title = stringResource(R.string.payment_history)) {
                    paymentList.forEach { p ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            InfoRow(p.date.display() + (p.note?.let { " · $it" } ?: ""), money(p.amount))
                            if (!t.deleted) IconButton(onClick = { vm.deletePayment(p.id) }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
                        }
                    }
                }
            }
            t.notes?.let { item { SectionCard(title = stringResource(R.string.field_note)) { Text(it) } } }
        }
        if (showPay) PaymentDialog(
            title = stringResource(if (isSale) R.string.action_receive_payment else R.string.action_pay_supplier),
            balance = t.balance,
            today = vm.today,
            onDismiss = { showPay = false },
            onSave = { amount, date, note, _ -> vm.addPayment(amount, date, note) { showPay = false } },
        )
    }
    vm.receiptPreview?.let { image ->
        DocumentPreview(
            title = stringResource(R.string.receipt_preview_title),
            pages = listOf(image),
            onDismiss = vm::closeReceiptPreview,
            naturalWidth = 340.dp,
        ) {
            BigButton(stringResource(R.string.receipt_as_image), { vm.shareReceipt(asImage = true) }, Modifier.weight(1f), icon = Icons.Default.Image)
            BigButton(stringResource(R.string.receipt_as_pdf), { vm.shareReceipt(asImage = false) }, Modifier.weight(1f), icon = Icons.Default.PictureAsPdf,
                container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
    if (confirmDelete) ConfirmDialog(
        stringResource(R.string.action_delete),
        stringResource(if (isSale) R.string.sale_delete_confirm else R.string.purchase_delete_confirm),
        stringResource(R.string.action_delete),
        onConfirm = { vm.delete(onBack) },
        onDismiss = { confirmDelete = false },
    )
}
