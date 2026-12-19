package com.matchmonitor.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.core.model.OptionOddsSummary
import com.matchmonitor.core.model.PairedMarketRow
import com.matchmonitor.core.model.PairedMarketTable
import com.matchmonitor.core.model.PairedTableLayout

@Composable
fun PairedMarketTableCard(
    table: PairedMarketTable,
    modifier: Modifier = Modifier,
    initialVisibleRows: Int = 5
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

            if (table.layout == PairedTableLayout.TWO_COLUMN_PAIRED) {
                // Summary Bar: side 1 vs side 2 distinct variable count & total odds registrations
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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

                val rowsToShow = if (expanded || table.pairedRows.size <= initialVisibleRows) {
                    table.pairedRows
                } else {
                    table.pairedRows.take(initialVisibleRows)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowsToShow.forEach { row ->
                        PairedMarketRowView(row = row)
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
                                modifier = Modifier.weight(1f)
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
                                OptionCell(option = pair[0], modifier = Modifier.weight(1f))
                                OptionCell(option = pair.getOrNull(1), modifier = Modifier.weight(1f))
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
private fun PairedMarketRowView(row: PairedMarketRow) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top
    ) {
        OptionCell(
            option = row.sideOne,
            modifier = Modifier.weight(1f)
        )
        OptionCell(
            option = row.sideTwo,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun OptionCell(
    option: OptionOddsSummary?,
    modifier: Modifier = Modifier
) {
    val bgColor = when {
        option == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        option.isCurrentlyRemoved -> MatchMonitorColors.WarningRedBg.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val borderColor = when {
        option == null -> MaterialTheme.colorScheme.outlineVariant
        option.isCurrentlyRemoved -> MatchMonitorColors.WarningRedText.copy(alpha = 0.4f)
        else -> MaterialTheme.colorScheme.outline
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        if (option == null) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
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
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = option.selectionName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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
