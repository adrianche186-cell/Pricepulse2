package com.adrian.pricepulse.ui.home

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.adrian.pricepulse.R
import com.adrian.pricepulse.ui.compare.CompareScreen
import com.adrian.pricepulse.ui.history.ProductHistoryScreen
import com.adrian.pricepulse.ui.theme.PP_Danger
import com.adrian.pricepulse.ui.theme.PP_DarkBorder
import com.adrian.pricepulse.ui.theme.PP_LightBorder
import com.adrian.pricepulse.ui.theme.PP_Text2
import com.adrian.pricepulse.ui.theme.PP_Text2Dark
import kotlinx.coroutines.flow.collectLatest

private val CardShape = RoundedCornerShape(16.dp)
private val ThumbShape = RoundedCornerShape(12.dp)

private val PriceDownColor = Color(0xFF22C55E)
private val PriceUpColor = Color(0xFFEF4444)

private val IntervalOptions = listOf(1, 3, 6, 9, 12)

@Composable
fun HomeScreen(
    initialHistoryProductId: Long = 0L,
    onHistoryIntentConsumed: () -> Unit = {},
    sharedUrl: String? = null,
    onSharedUrlConsumed: () -> Unit = {},
    vm: HomeViewModel = viewModel()
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedHistoryProductId by remember { mutableLongStateOf(0L) }
    var selectedCompareProductId by remember { mutableLongStateOf(0L) }

    val products by vm.products.collectAsState()
    val sortType by vm.sortType.collectAsState()
    val groups by vm.groups.collectAsState()
    val selectedGroup by vm.selectedGroup.collectAsState()

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri -> if (uri != null) vm.exportCsv(uri) }
    )
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> if (uri != null) vm.importLinks(uri) }
    )

    val borderColor = if (isSystemInDarkTheme()) PP_DarkBorder else PP_LightBorder
    val subTextColor = if (isSystemInDarkTheme()) PP_Text2Dark else PP_Text2

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        vm.message.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(initialHistoryProductId) {
        if (initialHistoryProductId > 0L) {
            selectedHistoryProductId = initialHistoryProductId
            onHistoryIntentConsumed()
        }
    }

    // "Share" din browser/aplicatii de magazin -> produs nou
    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            vm.addUrl(sharedUrl)
            onSharedUrlConsumed()
        }
    }

    // Back de sistem inchide sub-ecranul, nu aplicatia
    BackHandler(enabled = selectedCompareProductId > 0L || selectedHistoryProductId > 0L) {
        selectedCompareProductId = 0L
        selectedHistoryProductId = 0L
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            selectedCompareProductId > 0L -> {
                CompareScreen(
                    productId = selectedCompareProductId,
                    onBack = { selectedCompareProductId = 0L }
                )
            }

            selectedHistoryProductId > 0L -> {
                HistoryHost(
                    productId = selectedHistoryProductId,
                    onBack = { selectedHistoryProductId = 0L }
                )
            }

            else -> {
                HomeContent(
                    products = products,
                    sortType = sortType,
                    groups = groups,
                    selectedGroup = selectedGroup,
                    onGroupSelect = { vm.selectGroup(it) },
                    onExport = { exportLauncher.launch("pricepulse_history.csv") },
                    onImport = { importLauncher.launch(arrayOf("*/*")) },
                    onSaveSettings = { id, target, percent, group ->
                        vm.saveSettings(id, target, percent, group)
                    },
                    borderColor = borderColor,
                    subTextColor = subTextColor,
                    onAdd = { vm.addUrl(it) },
                    onSortChange = { vm.setSortType(it) },
                    onCheckAll = { vm.checkNowAll() },
                    onOpenUrl = { productUrl ->
                        context.startActivity(Intent(Intent.ACTION_VIEW, productUrl.toUri()))
                    },
                    onDelete = { id -> vm.delete(id) },
                    onIntervalChange = { id, hours -> vm.updateInterval(id, hours) },
                    onNow = { id -> vm.checkNow(id) },
                    onHistory = { id -> selectedHistoryProductId = id },
                    onCompare = { id -> selectedCompareProductId = id }
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }
}

@Composable
private fun HistoryHost(
    productId: Long,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            ProductHistoryScreen(productId = productId)
        }
    }
}

