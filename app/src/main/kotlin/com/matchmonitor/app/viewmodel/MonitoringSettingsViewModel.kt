package com.matchmonitor.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.core.extraction.simulation.SimulationEngine
import com.matchmonitor.core.extraction.simulation.SimulationRunSummary
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.MonitoringStatusSnapshot
import com.matchmonitor.core.model.ParserRuleConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class MonitoringSettingsUiState(
    val config: MonitoringConfig = MonitoringConfig(),
    val status: MonitoringStatusSnapshot = MonitoringStatusSnapshot(),
    val parserRulesJson: String = "",
    val isSimulating: Boolean = false,
    val simProgressCurrent: Int = 0,
    val simProgressTotal: Int = 0,
    val lastSimulationSummary: SimulationRunSummary? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class MonitoringSettingsViewModel @Inject constructor(
    private val configRepository: MonitoringConfigRepository,
    private val stateController: MonitoringStateController,
    private val simulationEngine: SimulationEngine
) : ViewModel() {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private data class SimAndFeedbackState(
        val isSimulating: Boolean = false,
        val simProgressCurrent: Int = 0,
        val simProgressTotal: Int = 0,
        val lastSimulationSummary: SimulationRunSummary? = null,
        val feedbackMessage: String? = null,
        val errorMessage: String? = null
    )

    private val localStateFlow = MutableStateFlow(SimAndFeedbackState())

    val uiState: StateFlow<MonitoringSettingsUiState> = combine(
        configRepository.observeConfig(),
        stateController.observeStatus(),
        localStateFlow
    ) { config, status, local ->
        MonitoringSettingsUiState(
            config = config,
            status = status,
            parserRulesJson = prettyJson.encodeToString(config.parserRules),
            isSimulating = local.isSimulating,
            simProgressCurrent = local.simProgressCurrent,
            simProgressTotal = local.simProgressTotal,
            lastSimulationSummary = local.lastSimulationSummary,
            feedbackMessage = local.feedbackMessage,
            errorMessage = local.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MonitoringSettingsUiState(
            parserRulesJson = prettyJson.encodeToString(ParserRuleConfig.default())
        )
    )

    fun addTargetPackage(packageName: String) {
        val clean = packageName.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val current = configRepository.getConfig()
            configRepository.updateConfig(
                current.copy(targetPackages = current.targetPackages + clean)
            )
            localStateFlow.value = localStateFlow.value.copy(
                feedbackMessage = "بسته هدف «$clean» به لیست مجاز اضافه شد.",
                errorMessage = null
            )
        }
    }

    fun removeTargetPackage(packageName: String) {
        viewModelScope.launch {
            val current = configRepository.getConfig()
            configRepository.updateConfig(
                current.copy(targetPackages = current.targetPackages - packageName)
            )
            localStateFlow.value = localStateFlow.value.copy(
                feedbackMessage = "بسته «$packageName» حذف شد.",
                errorMessage = null
            )
        }
    }

    fun toggleBrowserPackage(packageName: String) {
        val clean = packageName.trim()
        if (clean.isBlank()) return
        val label = MonitoringConfig.SUPPORTED_BROWSER_PRESETS
            .firstOrNull { it.packageName == clean }
            ?.displayLabelFa ?: clean
        viewModelScope.launch {
            val current = configRepository.getConfig()
            val willEnable = clean !in current.targetPackages
            val updatedPackages = if (willEnable) {
                current.targetPackages + clean
            } else {
                current.targetPackages - clean
            }
            configRepository.updateConfig(current.copy(targetPackages = updatedPackages))
            localStateFlow.value = localStateFlow.value.copy(
                feedbackMessage = if (willEnable) {
                    "پایش مرورگر «$label» فعال شد (فقط در دامنه‌های مجاز)."
                } else {
                    "پایش مرورگر «$label» غیرفعال شد."
                },
                errorMessage = null
            )
        }
    }

    fun updateAllowedBrowserDomainsCsv(csv: String) {
        val domains = csv.split(',', '،', '\n', ';')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        viewModelScope.launch {
            val current = configRepository.getConfig()
            configRepository.updateConfig(current.copy(allowedBrowserDomains = domains))
            localStateFlow.value = localStateFlow.value.copy(
                feedbackMessage = if (domains.isEmpty()) {
                    "فیلتر دامنه مرورگر خالی شد (تمامی صفحات مرورگرهای مجاز بررسی می‌شوند)."
                } else {
                    "دامنه‌های مجاز مرورگر ذخیره شدند (${domains.size} مورد)."
                },
                errorMessage = null
            )
        }
    }

    fun resetAllowedBrowserDomainsToDefault() {
        viewModelScope.launch {
            val current = configRepository.getConfig()
            configRepository.updateConfig(
                current.copy(allowedBrowserDomains = MonitoringConfig.DEFAULT_BROWSER_DOMAINS)
            )
            localStateFlow.value = localStateFlow.value.copy(
                feedbackMessage = "دامنه‌های مجاز مرورگر به حالت پیش‌فرض (1xBet و زیرمجموعه‌ها) بازنشانی شدند.",
                errorMessage = null
            )
        }
    }

    fun setOcrFallbackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val current = configRepository.getConfig()
            configRepository.updateConfig(current.copy(ocrFallbackEnabled = enabled))
        }
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        viewModelScope.launch {
            val current = configRepository.getConfig()
            configRepository.updateConfig(current.copy(autoStartOnBoot = enabled))
        }
    }

    fun updateDebounceMs(debounceMs: Long) {
        viewModelScope.launch {
            val current = configRepository.getConfig()
            configRepository.updateConfig(current.copy(debounceMs = debounceMs.coerceIn(50L, 5000L)))
            localStateFlow.value = localStateFlow.value.copy(
                feedbackMessage = "زمان تاخیر استخراج (Debounce) به‌روزرسانی شد.",
                errorMessage = null
            )
        }
    }

    fun updateParserRulesJson(rawJson: String) {
        viewModelScope.launch {
            val parsed = runCatching {
                prettyJson.decodeFromString(ParserRuleConfig.serializer(), rawJson)
            }
            parsed.onSuccess { rules ->
                val current = configRepository.getConfig()
                configRepository.updateConfig(current.copy(parserRules = rules))
                localStateFlow.value = localStateFlow.value.copy(
                    feedbackMessage = "قوانین استخراج (Parser Rules) ذخیره شدند.",
                    errorMessage = null
                )
            }.onFailure { err ->
                localStateFlow.value = localStateFlow.value.copy(
                    errorMessage = "خطا در فرمت JSON قوانین: ${err.message ?: "نامعتبر"}"
                )
            }
        }
    }

    fun updateOddsKeywordsCsv(csv: String) {
        val keywords = csv.split(',', '،').map { it.trim() }.filter { it.isNotEmpty() }
        if (keywords.isEmpty()) return
        viewModelScope.launch {
            val current = configRepository.getConfig()
            val updatedRules = current.parserRules.copy(oddsMarketKeywords = keywords)
            configRepository.updateConfig(current.copy(parserRules = updatedRules))
            localStateFlow.value = localStateFlow.value.copy(
                feedbackMessage = "کلیدواژه‌های بازار ضرایب ذخیره شدند.",
                errorMessage = null
            )
        }
    }

    fun resetParserRulesToDefault() {
        viewModelScope.launch {
            val current = configRepository.getConfig()
            configRepository.updateConfig(current.copy(parserRules = ParserRuleConfig.default()))
            localStateFlow.value = localStateFlow.value.copy(
                feedbackMessage = "قوانین استخراج به حالت پیش‌فرض بازنشانی شدند.",
                errorMessage = null
            )
        }
    }

    fun runTwoMatchScenario() {
        if (localStateFlow.value.isSimulating) return
        viewModelScope.launch {
            localStateFlow.value = localStateFlow.value.copy(
                isSimulating = true,
                simProgressCurrent = 0,
                simProgressTotal = 0,
                errorMessage = null,
                feedbackMessage = null
            )
            val result = runCatching {
                simulationEngine.runSequentialSwitchScenario { processed, total ->
                    localStateFlow.value = localStateFlow.value.copy(
                        simProgressCurrent = processed,
                        simProgressTotal = total
                    )
                }
            }
            result.onSuccess { summary ->
                localStateFlow.value = localStateFlow.value.copy(
                    isSimulating = false,
                    lastSimulationSummary = summary,
                    feedbackMessage = "سناریوی ۲ مسابقه + بازگشت با موفقیت اجرا شد (${summary.distinctMatchIds.size} مسابقه، ${summary.totalScoringEventsRecorded} رویداد امتیاز، ${summary.totalOddsChangesRecorded} تغییر ضریب)."
                )
            }.onFailure { err ->
                localStateFlow.value = localStateFlow.value.copy(
                    isSimulating = false,
                    errorMessage = "خطا در اجرای شبیه‌ساز: ${err.message ?: "نامشخص"}"
                )
            }
        }
    }

    fun runBulk92MatchScenario(matchCount: Int = 92) {
        if (localStateFlow.value.isSimulating) return
        viewModelScope.launch {
            localStateFlow.value = localStateFlow.value.copy(
                isSimulating = true,
                simProgressCurrent = 0,
                simProgressTotal = 0,
                errorMessage = null,
                feedbackMessage = null
            )
            val result = runCatching {
                simulationEngine.runBulkSequentialScenario(matchCount = matchCount) { processed, total ->
                    localStateFlow.value = localStateFlow.value.copy(
                        simProgressCurrent = processed,
                        simProgressTotal = total
                    )
                }
            }
            result.onSuccess { summary ->
                localStateFlow.value = localStateFlow.value.copy(
                    isSimulating = false,
                    lastSimulationSummary = summary,
                    feedbackMessage = "شبیه‌سازی $matchCount مسابقه آزمایشی کامل شد (${summary.framesProcessed} فریم، ${summary.totalScoringEventsRecorded} رویداد امتیاز، ${summary.totalOddsChangesRecorded} تغییر ضریب)."
                )
            }.onFailure { err ->
                localStateFlow.value = localStateFlow.value.copy(
                    isSimulating = false,
                    errorMessage = "خطا در تولید مسابقات آزمایشی: ${err.message ?: "نامشخص"}"
                )
            }
        }
    }

    fun clearMessages() {
        localStateFlow.value = localStateFlow.value.copy(feedbackMessage = null, errorMessage = null)
    }
}
