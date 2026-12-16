package com.resic.music.data.remote

import com.google.gson.annotations.SerializedName

data class JamendoHeadersDto(
    val status: String? = null,
    val code: Int? = null,
    @SerializedName("error_message") val errorMessage: String? = null,
    @SerializedName("results_count") val resultsCount: Int? = null
)

data class JamendoMusicInfoDto(
    @SerializedName("vocalinstrumental") val vocalInstrumental: String? = null,
    val tags: Map<String, List<String>>? = null
)

data class JamendoTrackDto(
    val id: String? = null,
    val name: String? = null,
    val duration: Int? = null,
    @SerializedName("artist_id") val artistId: String? = null,
    @SerializedName("artist_name") val artistName: String? = null,
    @SerializedName("album_name") val albumName: String? = null,
    @SerializedName("album_id") val albumId: String? = null,
    val image: String? = null,
    @SerializedName("album_image") val albumImage: String? = null,
    val audio: String? = null,
    val audiodownload: String? = null,
    @SerializedName("audiodownload_allowed") val audiodownloadAllowed: Boolean? = null,
    val prourl: String? = null,
    @SerializedName("license_ccurl") val licenseCcUrl: String? = null,
    @SerializedName("releasedate") val releaseDate: String? = null,
    @SerializedName("musicinfo") val musicInfo: JamendoMusicInfoDto? = null
)

data class JamendoTracksResponse(
    val headers: JamendoHeadersDto? = null,
    val results: List<JamendoTrackDto>? = null
)

data class JamendoPlaylistDto(
    val id: String? = null,
    val name: String? = null,
    @SerializedName("user_name") val userName: String? = null,
    @SerializedName("creationdate") val creationDate: String? = null,
    val tracks: List<JamendoTrackDto>? = null
)

data class JamendoPlaylistsResponse(
    val headers: JamendoHeadersDto? = null,
    val results: List<JamendoPlaylistDto>? = null
)
