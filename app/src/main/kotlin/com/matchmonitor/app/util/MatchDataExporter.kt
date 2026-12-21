package com.matchmonitor.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.ScoringEventRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class ExportedMatchBundle(
    val match: MatchRecord,
    val quarters: List<MatchQuarterSummary>,
    val scoringEvents: List<ScoringEventRecord>,
    val oddsHistory: List<OddsHistoryRecord>
)

@Serializable
data class RadarBaziExportPayload(
    val app: String = "RadarBazi",
    val schemaVersion: Int = 1,
    val exportedAtIso: String,
    val matchCount: Int,
    val totalScoringEvents: Int,
    val totalOddsRecords: Int,
    val matches: List<ExportedMatchBundle>
)

object MatchDataExporter {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    suspend fun buildExportJson(
        repository: MatchRepository,
        matchId: String? = null
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val targetMatches = if (matchId.isNullOrBlank()) {
            repository.getAllMatches().sortedByDescending { it.lastObservedWallMs }
        } else {
            listOfNotNull(repository.getMatchById(matchId))
        }

        val bundles = targetMatches.map { match ->
            val quarters = repository.getQuarterSummaries(match.matchId)
                .sortedBy { it.quarter.ordinal }
            val events = repository.getScoringEvents(match.matchId)
            val odds = repository.getOddsHistory(match.matchId)
            ExportedMatchBundle(
                match = match,
                quarters = quarters,
                scoringEvents = events,
                oddsHistory = odds
            )
        }

        val now = Date()
        val isoStamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(now)
        val fileStamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(now)

        val payload = RadarBaziExportPayload(
            exportedAtIso = isoStamp,
            matchCount = bundles.size,
            totalScoringEvents = bundles.sumOf { it.scoringEvents.size },
            totalOddsRecords = bundles.sumOf { it.oddsHistory.size },
            matches = bundles
        )

        val fileName = if (matchId.isNullOrBlank() || targetMatches.size != 1) {
            "RadarBazi_All_Matches_$fileStamp.json"
        } else {
            val m = targetMatches.first()
            val safeTeams = "${m.homeTeamName}_vs_${m.awayTeamName}"
                .replace(Regex("""[^A-Za-z0-9\u0600-\u06FF]+"""), "_")
                .trim('_')
                .take(40)
                .ifBlank { m.matchId.take(12) }
            "RadarBazi_${safeTeams}_$fileStamp.json"
        }

        fileName to prettyJson.encodeToString(payload)
    }

    suspend fun shareJsonFile(
        context: Context,
        fileName: String,
        jsonContent: String,
        chooserTitle: String = "اشتراک‌گذاری داده‌های رادار بازی"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(exportDir, fileName)
            file.writeText(jsonContent, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    suspend fun writeJsonToUri(
        context: Context,
        uri: Uri,
        jsonContent: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openOutputStream(uri)
                ?: error("امکان باز کردن مسیر ذخیره‌سازی وجود ندارد.")
            stream.use { out ->
                out.write(jsonContent.toByteArray(Charsets.UTF_8))
                out.flush()
            }
        }
    }
}
