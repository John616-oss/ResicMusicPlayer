package com.resic.music.data.remote

/**
 * Policy-compliant audio provider abstraction for authorized direct audio URLs
 * and royalty-free catalogs (kept strictly separate from YouTube audiovisual embeds).
 */
data class DirectAudioTrack(
    val id: String,
    val title: String,
    val artist: String,
    val streamUrl: String,
    val artworkUrl: String?,
    val licenseName: String
)

interface AuthorizedAudioProvider {
    val providerName: String
    suspend fun fetchCatalog(query: String): List<DirectAudioTrack>
}
