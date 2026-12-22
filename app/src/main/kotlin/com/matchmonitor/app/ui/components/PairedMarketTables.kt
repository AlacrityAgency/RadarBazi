package com.matchmonitor.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.OptionOddsSummary
import com.matchmonitor.core.model.PairedMarketRow
import com.matchmonitor.core.model.PairedMarketTable
import com.matchmonitor.core.model.PairedTableLayout

@Composable
fun PairedMarketTableCard(
    table: PairedMarketTable,
    modifier: Modifier = Modifier,
    initialVisibleRows: Int = 5,
    onOptionClick: ((table: PairedMarketTable, option: OptionOddsSummary) -> Unit)? = null
) {
    var expanded by remember(table.marketName, table.quarter, table.pairedRows.size) {
        mutableStateOf(false)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Table Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "جدول ${table.marketName}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                StatusBadge(
                    text = table.quarter.toPersianLabel(),
                    backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            if (onOptionClick != null) {
                Text(
                    text = "برای مشاهده جزئیات هر تغییر ضریب، روی هر گزینه بزنید.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (table.layout == PairedTableLayout.TWO_COLUMN_PAIRED) {
                // Summary Bar: side 1 (Left = Home / Team 1) vs side 2 (Right = Away / Team 2), matching 1xBet
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = table.sideOneHeader,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${table.sideOneOptionCount} متغیر | ${table.sideOneTotalRecords} ثبت ضریب",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = table.sideTwoHeader,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${table.sideTwoOptionCount} متغیر | ${table.sideTwoTotalRecords} ثبت ضریب",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                val rowsToShow = if (expanded || table.pairedRows.size <= initialVisibleRows) {
                    table.pairedRows
                } else {
                    table.pairedRows.take(initialVisibleRows)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowsToShow.forEach { row ->
                        PairedMarketRowView(
                            row = row,
                            onOptionClick = onOptionClick?.let { cb -> { opt -> cb(table, opt) } }
                        )
                    }
                }

                if (table.pairedRows.size > initialVisibleRows) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(
                                text = if (expanded) {
                                    "جمع کردن جدول (نمایش ۵ ردیف اول)"
                                } else {
                                    "نمایش همه ${table.pairedRows.size} ردیف متغیر (+${table.pairedRows.size - initialVisibleRows} ردیف دیگر)"
                                }
                            )
                        }
                    }
                }
            } else {
                // 2-way or 3-way Outcome row (تیم برنده / نتیجه / دابل شانس / 1X2);
                // if a market has >3 flat outcomes, render in clean 2-column rows with 5-row pagination.
                Text(
                    text = "${table.sideOneOptionCount} گزینه | مجموع ${table.sideOneTotalRecords} ثبت ضریب",
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (table.flatOutcomes.size <= 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        table.flatOutcomes.forEach { option ->
                            OptionCell(
                                option = option,
                                modifier = Modifier.weight(1f),
                                onClick = onOptionClick?.let { cb -> { cb(table, option) } }
                            )
                        }
                    }
                } else {
                    val chunkedRows = table.flatOutcomes.chunked(2)
                    val rowsToShow = if (expanded || chunkedRows.size <= initialVisibleRows) {
                        chunkedRows
                    } else {
                        chunkedRows.take(initialVisibleRows)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowsToShow.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                OptionCell(
                                    option = pair[0],
                                    modifier = Modifier.weight(1f),
                                    onClick = onOptionClick?.let { cb -> { cb(table, pair[0]) } }
                                )
                                val second = pair.getOrNull(1)
                                OptionCell(
                                    option = second,
                                    modifier = Modifier.weight(1f),
                                    onClick = if (second != null && onOptionClick != null) {
                                        { onOptionClick(table, second) }
                                    } else null
                                )
                            }
                        }
                    }
                    if (chunkedRows.size > initialVisibleRows) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            TextButton(onClick = { expanded = !expanded }) {
                                Text(
                                    text = if (expanded) {
                                        "جمع کردن جدول (نمایش ۵ ردیف اول)"
                                    } else {
                                        "نمایش همه ${chunkedRows.size} ردیف (+${chunkedRows.size - initialVisibleRows} ردیف دیگر)"
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PairedMarketRowView(
    row: PairedMarketRow,
    onOptionClick: ((OptionOddsSummary) -> Unit)?
) {
    val sideOne = row.sideOne
    val sideTwo = row.sideTwo
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Top
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                OptionCell(
                    option = sideOne,
                    modifier = Modifier.weight(1f),
                    onClick = if (sideOne != null && onOptionClick != null) {
                        { onOptionClick(sideOne) }
                    } else null
                )
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                OptionCell(
                    option = sideTwo,
                    modifier = Modifier.weight(1f),
                    onClick = if (sideTwo != null && onOptionClick != null) {
                        { onOptionClick(sideTwo) }
                    } else null
                )
            }
        }
    }
}

