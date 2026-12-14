package com.github.damontecres.wholphin.ui.handy

// ChiliFin phone. Home and the series header receive slim items without stream lists.
import app.chilifin.player.MediaVersions
import com.github.damontecres.wholphin.data.ItemPlaybackDao
import com.github.damontecres.wholphin.data.JellyfinServerDao
import com.github.damontecres.wholphin.data.SeriesTrackChoiceDao
import com.github.damontecres.wholphin.data.model.ActivationFlag
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.SeriesTrackChoice
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.TrackFlag
import com.github.damontecres.wholphin.data.model.TrackIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/** A play request from outside Downloads can use the local copy only for a matching choice. */
data class SavedStart(
    val sourceId: String? = null,
    val tracks: OfflineStartTracks? = null,
    val missing: Boolean = false,
)

/** Only read Room for the owner of the actual file. This also works without a network session. */
class SavedStartReader
    @Inject
    constructor(
        private val users: JellyfinServerDao,
        private val items: ItemPlaybackDao,
        private val series: SeriesTrackChoiceDao,
    ) {
        suspend fun read(file: HandyDownload): SavedStart =
            try {
                withContext(Dispatchers.IO) {
                    val user = users.getUser(file.serverId, file.userId) ?: return@withContext SavedStart()
                    val item = items.getItem(user, file.itemId)
                    suspend fun choices(type: SeriesTrackChoiceType): List<SeriesTrackChoice> =
                        when {
                            file.serienId != null && file.staffelId != null ->
                                series.get(user.rowId, file.staffelId, file.serienId, type)
                            file.serienId != null -> series.getBySeriesId(user.rowId, file.serienId, type)
                            file.staffelId != null -> series.getBySeasonId(user.rowId, file.staffelId, type)
                            else -> emptyList()
                        }

                    file.savedStart(item, choices(SeriesTrackChoiceType.AUDIO), choices(SeriesTrackChoiceType.SUBTITLE))
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "ChiliFin: saved track choice unavailable for %s", file.itemId)
                SavedStart()
            }
    }

/**
 * Explicit item indices apply only within a version. Season and series choices follow
 * a language and title across episodes, even if they have different stream numbers.
 */
internal fun HandyDownload.savedStart(
    item: ItemPlayback?,
    audioChoices: List<SeriesTrackChoice>,
    subtitleChoices: List<SeriesTrackChoice>,
): SavedStart {
    val source = item?.sourceId?.toString()
    if (source != null && !mediaSourceId.isNullOrBlank() && !MediaVersions.same(source, mediaSourceId)) {
        return SavedStart(sourceId = source, missing = true)
    }
    val audio = item?.audioIndex?.takeIf { it >= 0 }
    val subtitle = item?.subtitleIndex?.takeIf { it != TrackIndex.UNSPECIFIED }
    val info = spurInfo
    val selectedAudio = audio?.let { n -> info?.ton?.firstOrNull { it.index == n } }
    val selectedText = subtitle?.let { n -> info?.untertitel?.firstOrNull { it.index == n } }
    val missing = info != null && ((audio != null && selectedAudio == null) ||
        (subtitle != null && subtitle >= 0 && selectedText == null))
    val seriesText = subtitleChoices.firstOrNull()?.takeIf { subtitle == null }
    val start = OfflineStartTracks(
        audio = selectedAudio ?: audioChoices.firstNotNullOfOrNull { choice ->
            OfflineSpurWahl.follow(info?.ton.orEmpty(), choice.language, choice.title, null)
        },
        subtitle = selectedText ?: if (seriesText?.activation == ActivationFlag.ACTIVATED) {
            OfflineSpurWahl.follow(
                info?.untertitel.orEmpty(), seriesText.language, seriesText.title,
                TrackFlag.FORCED.within(seriesText.trackFlags),
            )
        } else null,
        subtitlesOff = subtitle == TrackIndex.DISABLED || seriesText?.activation == ActivationFlag.DISABLED,
        forcedOnly = subtitle == TrackIndex.ONLY_FORCED || seriesText?.activation == ActivationFlag.ONLY_FORCED,
    )
    return SavedStart(source, start.takeUnless { it == OfflineStartTracks() }, missing)
}
