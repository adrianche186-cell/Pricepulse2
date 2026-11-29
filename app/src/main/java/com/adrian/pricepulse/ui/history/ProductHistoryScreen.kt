package com.adrian.pricepulse.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.adrian.pricepulse.data.entity.PriceHistoryEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val HistoryCardShape = RoundedCornerShape(16.dp)
private val HeaderImageShape = RoundedCornerShape(14.dp)

private val PriceDownColor = Color(0xFF22C55E)
private val PriceUpColor = Color(0xFFEF4444)

private data class PriceChangeItem(
    val newPrice: Long,
    val oldPrice: Long,
    val currency: String,
    val timestamp: Long
)

@Composable
fun ProductHistoryScreen(
    productId: Long,
    vm: ProductHistoryViewModel = viewModel()
) {
    val product by vm.product.collectAsState()
    val history by vm.history.collectAsState()
    val isLoading by vm.isLoading.collectAsState()
    val error by vm.error.collectAsState()

    LaunchedEffect(productId) {
        vm.load(productId)
    }

    val currentEntry = history.firstOrNull()
    val startingEntry = history.lastOrNull()
    val lowestEntry = history.minByOrNull { it.price }
    val highestEntry = history.maxByOrNull { it.price }

    val startingPrice = startingEntry?.let { formatPrice(it.price, it.currency) } ?: "-"
    val currentPrice = currentEntry?.let { formatPrice(it.price, it.currency) } ?: "-"
    val lowestPrice = lowestEntry?.let { formatPrice(it.price, it.currency) } ?: "-"
    val highestPrice = highestEntry?.let { formatPrice(it.price, it.currency) } ?: "-"

    val priceChanges = buildPriceChanges(history)
    val checkCount = history.size
    val changeCount = priceChanges.size

    when {
        isLoading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }

        error != null -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ScreenTitle()
                }

                item {
                    InfoCard(
                        title = "Could not load history",
                        message = error ?: "Unknown error"
                    )
                }
            }
        }

        product == null -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ScreenTitle()
                }

                item {
                    InfoCard(
                        title = "Product not found",
                        message = "This product no longer exists in the local database."
                    )
                }
            }
        }

        history.isEmpty() -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ScreenTitle()
                }

                item {
                    ProductHeaderCard(
                        title = product?.title ?: "Product loading...",
                        url = product?.url.orEmpty(),
                        imageUrl = product?.imageUrl,
                        checkCount = 0,
                        changeCount = 0
                    )
                }

                item {
                    InfoCard(
                        title = "No history yet",
                        message = "The product exists, but no successful price check has been saved yet. Tap Now on the product card and try again."
                    )
                }
            }
        }

        else -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ScreenTitle()
                }

                item {
                    ProductHeaderCard(
                        title = product?.title ?: "Product loading...",
                        url = product?.url.orEmpty(),
                        imageUrl = product?.imageUrl,
                        checkCount = checkCount,
                        changeCount = changeCount
                    )
                }

                if (history.size >= 2) {
                    item {
                        PriceChartCard(history = history)
                    }
                }

                item {
                    StatsCard(
                        startingPrice = startingPrice,
                        currentPrice = currentPrice,
                        lowestPrice = lowestPrice,
                        highestPrice = highestPrice
                    )
                }

                item {
                    if (priceChanges.isEmpty()) {
                        InfoCard(
                            title = "No price changes yet",
                            message = "Checks exist for this product, but the price has stayed the same so far."
                        )
                    } else {
                        SectionTitle(title = "Price Changes")
                    }
                }

                if (priceChanges.isNotEmpty()) {
                    items(priceChanges) { change ->
                        PriceChangeRow(change = change)
                    }
                }
            }
        }
    }
}

/**
 * Grafic de pret in timp (axa X proportionala cu timpul), cu linii punctate la minim si maxim.
 */
