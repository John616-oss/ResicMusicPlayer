package com.resic.music.data.remote

import com.google.gson.annotations.SerializedName

data class YouTubeSearchResponse(
    @SerializedName("nextPageToken") val nextPageToken: String? = null,
    @SerializedName("items") val items: List<YouTubeSearchItem> = emptyList()
)

data class YouTubeSearchItem(
    @SerializedName("id") val id: YouTubeId? = null,
    @SerializedName("snippet") val snippet: YouTubeSnippet? = null
)

data class YouTubeId(
    @SerializedName("videoId") val videoId: String? = null
)

data class YouTubeSnippet(
    @SerializedName("title") val title: String? = null,
    @SerializedName("channelTitle") val channelTitle: String? = null,
    @SerializedName("publishedAt") val publishedAt: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("thumbnails") val thumbnails: YouTubeThumbnails? = null
)

data class YouTubeThumbnails(
    @SerializedName("high") val high: YouTubeThumbnail? = null,
    @SerializedName("medium") val medium: YouTubeThumbnail? = null
)

data class YouTubeThumbnail(
    @SerializedName("url") val url: String? = null
)

data class YouTubeVideosResponse(
    @SerializedName("items") val items: List<YouTubeVideoDetailItem> = emptyList()
)

data class YouTubeVideoDetailItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: YouTubeSnippet? = null,
    @SerializedName("contentDetails") val contentDetails: YouTubeContentDetails? = null
)

data class YouTubeContentDetails(
    @SerializedName("duration") val duration: String? = null
)
