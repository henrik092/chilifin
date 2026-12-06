package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Media information (file, video, audio, subtitles per version) and the choice of version, audio
// and subtitle track before playback. Same data as Wholphin's ItemDetailsDialog and the
// "Choose ..." dialogs of its context menu (ui/components/Dialogs.kt), drawn for touch.

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.ui.formatBitrate
import com.github.damontecres.wholphin.ui.formatBytes
import com.github.damontecres.wholphin.ui.playback.SimpleMediaStream
import com.github.damontecres.wholphin.util.languageName
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import org.jellyfin.sdk.model.extensions.ticks
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.Locale
import java.util.UUID

/** One "label: value" line of the media information. */
data class HandyInfoZeile(
    @param:StringRes val label: Int,
    val wert: String,
)

/** A block of the media information, e.g. "Audio (2)". [nummer] is set when there are several of a kind. */
data class HandyInfoAbschnitt(
    @param:StringRes val titel: Int,
    val nummer: Int?,
    val zeilen: List<HandyInfoZeile>,
)

/** Media information of one version (media source): general, then video, audio and subtitle streams. */
fun medienInfo(
    quelle: MediaSourceInfo,
    ja: String,
    nein: String,
): List<HandyInfoAbschnitt> {
    val streams = quelle.mediaStreams.orEmpty()
    val allgemein =
        buildList {
            quelle.container?.let { add(HandyInfoZeile(R.string.container, it)) }
            quelle.size?.let { add(HandyInfoZeile(R.string.file_size, formatBytes(it))) }
            quelle.bitrate?.let { add(HandyInfoZeile(R.string.bitrate, formatBitrate(it))) }
            quelle.runTimeTicks?.let { ticks ->
                val minuten = ticks.ticks.inWholeMinutes
                add(HandyInfoZeile(R.string.runtime_sort, "%d:%02d h".format(Locale.ROOT, minuten / 60, minuten % 60)))
            }
        }
    fun nummeriert(
        typ: MediaStreamType,
        @StringRes titel: Int,
        zeilen: (MediaStream) -> List<HandyInfoZeile>,
    ): List<HandyInfoAbschnitt> {
        val liste = streams.filter { it.type == typ }
        return liste.mapIndexed { i, s -> HandyInfoAbschnitt(titel, if (liste.size > 1) i + 1 else null, zeilen(s)) }
    }
    return buildList {
        if (allgemein.isNotEmpty()) add(HandyInfoAbschnitt(R.string.general, null, allgemein))
        addAll(nummeriert(MediaStreamType.VIDEO, R.string.video) { videoZeilen(it) })
        addAll(nummeriert(MediaStreamType.AUDIO, R.string.audio) { audioZeilen(it, ja, nein) })
        addAll(nummeriert(MediaStreamType.SUBTITLE, R.string.subtitle) { untertitelZeilen(it, ja, nein) })
    }
}

private fun videoZeilen(s: MediaStream): List<HandyInfoZeile> =
    buildList {
        s.title?.takeIf { it.isNotBlank() }?.let { add(HandyInfoZeile(R.string.title, it)) }
        s.codec?.let { add(HandyInfoZeile(R.string.codec, it.uppercase())) }
        val w = s.width
        val h = s.height
        if (w != null && h != null) add(HandyInfoZeile(R.string.resolution, "${w}x$h"))
        s.bitRate?.let { add(HandyInfoZeile(R.string.bitrate, formatBitrate(it))) }
        s.averageFrameRate?.let { add(HandyInfoZeile(R.string.framerate, "%.3f".format(Locale.ROOT, it))) }
        s.videoRangeType.takeIf { it != VideoRangeType.UNKNOWN }?.let { add(HandyInfoZeile(R.string.video_range_type, bereichText(it))) }
        s.bitDepth?.let { add(HandyInfoZeile(R.string.bit_depth, "$it bit")) }
        s.profile?.let { add(HandyInfoZeile(R.string.profile, it)) }
    }

