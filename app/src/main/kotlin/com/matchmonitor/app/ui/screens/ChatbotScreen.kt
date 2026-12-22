package com.matchmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.EmptyStateCard
import com.matchmonitor.app.ui.components.StatusBadge
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.viewmodel.ChatbotUiState
import com.matchmonitor.app.viewmodel.ChatbotViewModel
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.RetentionMode

@Composable
fun ChatbotRoute(
    preselectedMatchId: String? = null,
    viewModel: ChatbotViewModel = hiltViewModel()
) {
    LaunchedEffect(preselectedMatchId) {
        if (!preselectedMatchId.isNullOrBlank()) {
            viewModel.selectMatchId(preselectedMatchId)
        }
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ChatbotScreen(
        uiState = uiState,
        onScopeAllSelected = { viewModel.setScopeAllMatches(true) },
        onSelectMatch = viewModel::selectMatchId,
        onSendQuestion = viewModel::sendQuestion,
        onClearChat = viewModel::clearChat
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatbotScreen(
    uiState: ChatbotUiState,
    onScopeAllSelected: () -> Unit,
    onSelectMatch: (String) -> Unit,
    onSendQuestion: (String) -> Unit,
    onClearChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("") }
    var matchDropdownExpanded by remember { mutableStateOf(false) }
    val isImeVisible = WindowInsets.isImeVisible

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!isImeVisible) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "چت‌بات تحلیل مسابقات", style = MaterialTheme.typography.titleLarge)
                if (uiState.messages.isNotEmpty()) {
                    OutlinedButton(onClick = onClearChat) {
                        Text("پاک کردن گفتگو")
                    }
                }
            }
        }

        if (uiState.retentionConfig.mode == RetentionMode.LIVE && !isImeVisible) {
            StatusBadge(
                text = "حالت زنده (فقط RAM): تاریخچه گفتگو روی دیسک ذخیره نمی‌شود",
                backgroundColor = MatchMonitorColors.WarningAmberBg,
                contentColor = MatchMonitorColors.WarningAmberText
            )
        }

        // Compact single-row scope selector (always visible, never wraps into tall stacked lines)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = uiState.scopeAllMatches,
                onClick = onScopeAllSelected,
                label = { Text("همه (${uiState.matches.size})", maxLines = 1) }
            )
            Box(modifier = Modifier.weight(1f)) {
                val selectedMatchName = uiState.matches
                    .find { it.matchId == uiState.selectedMatchId }
                    ?.let { "${it.homeTeamName} - ${it.awayTeamName}" }
                    ?: "انتخاب مسابقه"
                FilterChip(
                    selected = !uiState.scopeAllMatches,
                    onClick = { matchDropdownExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = selectedMatchName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                DropdownMenu(
                    expanded = matchDropdownExpanded,
                    onDismissRequest = { matchDropdownExpanded = false }
                ) {
                    if (uiState.matches.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("هنوز مسابقه‌ای ثبت نشده است") },
                            onClick = { matchDropdownExpanded = false },
                            enabled = false
                        )
                    } else {
                        uiState.matches.forEach { m ->
                            DropdownMenuItem(
                                text = { Text("${m.homeTeamName} - ${m.awayTeamName}") },
                                onClick = {
                                    matchDropdownExpanded = false
                                    onSelectMatch(m.matchId)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Single-line scrollable Quick Persian Prompt Chips (hidden while typing so keyboard never covers input)
        if (!isImeVisible) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(ChatbotViewModel.QUICK_PROMPTS) { prompt ->
                    AssistChip(
                        onClick = { inputText = prompt },
                        label = {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    )
                }
            }
        }

        if (uiState.isAnalyzing) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val progressText = if (uiState.batchTotal > 0) {
                        "در حال پردازش دسته‌ای: دسته ${uiState.batchCurrent} از ${uiState.batchTotal}..."
                    } else {
                        "در حال آماده‌سازی تحلیل از پایگاه داده..."
                    }
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle)
                    )
                    if (uiState.batchTotal > 0) {
                        LinearProgressIndicator(
                            progress = { (uiState.batchCurrent.toFloat() / uiState.batchTotal.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        // Messages List
        val listState = rememberLazyListState()
        LaunchedEffect(uiState.messages.size) {
            if (uiState.messages.isNotEmpty()) {
                runCatching { listState.animateScrollToItem(uiState.messages.lastIndex) }
            }
        }
        if (uiState.messages.isEmpty()) {
            EmptyStateCard(
                title = "آماده تحلیل فقط‌خواندنی داده‌ها",
                subtitle = "پرسش خود را بنویسید یا یکی از چیپ‌های آماده را انتخاب کنید. تحلیل روی ۱ مسابقه یا ۸۶ تا ۱۰۰ مسابقه به‌صورت دسته‌ای بدون تغییر داده‌های خام انجام می‌شود.",
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(uiState.messages, key = { it.messageId }) { msg ->
                    ChatMessageBubble(msg)
                }
            }
        }

        // Input Row — pinned cleanly directly above keyboard with clear editing space
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("سوال خود را بنویسید یا ویرایش کنید...") },
                modifier = Modifier.weight(1f),
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    val q = inputText
                    inputText = ""
                    onSendQuestion(q)
                },
                enabled = inputText.isNotBlank() && !uiState.isAnalyzing,
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                Text("ارسال")
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(msg: ChatMessageRecord) {
    val isUser = msg.role == ChatRole.USER
    val isError = msg.role == ChatRole.SYSTEM_ERROR
    val bubbleShape = if (isUser) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 4.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    }
    val containerColor = when (msg.role) {
        ChatRole.USER -> MatchMonitorColors.PrimarySolid
        ChatRole.ASSISTANT -> MatchMonitorColors.Surface
        ChatRole.SYSTEM_ERROR -> MatchMonitorColors.WarningRedBg
    }
    val textColor = when (msg.role) {
        ChatRole.USER -> Color.White
        ChatRole.ASSISTANT -> MaterialTheme.colorScheme.onSurface
        ChatRole.SYSTEM_ERROR -> MatchMonitorColors.WarningRedText
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.Start else Arrangement.End
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(if (isUser) 0.86f else 0.96f),
            shape = bubbleShape,
            color = containerColor,
            tonalElevation = if (!isUser && !isError) 2.dp else 0.dp,
            shadowElevation = if (!isUser && !isError) 1.dp else 0.dp,
            border = if (!isUser) {
                BorderStroke(
                    1.dp,
                    if (isError) MatchMonitorColors.WarningRedBorder else MatchMonitorColors.Outline
                )
            } else {
                null
            }
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isUser) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isError) MatchMonitorColors.WarningRedBorder
                                        else MatchMonitorColors.Secondary
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isError) "!" else "ر",
                                    color = if (isError) Color.White else MatchMonitorColors.OnSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            text = when (msg.role) {
                                ChatRole.USER -> "شما"
                                ChatRole.ASSISTANT -> "رادار بازی • دستیار تحلیلی"
                                ChatRole.SYSTEM_ERROR -> "خطا"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (isUser) Color.White.copy(alpha = 0.9f) else MatchMonitorColors.Primary
                        )
                    }
                    if (!msg.providerUsed.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MatchMonitorColors.SecondaryContainer
                        ) {
                            Text(
                                text = "${msg.providerUsed} • ${msg.batchCount} دسته",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle),
                                color = MatchMonitorColors.OnSecondaryContainer
                            )
                        }
                    }
                }

                if (isUser || isError) {
                    Text(
                        text = msg.content,
                        style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle),
                        color = textColor
                    )
                } else {
                    FormattedMarkdownContent(
                        markdown = msg.content,
                        textColor = textColor
                    )
                }
            }
        }
    }
}

