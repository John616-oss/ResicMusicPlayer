package com.resic.music.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    @Query(
        "SELECT * FROM songs WHERE sourceType = 'LOCAL' AND contentUri NOT LIKE 'youtube://%' AND contentUri NOT LIKE 'audius://%' AND contentUri NOT LIKE 'jamendo://%' AND contentUri NOT LIKE 'http%' ORDER BY title COLLATE NOCASE ASC"
    )
    fun observeAllByTitle(): Flow<List<SongEntity>>

    @Query(
        "SELECT * FROM songs WHERE sourceType = 'LOCAL' AND contentUri NOT LIKE 'youtube://%' AND contentUri NOT LIKE 'audius://%' AND contentUri NOT LIKE 'jamendo://%' AND contentUri NOT LIKE 'http%' ORDER BY artist COLLATE NOCASE ASC"
    )
    fun observeAllByArtist(): Flow<List<SongEntity>>

    @Query(
        "SELECT * FROM songs WHERE sourceType = 'LOCAL' AND contentUri NOT LIKE 'youtube://%' AND contentUri NOT LIKE 'audius://%' AND contentUri NOT LIKE 'jamendo://%' AND contentUri NOT LIKE 'http%' ORDER BY album COLLATE NOCASE ASC"
    )
    fun observeAllByAlbum(): Flow<List<SongEntity>>

    @Query(
        "SELECT * FROM songs WHERE sourceType = 'LOCAL' AND contentUri NOT LIKE 'youtube://%' AND contentUri NOT LIKE 'audius://%' AND contentUri NOT LIKE 'jamendo://%' AND contentUri NOT LIKE 'http%' ORDER BY dateAddedSec DESC"
    )
    fun observeAllByRecentlyAdded(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs")
    fun observeAllSongsIncludingOnline(): Flow<List<SongEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(songs: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSong(song: SongEntity)

    @Query(
        "DELETE FROM songs WHERE sourceType = 'LOCAL' AND contentUri NOT LIKE 'youtube://%' AND contentUri NOT LIKE 'audius://%' AND contentUri NOT LIKE 'jamendo://%' AND contentUri NOT LIKE 'http%' AND id NOT IN (:activeIds)"
    )
    suspend fun deleteMissing(activeIds: List<Long>)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT COUNT(*) FROM playlist_songs WHERE playlistId = :playlistId")
    fun observeSongCount(playlistId: Long): Flow<Int>

    @Query(
        """
        SELECT s.* FROM songs s
        INNER JOIN playlist_songs ps ON s.id = ps.songId
        WHERE ps.playlistId = :playlistId
        ORDER BY ps.addedAt ASC
        """
    )
    fun observePlaylistSongs(playlistId: Long): Flow<List<SongEntity>>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSongToPlaylist(crossRef: PlaylistSongCrossRef)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)
}

@Dao
interface FavoriteDao {
    @Query("SELECT songId FROM favorites")
    fun observeFavoriteIds(): Flow<List<Long>>

    @Query(
        """
        SELECT s.* FROM songs s
        INNER JOIN favorites f ON s.id = f.songId
        ORDER BY f.addedAt DESC
        """
    )
    fun observeFavoriteSongs(): Flow<List<SongEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE songId = :songId)")
    suspend fun isFavorite(songId: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE songId = :songId")
    suspend fun delete(songId: Long)
}

@Dao
interface HistoryDao {
    @Insert
    suspend fun insertHistory(entry: PlaybackHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentlyPlayed(entry: RecentlyPlayedEntity)

    @Query("SELECT * FROM playback_history ORDER BY playedAt DESC")
    fun observeHistory(): Flow<List<PlaybackHistoryEntity>>

    @Query(
        """
        SELECT s.* FROM songs s
        INNER JOIN recently_played rp ON s.id = rp.songId
        ORDER BY rp.lastPlayedAt DESC
        LIMIT 30
        """
    )
    fun observeRecentlyPlayed(): Flow<List<SongEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearch(entry: SearchHistoryEntity)

    @Query("SELECT `query` FROM search_history ORDER BY searchedAt DESC LIMIT 15")
    fun observeSearchHistory(): Flow<List<String>>

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()
}
