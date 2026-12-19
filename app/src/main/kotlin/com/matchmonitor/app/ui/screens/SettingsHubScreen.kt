package com.matchmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun SettingsHubScreen(
    onOpenRetentionSettings: () -> Unit,
    onOpenMonitoringSettings: () -> Unit,
    onOpenScoringEvents: () -> Unit,
    onOpenOddsHistory: () -> Unit,
    modifier: Modifier = Modifier,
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
