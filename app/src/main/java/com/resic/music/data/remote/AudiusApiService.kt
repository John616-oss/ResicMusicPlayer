package com.resic.music.data.remote

import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Url

interface AudiusApiService {
    @GET
    suspend fun getDiscoveryHosts(
        @Url url: String = "https://api.audius.co/"
    ): Response<AudiusHostsResponse>

    @GET
    suspend fun searchTracks(
        @Url url: String,
        @Query("query") query: String,
        @Query("app_name") appName: String
    ): Response<AudiusTracksResponse>

    @GET
    suspend fun getTrack(
        @Url url: String,
        @Query("app_name") appName: String
    ): Response<AudiusTrackResponse>

    @GET
    suspend fun getUserTracks(
        @Url url: String,
        @Query("app_name") appName: String,
        @Query("limit") limit: Int = 20
    ): Response<AudiusTracksResponse>

    @GET
    suspend fun searchPlaylists(
        @Url url: String,
        @Query("query") query: String,
        @Query("app_name") appName: String
    ): Response<AudiusPlaylistsResponse>

    @GET
    suspend fun getPlaylistTracks(
        @Url url: String,
        @Query("app_name") appName: String
    ): Response<AudiusTracksResponse>
}