@Composable
private fun HomeContent(
    products: List<UiProduct>,
    sortType: SortType,
    groups: List<String>,
    selectedGroup: String?,
    onGroupSelect: (String?) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onSaveSettings: (Long, String, String, String) -> Unit,
    borderColor: Color,
    subTextColor: Color,
    onAdd: (String) -> Unit,
    onSortChange: (SortType) -> Unit,
    onCheckAll: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDelete: (Long) -> Unit,
    onIntervalChange: (Long, Int) -> Unit,
    onNow: (Long) -> Unit,
    onHistory: (Long) -> Unit,
    onCompare: (Long) -> Unit
) {
    // textul din camp tinut local: nu mai recompune tot ecranul la fiecare tasta
    var url by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "header") {
            HeaderSection(onCheckAll = onCheckAll, onExport = onExport, onImport = onImport)
        }

        item(key = "summary") {
            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Text("Produse urmărite"); Text(products.size.toString(), style = MaterialTheme.typography.headlineLarge) }
                    Column { Text("Prețuri în scădere"); Text(products.count { it.priceDrop == true }.toString(), style = MaterialTheme.typography.headlineLarge) }
                }
            }
        }
        item(key = "add") {
            AddSection(
                url = url,
                onUrlChange = { url = it },
                borderColor = borderColor,
                onAdd = {
                    val clean = url.trim()
                    if (clean.isNotEmpty()) {
                        onAdd(clean)
                        url = ""
                    }
                }
            )
        }

        if (groups.isNotEmpty()) {
            item(key = "groups") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedGroup == null,
                            onClick = { onGroupSelect(null) },
                            label = { Text("All") }
                        )
                    }
                    items(groups) { g ->
                        FilterChip(
                            selected = selectedGroup == g,
                            onClick = { onGroupSelect(if (selectedGroup == g) null else g) },
                            label = { Text(g) }
                        )
                    }
                }
            }
        }

        item(key = "title") {
            TitleRow(
                count = products.size,
                totalText = basketTotal(products, selectedGroup),
                sortType = sortType,
                subTextColor = subTextColor,
                onSortChange = onSortChange
            )
        }

        if (products.isEmpty()) {
            item(key = "empty") {
                EmptyState(borderColor = borderColor, subTextColor = subTextColor)
            }
        } else {
            items(products, key = { it.id }) { product ->
                ProductCard(
                    product = product,
                    borderColor = borderColor,
                    subTextColor = subTextColor,
                    onOpenUrl = { onOpenUrl(product.url) },
                    onDelete = { onDelete(product.id) },
                    onIntervalChange = { hours -> onIntervalChange(product.id, hours) },
                    onNow = { onNow(product.id) },
                    onHistory = { onHistory(product.id) },
                    onCompare = { onCompare(product.id) },
                    onSaveSettings = { target, percent, group ->
                        onSaveSettings(product.id, target, percent, group)
                    }
                )
            }
        }
    }
}

/** Totalul "cosului" (suma preturilor curente) cand e selectat un grup; doar daca moneda e aceeasi. */
private fun basketTotal(products: List<UiProduct>, selectedGroup: String?): String? {
    if (selectedGroup == null) return null
    val priced = products.filter { it.currentPriceRaw != null }
    if (priced.isEmpty()) return null
    val currency = priced.first().currency
    if (priced.any { it.currency != currency }) return null
    val total = priced.sumOf { it.currentPriceRaw ?: 0L }
    return String.format("%.2f %s", total / 100.0, currency)
}

@Composable
private fun HeaderSection(
    onCheckAll: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = androidx.compose.ui.graphics.RectangleShape,
            color = Color.Transparent,
            modifier = Modifier.size(68.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.pricepulse_logo),
                contentDescription = "PricePulse Logo",
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = "PricePulse",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )

        IconButton(onClick = onCheckAll) {
            Icon(Icons.Default.Refresh, contentDescription = "Update all")
        }

        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Menu")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Export history (CSV)") },
                    onClick = { menuOpen = false; onExport() }
                )
                DropdownMenuItem(
                    text = { Text("Import product links") },
                    onClick = { menuOpen = false; onImport() }
                )
            }
        }
    }
}

