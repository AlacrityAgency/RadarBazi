package com.matchmonitor.core.data.local

import androidx.room.TypeConverter
import com.matchmonitor.core.data.util.DataSerialization
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.LabeledPair
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.SessionStatus
import com.matchmonitor.core.model.TeamSide
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

class MatchMonitorTypeConverters {
    private val json = DataSerialization.json
    private val stringListSerializer = ListSerializer(String.serializer())
    private val stringMapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val labeledPairListSerializer = ListSerializer(LabeledPair.serializer())

    @TypeConverter
    fun fromStringList(value: List<String>): String =
        json.encodeToString(stringListSerializer, value)

    @TypeConverter
    fun toStringList(value: String): List<String> =
        if (value.isBlank()) emptyList() else json.decodeFromString(stringListSerializer, value)

    @TypeConverter
    fun fromStringMap(value: Map<String, String>): String =
        json.encodeToString(stringMapSerializer, value)

    @TypeConverter
    fun toStringMap(value: String): Map<String, String> =
        if (value.isBlank()) emptyMap() else json.decodeFromString(stringMapSerializer, value)

    @TypeConverter
    fun fromLabeledPairList(value: List<LabeledPair>): String =
        json.encodeToString(labeledPairListSerializer, value)

    @TypeConverter
    fun toLabeledPairList(value: String): List<LabeledPair> =
        if (value.isBlank()) emptyList() else json.decodeFromString(labeledPairListSerializer, value)

    @TypeConverter
    fun fromMatchStatus(value: MatchStatus): String = value.name

    @TypeConverter
    fun toMatchStatus(value: String): MatchStatus =
        enumValueOfOrDefault(value, MatchStatus.UNKNOWN)

    @TypeConverter
    fun fromQuarterSegment(value: QuarterSegment): String = value.name

    @TypeConverter
    fun toQuarterSegment(value: String): QuarterSegment =
        enumValueOfOrDefault(value, QuarterSegment.UNKNOWN)

    @TypeConverter
    fun fromTeamSide(value: TeamSide): String = value.name

    @TypeConverter
    fun toTeamSide(value: String): TeamSide =
        enumValueOfOrDefault(value, TeamSide.UNKNOWN)

    @TypeConverter
    fun fromObservationSource(value: ObservationSource): String = value.name

    @TypeConverter
    fun toObservationSource(value: String): ObservationSource =
        enumValueOfOrDefault(value, ObservationSource.ACCESSIBILITY)

    @TypeConverter
    fun fromRetentionMode(value: RetentionMode): String = value.name

    @TypeConverter
    fun toRetentionMode(value: String): RetentionMode =
        enumValueOfOrDefault(value, RetentionMode.ARCHIVE)

    @TypeConverter
    fun fromSessionStatus(value: SessionStatus): String = value.name

    @TypeConverter
    fun toSessionStatus(value: String): SessionStatus =
        enumValueOfOrDefault(value, SessionStatus.STOPPED)

    @TypeConverter
    fun fromChatRole(value: ChatRole): String = value.name

    @TypeConverter
    fun toChatRole(value: String): ChatRole =
        enumValueOfOrDefault(value, ChatRole.USER)

    @TypeConverter
    fun fromAiProviderType(value: AiProviderType): String = value.name

    @TypeConverter
    fun toAiProviderType(value: String): AiProviderType =
        enumValueOfOrDefault(value, AiProviderType.CUSTOM)

    private inline fun <reified T : Enum<T>> enumValueOfOrDefault(name: String, default: T): T =
        runCatching { enumValueOf<T>(name) }.getOrDefault(default)
}
