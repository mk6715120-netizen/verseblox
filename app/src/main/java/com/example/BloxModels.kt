package com.example

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class PlayerProfile(
  @DocumentId val id: String = "",
  val userId: String = "",
  val username: String = "",
  val usernameLower: String = "",
  val searchable: Boolean = true,
  val online: Boolean = false,
  val currentGameId: String = "",
  val currentGameTitle: String = "",
  val currentServer: String = "",
  val equippedOutfit: String = "outfit_noob",
  val equippedHat: String = "hat_none",
  val equippedBack: String = "back_none",
  val equippedFace: String = "face_smile",
  val equippedTrail: String = "trail_none",
  val ownerTag: Boolean = false,
  val robux: Long = 250L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class Friendship(
  @DocumentId val id: String = "",
  val memberUids: List<String> = emptyList(),
  val requesterId: String = "",
  val recipientId: String = "",
  val requesterName: String = "",
  val recipientName: String = "",
  val status: String = "pending",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class RoomAvatar(
  @DocumentId val id: String = "",
  val userId: String = "",
  val roomId: String = "",
  val username: String = "",
  val x: Double = 0.0,
  val y: Double = 2.0,
  val z: Double = 0.0,
  val ry: Double = 0.0,
  val score: Long = 0L,
  val equippedOutfit: String = "outfit_noob",
  val equippedHat: String = "hat_none",
  val equippedBack: String = "back_none",
  val equippedFace: String = "face_smile",
  val equippedTrail: String = "trail_none",
  val ownerTag: Boolean = false,
  val active: Boolean = true,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class RoomMessage(
  @DocumentId val id: String = "",
  val userId: String = "",
  val roomId: String = "",
  val senderName: String = "",
  val text: String = "",
  val ownerTag: Boolean = false,
  val visible: Boolean = true,
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class CommunityGame(
  @DocumentId val id: String = "",
  val authorId: String = "",
  val authorName: String = "",
  val title: String = "",
  val desc: String = "",
  val genre: String = "Obby",
  val template: String = "obby",
  val sky: String = "neon",
  val platforms: Long = 18L,
  val coins: Long = 22L,
  val hazards: Long = 6L,
  val speed: Long = 20L,
  val jump: Long = 16L,
  val reward: Long = 75L,
  val publicGame: Boolean = true,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)