private fun bereichText(typ: VideoRangeType): String =
    when (typ) {
        VideoRangeType.SDR -> "SDR"
        VideoRangeType.HDR10 -> "HDR10"
        VideoRangeType.HDR10_PLUS -> "HDR10+"
        VideoRangeType.HLG -> "HLG"
        VideoRangeType.DOVI,
        VideoRangeType.DOVI_WITH_HDR10,
        VideoRangeType.DOVI_WITH_HLG,
        VideoRangeType.DOVI_WITH_SDR,
        -> "Dolby Vision"
        else -> typ.name
    }

private fun audioZeilen(
    s: MediaStream,
    ja: String,
    nein: String,
): List<HandyInfoZeile> =
    buildList {
        s.title?.takeIf { it.isNotBlank() }?.let { add(HandyInfoZeile(R.string.title, it)) }
        s.language?.let { add(HandyInfoZeile(R.string.language, languageName(it))) }
        s.codec?.let { add(HandyInfoZeile(R.string.codec, it.uppercase())) }
        s.channelLayout?.let { add(HandyInfoZeile(R.string.layout, it)) }
        s.channels?.let { add(HandyInfoZeile(R.string.channels, it.toString())) }
        s.bitRate?.let { add(HandyInfoZeile(R.string.bitrate, formatBitrate(it))) }
        s.sampleRate?.let { add(HandyInfoZeile(R.string.sample_rate, "$it Hz")) }
        add(HandyInfoZeile(R.string.default_track, if (s.isDefault) ja else nein))
    }

private fun untertitelZeilen(
    s: MediaStream,
    ja: String,
    nein: String,
): List<HandyInfoZeile> =
    buildList {
        s.title?.takeIf { it.isNotBlank() }?.let { add(HandyInfoZeile(R.string.title, it)) }
        s.language?.let { add(HandyInfoZeile(R.string.language, languageName(it))) }
        s.codec?.let { add(HandyInfoZeile(R.string.codec, it.uppercase())) }
        add(HandyInfoZeile(R.string.default_track, if (s.isDefault) ja else nein))
        add(HandyInfoZeile(R.string.forced_track, if (s.isForced) ja else nein))
        add(HandyInfoZeile(R.string.external_track, if (s.isExternal) ja else nein))
    }

/** One row of a version or track choice. [wert] is the source id (version) or the stream index / TrackIndex constant. */
data class HandyWahlOption(
    val wert: String,
    val gewaehlt: Boolean,
    /** Fixed label (string resource) for "None" / "Only forced"; otherwise the stream is labelled. */
    @param:StringRes val festerText: Int? = null,
    val stream: MediaStream? = null,
    val quelle: MediaSourceInfo? = null,
)

/** Versions to choose from (media sources with an id); the chosen one is marked. */
fun versionOptionen(
    quellen: List<MediaSourceInfo>,
    gewaehltId: UUID?,
): List<HandyWahlOption> =
    quellen
        .filter { !it.id.isNullOrBlank() }
        .map { q ->
            val id = q.id!!
            HandyWahlOption(wert = id, gewaehlt = gewaehltId != null && id.toUUIDOrNull() == gewaehltId, quelle = q)
        }

/**
 * Audio or subtitle tracks of [quelle] to choose from. Subtitles start with "None" and "Only forced"
 * (as Wholphin's chooseStream); [aktuell] is the index of the stream in use, null = none.
 */
fun spurOptionen(
    quelle: MediaSourceInfo?,
    typ: MediaStreamType,
    aktuell: Int?,
): List<HandyWahlOption> {
    val streams = quelle?.mediaStreams.orEmpty().filter { it.type == typ }
    return buildList {
        if (typ == MediaStreamType.SUBTITLE) {
            add(HandyWahlOption(TrackIndex.DISABLED.toString(), aktuell == null, festerText = R.string.none))
            add(HandyWahlOption(TrackIndex.ONLY_FORCED.toString(), aktuell == TrackIndex.ONLY_FORCED, festerText = R.string.only_forced_subtitles))
        }
        streams.forEach { add(HandyWahlOption(it.index.toString(), it.index == aktuell, stream = it)) }
    }
}

