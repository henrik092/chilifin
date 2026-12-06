package app.chillfin.shared

// Hand-written sample answers in the shape of Jellyfin 10.10+/12 responses. Neutral titles only
// ("Apollo 11" is public domain, the show is made up), ids are random.

object Ids {
    const val USER = "11111111-1111-1111-1111-111111111111"
    const val MOVIES = "22222222-2222-2222-2222-222222222201"
    const val SHOWS = "22222222-2222-2222-2222-222222222202"
    const val MUSIC = "22222222-2222-2222-2222-222222222203"
    const val MOVIE = "33333333-3333-3333-3333-333333333301"
    const val SERIES = "44444444-4444-4444-4444-444444444400"
    const val SPECIALS = "44444444-4444-4444-4444-444444444490"
    const val SEASON1 = "44444444-4444-4444-4444-444444444401"
    const val SEASON2 = "44444444-4444-4444-4444-444444444402"
    const val EP1 = "55555555-5555-5555-5555-555555555501"
    const val EP2 = "55555555-5555-5555-5555-555555555502"
    const val EP3 = "55555555-5555-5555-5555-555555555503"
}

object Fixtures {
    fun userData(itemId: String, positionTicks: Long = 0, played: Boolean = false, percent: Double? = null) = """
        {"PlaybackPositionTicks":$positionTicks,"PlayCount":${if (played) 1 else 0},"IsFavorite":false,
         "Played":$played,"Key":"$itemId","ItemId":"$itemId"${percent?.let { ",\"PlayedPercentage\":$it" } ?: ""}}
    """.trimIndent()

    val movie = """
        {"Name":"Apollo 11","Id":"${Ids.MOVIE}","Type":"Movie","ProductionYear":2019,"RunTimeTicks":56400000000,
         "Overview":"The mission in original footage.","Genres":["Documentary","History"],"OfficialRating":"G",
         "CommunityRating":8.1,"ImageTags":{"Primary":"p1","Thumb":"t1"},"BackdropImageTags":["b1"],
         "UserData":${userData(Ids.MOVIE, positionTicks = 12_000_000_000, percent = 21.3)},"MediaType":"Video"}
    """.trimIndent()

    fun episode(id: String, index: Int, season: Int = 1, seasonId: String = Ids.SEASON1) = """
        {"Name":"Episode $index","Id":"$id","Type":"Episode","IndexNumber":$index,"ParentIndexNumber":$season,
         "SeriesId":"${Ids.SERIES}","SeriesName":"Test Show","SeasonId":"$seasonId","SeasonName":"Season $season",
         "RunTimeTicks":14400000000,"ImageTags":{"Primary":"ep$index"},"SeriesPrimaryImageTag":"sp",
         "ParentBackdropItemId":"${Ids.SERIES}","ParentBackdropImageTags":["sb"],
         "UserData":${userData(id)},"MediaType":"Video"}
    """.trimIndent()

    fun season(id: String, index: Int) = """
        {"Name":"${if (index == 0) "Specials" else "Season $index"}","Id":"$id","Type":"Season","IndexNumber":$index,
         "SeriesId":"${Ids.SERIES}","SeriesName":"Test Show","ImageTags":{"Primary":"s$index"}}
    """.trimIndent()

    fun result(vararg items: String, total: Int = items.size, start: Int = 0) =
        """{"Items":[${items.joinToString(",")}],"TotalRecordCount":$total,"StartIndex":$start}"""

    val views = result(
        """{"Name":"Movies","Id":"${Ids.MOVIES}","Type":"CollectionFolder","CollectionType":"movies","ImageTags":{"Primary":"lm"}}""",
        """{"Name":"Shows","Id":"${Ids.SHOWS}","Type":"CollectionFolder","CollectionType":"tvshows"}""",
        """{"Name":"Music","Id":"${Ids.MUSIC}","Type":"CollectionFolder","CollectionType":"music"}""",
    )

