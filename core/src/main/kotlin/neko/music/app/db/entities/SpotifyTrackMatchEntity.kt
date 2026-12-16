package neko.music.app.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "spotify_track_match")
data class SpotifyTrackMatchEntity(
  @PrimaryKey val spotifyTrackId: String,
  val videoId: String,
  val matchedTitle: String,
  val matchedArtist: String,
  val isUserVerified: Boolean = false,
  val updatedAt: Long = System.currentTimeMillis(),
)