@Composable
private fun FormattedMarkdownContent(
    markdown: String,
    textColor: Color
) {
    val lines = remember(markdown) { markdown.replace("\r\n", "\n").split("\n") }
    var expanded by remember(markdown) { mutableStateOf(false) }
    val maxInitialLines = 90
    val visibleLines = if (expanded || lines.size <= maxInitialLines) lines else lines.take(maxInitialLines)

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (rawLine in visibleLines) {
            val trimmed = rawLine.trim()
            when {
                trimmed.isEmpty() -> Spacer(modifier = Modifier.height(2.dp))
                trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MatchMonitorColors.Outline.copy(alpha = 0.6f)
                    )
                }
                trimmed.startsWith("### ") || trimmed.startsWith("## ") || trimmed.startsWith("# ") -> {
                    val headingText = trimmed.replace(Regex("^#{1,3}\\s+"), "")
                    Text(
                        text = parseInlineMarkdown(headingText),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        ).merge(TabularNumberStyle),
                        color = MatchMonitorColors.Primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                trimmed.startsWith("* ") || trimmed.startsWith("- ") || trimmed.startsWith("• ") -> {
                    val itemText = trimmed.drop(2).trim()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MatchMonitorColors.Secondary)
                        )
                        Text(
                            text = parseInlineMarkdown(itemText),
                            style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle),
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                else -> {
                    Text(
                        text = parseInlineMarkdown(trimmed),
                        style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle),
                        color = textColor
                    )
                }
            }
        }
        if (lines.size > maxInitialLines) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(
                    text = if (expanded) {
                        "جمع کردن متن"
                    } else {
                        "نمایش ادامه پاسخ (${lines.size - maxInitialLines} خط دیگر)"
                    }
                )
            }
        }
    }
}

@Composable
private fun parseInlineMarkdown(text: String): AnnotatedString {
    val codeBg = MatchMonitorColors.SurfaceVariant
    val codeFg = MatchMonitorColors.Primary
    return buildAnnotatedString {
        val tokenRegex = Regex("""(\*\*[^*]+\*\*|`[^`]+`)""")
        var lastIndex = 0
        for (match in tokenRegex.findAll(text)) {
            if (match.range.first > lastIndex) {
                append(text.substring(lastIndex, match.range.first))
            }
            val token = match.value
            when {
                token.startsWith("**") && token.endsWith("**") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(token.substring(2, token.length - 2))
                    }
                }
                token.startsWith("`") && token.endsWith("`") -> {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg,
                            color = codeFg
                        )
                    ) {
                        append(" ${token.substring(1, token.length - 1)} ")
                    }
                }
            }
            lastIndex = match.range.last + 1
        }
        if (lastIndex < text.length) {
            append(text.substring(lastIndex))
        }
    }
}