@Composable
private fun OptionCell(
    option: OptionOddsSummary?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val bgColor = when {
        option == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        option.isCurrentlyRemoved -> MatchMonitorColors.WarningRedBg.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val borderColor = when {
        option == null -> MaterialTheme.colorScheme.outlineVariant
        option.isCurrentlyRemoved -> MatchMonitorColors.WarningRedText.copy(alpha = 0.4f)
        option.valueChangeCount > 0 && onClick != null -> MatchMonitorColors.Primary.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outline
    }

    val clickableMod = if (option != null && onClick != null) {
        modifier.clickable(onClick = onClick)
    } else {
        modifier
    }

    Surface(
        modifier = clickableMod,
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        if (option == null) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "—",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = option.selectionName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = option.latestOddsRaw,
                        style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle).copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (option.isCurrentlyRemoved) {
                            MatchMonitorColors.WarningRedText
                        } else {
                            MatchMonitorColors.Primary
                        }
                    )
                    if (onClick != null) {
                        Text(
                            text = if (option.valueChangeCount > 0) "تاریخچه (${option.valueChangeCount}) ›" else "جزئیات ›",
                            style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                            color = MatchMonitorColors.Primary
                        )
                    }
                }
                val statsLine = if (option.valueChangeCount > 0) {
                    "ثبت: ${option.totalRecords} | تغییر: ${option.valueChangeCount} (شروع ${option.firstOddsRaw})"
                } else {
                    "تعداد ثبت: ${option.totalRecords}"
                }
                Text(
                    text = statsLine,
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!option.latestScoreClock.isNullOrBlank()) {
                    Text(
                        text = option.latestScoreClock!!,
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun OptionOddsHistoryDialog(
    table: PairedMarketTable,
    option: OptionOddsSummary,
    records: List<OddsHistoryRecord>,
    onDismiss: () -> Unit
) {
    val chronological = remember(records) {
        records.sortedWith(
            compareBy<OddsHistoryRecord>({ it.observedWallMs }, { it.sequenceIndex }, { it.oddsId })
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "${table.marketName} — ${option.selectionName}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        text = table.quarter.toPersianLabel(),
                        backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    StatusBadge(
                        text = "${chronological.size} ثبت | ${option.valueChangeCount} تغییر",
                        backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "شروع: ${option.firstOddsRaw}",
                            style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle)
                        )
                        Text(
                            text = "آخرین: ${option.latestOddsRaw}",
                            style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Bold),
                            color = MatchMonitorColors.Primary
                        )
                        if (option.minOddsNumeric != null && option.maxOddsNumeric != null) {
                            Text(
                                text = "بازه: ${option.minOddsNumeric}–${option.maxOddsNumeric}",
                                style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle)
                            )
                        }
                    }
                }

                if (chronological.isEmpty()) {
                    Text(
                        text = "رکوردی برای این گزینه یافت نشد.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(chronological, key = { _, r -> r.oddsId }) { index, rec ->
                            val isRemoved = rec.newOddsRaw == "REMOVED" || rec.oddsValueRaw == "REMOVED"
                            val isInitial = rec.previousOddsRaw == null && !isRemoved
                            val deltaText = SystemStatusHelper.formatDelta(rec.previousOddsNumeric, rec.newOddsNumeric)

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isRemoved) MatchMonitorColors.WarningRedBg.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(9.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = when {
                                                isRemoved -> "#${index + 1}  ${rec.previousOddsRaw ?: "؟"} ← حذف گزینه"
                                                isInitial -> "#${index + 1}  ثبت اولیه: ${rec.newOddsRaw}"
                                                else -> "#${index + 1}  ${rec.previousOddsRaw} ← ${rec.newOddsRaw}  ($deltaText)"
                                            },
                                            style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle).copy(
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = if (isRemoved) MatchMonitorColors.WarningRedText else MatchMonitorColors.Primary
                                        )
                                    }
                                    if (!rec.sourceReportedTime.isNullOrBlank()) {
                                        Text(
                                            text = "وضعیت بازی: ${rec.sourceReportedTime}",
                                            style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "زمان ثبت: ${SystemStatusHelper.formatLocalTimeMs(rec.observedWallMs)}",
                                        style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("بستن")
            }
        }
    )
}
