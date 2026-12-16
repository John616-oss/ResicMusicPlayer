package com.resic.music.data.remote

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

data class AudiusHostsResponse(
    val data: List<String>? = null
)

data class AudiusArtworkDto(
    @SerializedName("150x150") val small: String? = null,
    @SerializedName("480x480") val medium: String? = null,
    @SerializedName("1000x1000") val large: String? = null
) {
    fun bestUrl(): String? = large ?: medium ?: small
}

data class AudiusUserDto(
    val id: String? = null,
    val name: String? = null,
    val handle: String? = null,
    @SerializedName("is_verified") val isVerified: Boolean? = null
)

data class AudiusAccessDto(
    val stream: Boolean? = null,
    val download: Boolean? = null
)

data class AudiusTrackDto(
    val id: String? = null,
    val title: String? = null,
    val genre: String? = null,
    val mood: String? = null,
    val duration: Double? = null,
    val artwork: AudiusArtworkDto? = null,
    val user: AudiusUserDto? = null,
    @SerializedName("play_count") val playCount: Long? = null,
    @SerializedName("favorite_count") val favoriteCount: Long? = null,
    @SerializedName("is_streamable") val isStreamable: Boolean? = null,
    @SerializedName("is_stream_gated") val isStreamGated: Boolean? = null,
    @SerializedName("stream_conditions") val streamConditions: JsonElement? = null,
    val access: AudiusAccessDto? = null
)

data class AudiusTracksResponse(
    val data: List<AudiusTrackDto>? = null
)

data class AudiusTrackResponse(
    val data: AudiusTrackDto? = null
)

data class AudiusPlaylistDto(
    val id: String? = null,
    @SerializedName("playlist_name") val playlistName: String? = null,
    val description: String? = null,
    val artwork: AudiusArtworkDto? = null,
    val user: AudiusUserDto? = null,
    @SerializedName("track_count") val trackCount: Int? = null,
    @SerializedName("total_play_count") val totalPlayCount: Long? = null,
    val tracks: List<AudiusTrackDto>? = null
)

data class AudiusPlaylistsResponse(
    val data: List<AudiusPlaylistDto>? = null
)