@Composable
private fun PriceChartCard(history: List<PriceHistoryEntity>) {
    val points = history.sortedBy { it.timestamp }
    val minP = points.minOf { it.price }
    val maxP = points.maxOf { it.price }
    val currency = points.last().currency
    val lineColor = MaterialTheme.colorScheme.primary
    val guideColor = MaterialTheme.colorScheme.outlineVariant
    val last = points.last().price
    val first = points.first().price
    val endColor = if (last <= first) PriceDownColor else PriceUpColor

    Card(
        shape = HistoryCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Price over time",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(12.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
            ) {
                val padV = 8.dp.toPx()
                val h = size.height - padV * 2
                val w = size.width
                val t0 = points.first().timestamp.toDouble()
                val span = (points.last().timestamp - points.first().timestamp).coerceAtLeast(1L).toDouble()
                val range = (maxP - minP).coerceAtLeast(1L).toDouble()

                fun x(ts: Long) = (((ts - t0) / span) * w).toFloat()
                fun y(price: Long) = (padV + h - ((price - minP) / range) * h).toFloat()

                val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                drawLine(guideColor, Offset(0f, y(maxP)), Offset(w, y(maxP)), strokeWidth = 1.dp.toPx(), pathEffect = dash)
                drawLine(guideColor, Offset(0f, y(minP)), Offset(w, y(minP)), strokeWidth = 1.dp.toPx(), pathEffect = dash)

                // linie in trepte: pretul ramane constant pana la urmatoarea schimbare
                val path = Path()
                points.forEachIndexed { i, pt ->
                    val px = x(pt.timestamp)
                    val py = y(pt.price)
                    if (i == 0) {
                        path.moveTo(px, py)
                    } else {
                        path.lineTo(px, y(points[i - 1].price))
                        path.lineTo(px, py)
                    }
                }
                path.lineTo(w, y(last))

                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )

                points.forEach { pt ->
                    drawCircle(lineColor, radius = 3.dp.toPx(), center = Offset(x(pt.timestamp), y(pt.price)))
                }
                drawCircle(endColor, radius = 5.dp.toPx(), center = Offset(x(points.last().timestamp), y(last)))
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Min ${formatPrice(minP, currency)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = PriceDownColor,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Max ${formatPrice(maxP, currency)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = PriceUpColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ScreenTitle() {
    Text(
        text = "Price History",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground
    )
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground
    )
}

@Composable
private fun ProductHeaderCard(
    title: String,
    url: String,
    imageUrl: String?,
    checkCount: Int,
    changeCount: Int
) {
    Card(
        shape = HistoryCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                shape = HeaderImageShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.size(84.dp)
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

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = compactUrl(url),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Checks done: $checkCount • Price changes: $changeCount",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun StatsCard(
    startingPrice: String,
    currentPrice: String,
    lowestPrice: String,
    highestPrice: String
) {
    Card(
        shape = HistoryCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            StatsRow(
                leftTitle = "Starting price",
                leftValue = startingPrice,
                rightTitle = "Current",
                rightValue = currentPrice
            )

            Spacer(modifier = Modifier.height(10.dp))

            StatsRow(
                leftTitle = "Lowest",
                leftValue = lowestPrice,
                rightTitle = "Highest",
                rightValue = highestPrice
            )
        }
    }
}

@Composable
private fun InfoCard(
    title: String,
    message: String
) {
    Card(
        shape = HistoryCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatsRow(
    leftTitle: String,
    leftValue: String,
    rightTitle: String,
    rightValue: String
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = leftTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = leftValue,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rightTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = rightValue,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun PriceChangeRow(change: PriceChangeItem) {
    val percentText = buildPercentChangeText(change)
    val isDrop = change.newPrice < change.oldPrice
    val percentColor = if (isDrop) PriceDownColor else PriceUpColor
    val directionText = if (isDrop) "↓ Price drop" else "↑ Price increase"

    Card(
        shape = HistoryCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatPrice(change.newPrice, change.currency),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )

                Text(
                    text = percentText,
                    style = MaterialTheme.typography.bodySmall,
                    color = percentColor,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            HorizontalDivider()

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = directionText,
                style = MaterialTheme.typography.bodySmall,
                color = percentColor
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = "${formatPrice(change.oldPrice, change.currency)} → ${formatPrice(change.newPrice, change.currency)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = formatTimestamp(change.timestamp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun buildPriceChanges(history: List<PriceHistoryEntity>): List<PriceChangeItem> {
    if (history.size < 2) return emptyList()

    val changes = mutableListOf<PriceChangeItem>()

    for (index in 0 until history.lastIndex) {
        val newer = history[index]
        val older = history[index + 1]

        if (newer.price != older.price) {
            changes.add(
                PriceChangeItem(
                    newPrice = newer.price,
                    oldPrice = older.price,
                    currency = newer.currency,
                    timestamp = newer.timestamp
                )
            )
        }
    }

    return changes
}

private fun buildPercentChangeText(change: PriceChangeItem): String {
    if (change.oldPrice <= 0L) return "0%"

    val diff = change.newPrice - change.oldPrice
    val percent = (abs(diff).toDouble() / change.oldPrice.toDouble()) * 100.0
    val sign = if (diff < 0L) "↓" else "↑"

    return "$sign ${String.format(Locale.getDefault(), "%.1f", percent)}%"
}

private fun compactUrl(url: String): String {
    return url
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
}

private fun formatPrice(priceCents: Long, currency: String): String {
    return String.format(Locale.getDefault(), "%.2f %s", priceCents / 100.0, currency)
}

private fun formatTimestamp(timestamp: Long): String {
    val formatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
    return formatter.format(Date(timestamp))
}