/** Number of audio and subtitle tracks of the version in use (for which choices make sense). */
fun spurAnzahl(
    quelle: MediaSourceInfo?,
    typ: MediaStreamType,
): Int = quelle?.mediaStreams.orEmpty().count { it.type == typ }

/** Short text of the current choice for a button, e.g. "English · AC3 5.1". */
@Composable
fun gewaehltText(
    gewaehlt: ChosenStreams?,
    typ: MediaStreamType,
): String? {
    val resources = LocalResources.current
    val stream =
        when (typ) {
            MediaStreamType.AUDIO -> gewaehlt?.audioStream?.stream
            MediaStreamType.SUBTITLE -> gewaehlt?.subtitleStream?.stream
            else -> null
        }
    if (typ == MediaStreamType.SUBTITLE && gewaehlt != null && stream == null) return stringResource(R.string.none)
    return remember(stream) { stream?.let { SimpleMediaStream.from(resources, it, true).displayTitle } }
}

/** List of choices (version, audio or subtitle) for a bottom sheet; tapping one calls [onWahl] with its value. */
@Composable
fun HandyWahlListe(
    titel: String,
    optionen: List<HandyWahlOption>,
    onWahl: (String) -> Unit,
) {
    val resources = LocalResources.current
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(
            titel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        optionen.forEach { option ->
            val (zeile1, zeile2) =
                remember(option) {
                    when {
                        option.quelle != null -> {
                            val q = option.quelle
                            val video = q.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }
                            (q.name ?: q.path ?: q.id ?: "") to
                                listOfNotNull(video?.displayTitle, q.bitrate?.let(::formatBitrate)).joinToString(" · ")
                        }

                        option.stream != null -> {
                            val s = SimpleMediaStream.from(resources, option.stream, true)
                            (s.streamTitle ?: s.displayTitle) to (if (s.streamTitle != null) s.displayTitle else null)
                        }

                        else -> {
                            "" to null
                        }
                    }
                }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { onWahl(option.wert) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(option.festerText?.let { stringResource(it) } ?: zeile1, style = MaterialTheme.typography.bodyLarge)
                    zeile2?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (option.gewaehlt) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 12.dp).size(22.dp),
                    )
                }
            }
        }
    }
}

/** The media information of all versions as rows of a lazy list (inside a bottom sheet). */
fun LazyListScope.medienInfoZeilen(
    quellen: List<MediaSourceInfo>,
    ja: String,
    nein: String,
) {
    quellen.forEachIndexed { i, quelle ->
        if (quellen.size > 1) {
            item(key = "quelle-$i") {
                Text(
                    quelle.name ?: quelle.id ?: "",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
        val abschnitte = medienInfo(quelle, ja, nein)
        abschnitte.forEachIndexed { j, abschnitt ->
            item(key = "abschnitt-$i-$j") { InfoAbschnitt(abschnitt) }
        }
        if (i != quellen.lastIndex) {
            item(key = "trenner-$i") { HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
        }
    }
}

@Composable
private fun InfoAbschnitt(abschnitt: HandyInfoAbschnitt) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val titel = stringResource(abschnitt.titel)
        Text(
            if (abschnitt.nummer != null) "$titel (${abschnitt.nummer})" else titel,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        abschnitt.zeilen.forEach { zeile ->
            Row {
                Text(
                    stringResource(zeile.label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(120.dp),
                )
                Text(zeile.wert, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Media information as a plain column (for a sheet that scrolls as a whole). */
@Composable
fun MedienInfoSpalte(abschnitte: List<HandyInfoAbschnitt>) {
    Column(Modifier.fillMaxWidth()) {
        abschnitte.forEach { InfoAbschnitt(it) }
    }
}