@Composable
private fun AddSection(
    url: String,
    onUrlChange: (String) -> Unit,
    borderColor: Color,
    onAdd: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    Card(
        shape = CardShape,
        border = BorderStroke(1.dp, borderColor),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = url,
                onValueChange = onUrlChange,
                placeholder = { Text("Paste product link") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { onAdd() }),
                trailingIcon = {
                    IconButton(onClick = {
                        clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }
                            ?.let(onUrlChange)
                    }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste")
                    }
                }
            )

            Spacer(modifier = Modifier.width(10.dp))

            Button(
                onClick = onAdd,
                enabled = url.isNotBlank(),
                modifier = Modifier.height(56.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Add", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TitleRow(
    count: Int,
    totalText: String?,
    sortType: SortType,
    subTextColor: Color,
    onSortChange: (SortType) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Tracked products",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = (if (count == 1) "1 product" else "$count products") +
                    (totalText?.let { " · Total $it" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = subTextColor
            )
        }

        Box {
            TextButton(onClick = { expanded = true }) {
                Icon(
                    Icons.AutoMirrored.Filled.Sort,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(sortShortLabel(sortType), fontWeight = FontWeight.SemiBold)
            }

            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                SortType.entries.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(sortLabel(type)) },
                        onClick = {
                            expanded = false
                            onSortChange(type)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyState(
    borderColor: Color,
    subTextColor: Color
) {
    Card(
        shape = CardShape,
        border = BorderStroke(1.dp, borderColor),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "No products yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Paste a product link above, or use Share from your browser or store app.",
                style = MaterialTheme.typography.bodyMedium,
                color = subTextColor
            )
        }
    }
}

@Composable
private fun ProductCard(
    product: UiProduct,
    borderColor: Color,
    subTextColor: Color,
    onOpenUrl: () -> Unit,
    onDelete: () -> Unit,
    onIntervalChange: (Int) -> Unit,
    onNow: () -> Unit,
    onHistory: () -> Unit,
    onCompare: () -> Unit,
    onSaveSettings: (String, String, String) -> Unit
) {
    val changeColor = when (product.priceDrop) {
        true -> PriceDownColor
        false -> PriceUpColor
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    if (showSettings) {
        SettingsDialog(
            product = product,
            onDismiss = { showSettings = false },
            onSave = { target, percent, group ->
                showSettings = false
                onSaveSettings(target, percent, group)
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete product?") },
            text = { Text("\"${product.title}\" and its price history will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("Delete", color = PP_Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }

    Card(
        shape = CardShape,
        border = BorderStroke(1.dp, borderColor),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onHistory) // tap pe card = istoric
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 4.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Thumbnail(
                    imageUrl = product.imageUrl,
                    borderColor = borderColor,
                    title = product.title
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = product.title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = product.currentPrice,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        product.priceChangeText?.let { change ->
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = changeColor.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = change,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = changeColor,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    product.oldPrice?.let { old ->
                        Text(
                            text = "was $old",
                            style = MaterialTheme.typography.bodySmall,
                            color = subTextColor,
                            maxLines = 1
                        )
                    }

                    val hasBadges = product.lowestEver || product.targetText != null ||
                        !product.inStock || !product.groupName.isNullOrBlank()
                    if (hasBadges) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!product.inStock) {
                                item { StatusPill("Out of stock", PP_Danger) }
                            }
                            if (product.lowestEver) {
                                item { StatusPill("Lowest price", PriceDownColor) }
                            }
                            product.targetText?.let { t ->
                                item {
                                    if (product.targetReached) {
                                        StatusPill("Target hit", MaterialTheme.colorScheme.primary)
                                    } else {
                                        StatusPill("Target $t", subTextColor)
                                    }
                                }
                            }
                            product.groupName?.takeIf { it.isNotBlank() }?.let { g ->
                                item { StatusPill(g, subTextColor) }
                            }
                        }
                    }
                }

                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More")
                    }

                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Open store page") },
                            onClick = { menuOpen = false; onOpenUrl() }
                        )
                        if (product.hasCompareResults) {
                            DropdownMenuItem(
                                text = { Text("Compare stores") },
                                onClick = { menuOpen = false; onCompare() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Check now") },
                            onClick = { menuOpen = false; onNow() }
                        )
                        DropdownMenuItem(
                            text = { Text("Alerts & group…") },
                            onClick = { menuOpen = false; showSettings = true }
                        )

                        HorizontalDivider()

                        IntervalOptions.forEach { h ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Check every $h h",
                                        fontWeight = if (h == product.checkIntervalHours) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = { menuOpen = false; onIntervalChange(h) }
                            )
                        }

                        HorizontalDivider()

                        DropdownMenuItem(
                            text = { Text("Delete", color = PP_Danger) },
                            onClick = { menuOpen = false; confirmDelete = true }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Next check ${product.countdownText} · every ${product.checkIntervalHours}h",
                    style = MaterialTheme.typography.bodySmall,
                    color = subTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (product.hasCompareResults) {
                    AssistChip(
                        onClick = onCompare,
                        label = { Text("Compare") }
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun SettingsDialog(
    product: UiProduct,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var target by remember { mutableStateOf(product.targetInput) }
    var percent by remember { mutableStateOf(product.notifyDropPercent.toString()) }
    var group by remember { mutableStateOf(product.groupName.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alerts & group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("Target price (${product.currency})") },
                    placeholder = { Text("e.g. 2999.00") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedTextField(
                    value = percent,
                    onValueChange = { percent = it.filter(Char::isDigit).take(2) },
                    label = { Text("Notify on drops of at least (%)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(
                    value = group,
                    onValueChange = { group = it.take(24) },
                    label = { Text("Group (e.g. New PC)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(target, percent, group) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun Thumbnail(
    imageUrl: String?,
    borderColor: Color,
    title: String
) {
    Surface(
        shape = ThumbShape,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.size(78.dp)
    ) {
        if (imageUrl.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        } else {
            AsyncImage(
                model = imageUrl,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

private fun sortLabel(type: SortType): String {
    return when (type) {
        SortType.RECENTLY_ADDED -> "Recently added"
        SortType.NEXT_CHECK -> "Next check"
        SortType.LATEST_CHECK -> "Latest check"
        SortType.BIGGEST_DROP -> "Biggest drop"
        SortType.BIGGEST_INCREASE -> "Biggest increase"
    }
}

private fun sortShortLabel(type: SortType): String {
    return when (type) {
        SortType.RECENTLY_ADDED -> "Recent"
        SortType.NEXT_CHECK -> "Next"
        SortType.LATEST_CHECK -> "Latest"
        SortType.BIGGEST_DROP -> "Drop"
        SortType.BIGGEST_INCREASE -> "Rise"
    }
}