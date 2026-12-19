package com.matchmonitor.core.extraction.simulation

import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringConfigRepository
import kotlinx.coroutines.flow.firstOrNull
import javax.inject.Inject
import javax.inject.Singleton

data class SimulationRunSummary(
    val scenarioName: String,
    val framesProcessed: Int,
    val distinctMatchIds: List<String>,
    val totalScoringEventsRecorded: Int,
    val totalOddsChangesRecorded: Int
)

@Singleton
class SimulationEngine @Inject constructor(
    private val tracker: SequentialMatchTracker,
    private val matchRepository: MatchRepository,
    private val configRepository: MonitoringConfigRepository,
    private val clockProvider: ClockProvider
) {
    suspend fun runSequentialSwitchScenario(
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): SimulationRunSummary {
        val baseTime = clockProvider.now()
        val config = runCatching { configRepository.getConfig() }.getOrDefault(MonitoringConfig())
        val frames = SimulationFixtures.buildSequentialSwitchScenarioFrames(
            packageName = config.targetPackages.firstOrNull() ?: SimulationFixtures.DEFAULT_SIM_PACKAGE,
            baseWallMs = baseTime.wallMs,
            baseMonoNs = baseTime.monoNs
        )
        return executeFrames("SequentialSwitchAndReturn", frames, config, onProgress)
    }

    suspend fun runBulkSequentialScenario(
        matchCount: Int = 92,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): SimulationRunSummary {
        val baseTime = clockProvider.now()
        val config = runCatching { configRepository.getConfig() }.getOrDefault(MonitoringConfig())
        val frames = SimulationFixtures.buildBulkSequentialScenarioFrames(
            matchCount = matchCount,
            packageName = config.targetPackages.firstOrNull() ?: SimulationFixtures.DEFAULT_SIM_PACKAGE,
            baseWallMs = baseTime.wallMs,
            baseMonoNs = baseTime.monoNs
        )
        return executeFrames("BulkSequential_$matchCount", frames, config, onProgress)
    }

    private suspend fun executeFrames(
        scenarioName: String,
        frames: List<SimulatedScreenFrame>,
        config: MonitoringConfig,
        onProgress: (processed: Int, total: Int) -> Unit
    ): SimulationRunSummary {
        val activeSession = matchRepository.observeActiveSession().firstOrNull()
        if (activeSession == null) {
            matchRepository.startSession(config.targetPackages)
        }

        val matchIds = linkedSetOf<String>()
        var scoringCount = 0
        var oddsCount = 0

        frames.forEachIndexed { index, frame ->
            val result = tracker.processSnapshot(frame.snapshot, config)
            result.matchRecord?.matchId?.let { matchIds.add(it) }
            scoringCount += result.recordedScoringEvents
            oddsCount += result.recordedOddsChanges
            onProgress(index + 1, frames.size)
        }

        return SimulationRunSummary(
            scenarioName = scenarioName,
            framesProcessed = frames.size,
            distinctMatchIds = matchIds.toList(),
            totalScoringEventsRecorded = scoringCount,
            totalOddsChangesRecorded = oddsCount
        )
    }
}