    private fun stream(type: String, index: Int, extra: String) = """
        {"Type":"$type","Index":$index,"IsInterlaced":false,"IsDefault":false,"IsForced":false,"IsHearingImpaired":false,
         "IsExternal":false,"IsTextSubtitleStream":false,"SupportsExternalStream":false,$extra}
    """.trimIndent()

    private fun source(directPlay: Boolean, transcodingUrl: String?) = """
        {"Protocol":"File","Id":"src1","Type":"Default","Container":"mkv","IsRemote":false,"ReadAtNativeFramerate":false,
         "IgnoreDts":false,"IgnoreIndex":false,"GenPtsInput":false,"SupportsTranscoding":true,
         "SupportsDirectStream":$directPlay,"SupportsDirectPlay":$directPlay,"IsInfiniteStream":false,
         "RequiresOpening":false,"RequiresClosing":false,"RequiresLooping":false,"SupportsProbing":true,
         "TranscodingSubProtocol":"${if (transcodingUrl != null) "hls" else "http"}","HasSegments":false,
         "RunTimeTicks":56400000000,"ETag":"etag1","DefaultAudioStreamIndex":2,"DefaultSubtitleStreamIndex":-1,
         ${transcodingUrl?.let { "\"TranscodingUrl\":\"$it\"," } ?: ""}
         "MediaStreams":[
           ${stream("Video", 0, "\"Codec\":\"h264\"")},
           ${stream("Audio", 1, "\"Codec\":\"dts\",\"Language\":\"eng\",\"Title\":\"Director's commentary\",\"DisplayTitle\":\"English - DTS-HD MA 5.1\"")},
           ${stream("Audio", 2, "\"Codec\":\"ac3\",\"Language\":\"ger\",\"DisplayTitle\":\"Deutsch - Dolby Digital 5.1\"")},
           ${stream("Subtitle", 3, "\"Codec\":\"subrip\",\"Language\":\"eng\",\"DisplayTitle\":\"English - SUBRIP\"")},
           ${stream("Subtitle", 4, "\"Codec\":\"PGSSUB\",\"Language\":\"ger\",\"DisplayTitle\":\"Deutsch - PGSSUB\"")},
           {"Type":"Subtitle","Index":5,"Codec":"srt","Language":"fre","DisplayTitle":"Français - SRT - External",
            "IsInterlaced":false,"IsDefault":false,"IsForced":false,"IsHearingImpaired":false,"IsExternal":true,
            "IsTextSubtitleStream":true,"SupportsExternalStream":true,"DeliveryMethod":"External",
            "DeliveryUrl":"/Videos/${Ids.MOVIE}/src1/Subtitles/5/0/Stream.srt"}
         ]}
    """.trimIndent()

    val playbackInfoDirect = """{"MediaSources":[${source(true, null)}],"PlaySessionId":"session-1"}"""

    val playbackInfoTranscode =
        """{"MediaSources":[${source(false, "/videos/${Ids.MOVIE}/master.m3u8?MediaSourceId=src1&VideoCodec=h264")}],"PlaySessionId":"session-2"}"""

    val playbackInfoError = """{"MediaSources":[],"ErrorCode":"NotAllowed"}"""

    val segments = """
        {"Items":[{"Id":"66666666-6666-6666-6666-666666666601","ItemId":"${Ids.EP1}","Type":"Intro","StartTicks":300000000,"EndTicks":1200000000}],
         "TotalRecordCount":1,"StartIndex":0}
    """.trimIndent()

    val authResult = """
        {"User":{"Name":"tester","Id":"${Ids.USER}","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false},
         "AccessToken":"secret-token-123","ServerId":"server-1"}
    """.trimIndent()

    fun quickConnect(authenticated: Boolean) = """
        {"Authenticated":$authenticated,"Secret":"qc-secret","Code":"123456","DeviceId":"device-1","DeviceName":"test",
         "AppName":"chillfin","AppVersion":"test","DateAdded":"2026-12-06T10:00:00Z"}
    """.trimIndent()
}
