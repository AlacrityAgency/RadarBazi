package com.matchmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.matchmonitor.app.ui.theme.AppThemeMode
import com.matchmonitor.app.ui.theme.MatchMonitorColors

@Composable
fun SettingsHubScreen(
    onOpenRetentionSettings: () -> Unit,
    onOpenMonitoringSettings: () -> Unit,
    onOpenScoringEvents: () -> Unit,
    onOpenOddsHistory: () -> Unit,
    modifier: Modifier = Modifier,
    themeMode: AppThemeMode = AppThemeMode.DARK,
    onSelectThemeMode: (AppThemeMode) -> Unit = {},
    onOpenDiagnostics: () -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = "تنظیمات و گزارش‌های دقیق", style = MaterialTheme.typography.titleLarge)

        // Theme Mode Card (Dark / Light / System)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "ظاهر و تم برنامه (تاریک / روشن)",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "حالت نمایش را بین تم تاریک (مناسب پایش طولانی شبانه)، تم روشن یا هماهنگ با سیستم گوشی تنظیم کنید.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val selected = themeMode == mode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectThemeMode(mode) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MatchMonitorColors.PrimarySolid else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = mode.persianLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) MatchMonitorColors.OnPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(vertical = 10.dp)
                                        .align(Alignment.CenterVertically),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        SettingsNavCard(
            title = "عیب‌یابی خواندن صفحه",
            subtitle = "متن خام خوانده‌شده از 1xBet، نتیجه تشخیص تیم‌ها/امتیاز/ضرایب و ارسال گزارش برای پشتیبانی",
            onClick = onOpenDiagnostics
        )

        SettingsNavCard(
            title = "تنظیمات حافظه (Live / Archive)",
            subtitle = "تغییر بین حالت زنده (فقط RAM) و آرشیو SQLite، مدت نگهداری ۱۴ روزه و پاک‌سازی کامل داده‌ها",
            onClick = onOpenRetentionSettings
        )
        SettingsNavCard(
            title = "تنظیمات پایش و شبیه‌ساز",
            subtitle = "بسته‌های هدف، قوانین استخراج JSON، مجوزهای Accessibility و MediaProjection OCR و اجرای شبیه‌ساز ۲ یا ۹۲ مسابقه",
            onClick = onOpenMonitoringSettings
        )
        SettingsNavCard(
            title = "لیست رویدادهای امتیاز (Q1–Q4)",
            subtitle = "فیلتر بر اساس مسابقه و کوارتر ۱ تا ۴ با نمایش دقیقه، ثانیه، امتیاز و زمان دقیق مشاهده",
            onClick = onOpenScoringEvents
        )
        SettingsNavCard(
            title = "تاریخچه ضرایب (Append-Only)",
            subtitle = "روند زمانی تغییرات ضرایب، مقادیر قبلی و جدید، تفاضل عددی و فیلتر بازار",
            onClick = onOpenOddsHistory
        )
    }
}

@Composable
private fun SettingsNavCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
