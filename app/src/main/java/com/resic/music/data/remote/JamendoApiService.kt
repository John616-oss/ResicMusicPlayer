package com.resic.music.data.remote

import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

interface JamendoApiService {
    @GET("tracks/")
    suspend fun searchTracks(
        @Query("client_id") clientId: String,
        @Query("format") format: String = "json",
        @Query("limit") limit: Int = 20,
        @Query("offset") offset: Int = 0,
        @Query("search") search: String,
        @Query("include") include: String = "licenses+musicinfo",
        @Query("audioformat") audioFormat: String = "mp32",
        @Query("order") order: String = "popularity_total"
    ): Response<JamendoTracksResponse>

    @GET("tracks/")
    suspend fun getTrackById(
        @Query("client_id") clientId: String,
        @Query("format") format: String = "json",
        @Query("id") id: String,
        @Query("include") include: String = "licenses+musicinfo",
        @Query("audioformat") audioFormat: String = "mp32"
    ): Response<JamendoTracksResponse>

    @GET("playlists/")
    suspend fun searchPlaylists(
        @Query("client_id") clientId: String,
        @Query("format") format: String = "json",
        @Query("limit") limit: Int = 12,
        @Query("namesearch") nameSearch: String
    ): Response<JamendoPlaylistsResponse>

    @GET("playlists/tracks/")
    suspend fun getPlaylistTracks(
        @Query("client_id") clientId: String,
        @Query("format") format: String = "json",
        @Query("id") playlistId: String,
        @Query("limit") limit: Int = 30,
        @Query("audioformat") audioFormat: String = "mp32"
    ): Response<JamendoPlaylistsResponse>

    @GET("artists/tracks/")
    suspend fun getArtistTracks(
        @Query("client_id") clientId: String,
        @Query("format") format: String = "json",
        @Query("id") artistId: String,
        @Query("limit") limit: Int = 20,
        @Query("audioformat") audioFormat: String = "mp32"
    ): Response<JamendoTracksResponse>
}
