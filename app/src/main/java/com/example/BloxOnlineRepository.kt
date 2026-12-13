package com.example

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class BloxOnlineRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth = Firebase.auth,
) {
  constructor(context: Context) : this(
    FirebaseFirestore.getInstance(
      context.applicationContext.getString(R.string.firestore_database_id)
    )
  )

  fun currentUserId(): String? = auth.currentUser?.uid

  private fun requireUserId(): String {
    return auth.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
  }

  fun sanitizeId(raw: String): String {
    val clean = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").trim('_')
    return (if (clean.isEmpty()) "room_main" else clean).take(120)
  }

  suspend fun upsertMyProfile(
    username: String,
    online: Boolean,
    currentGameId: String = "",
    currentGameTitle: String = "",
    currentServer: String = "",
    equippedOutfit: String = "outfit_noob",
    equippedHat: String = "hat_none",
    equippedBack: String = "back_none",
    equippedFace: String = "face_smile",
    equippedTrail: String = "trail_none",
    ownerTag: Boolean = false,
    robux: Long = 250L,
  ): Result<Unit> {
    val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
    val path = "players/$uid"
    return try {
      val cleanName = username.trim().take(24).let { if (it.length < 2) "Player_${uid.take(4)}" else it }
      val docRef = db.collection("players").document(uid)
      val existing = docRef.get().await()
      if (!existing.exists()) {
        val payload = mapOf(
          "userId" to uid,
          "username" to cleanName,
          "usernameLower" to cleanName.lowercase(),
          "searchable" to true,
          "online" to online,
          "currentGameId" to currentGameId.take(80),
          "currentGameTitle" to currentGameTitle.take(80),
          "currentServer" to currentServer.take(80),
          "equippedOutfit" to equippedOutfit.take(40),
          "equippedHat" to equippedHat.take(40),
          "equippedBack" to equippedBack.take(40),
          "equippedFace" to equippedFace.take(40),
          "equippedTrail" to equippedTrail.take(40),
          "ownerTag" to ownerTag,
          "robux" to robux.coerceAtLeast(0L),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        docRef.set(payload).await()
      } else {
        val updateMap = mapOf(
          "username" to cleanName,
          "usernameLower" to cleanName.lowercase(),
          "searchable" to true,
          "online" to online,
          "currentGameId" to currentGameId.take(80),
          "currentGameTitle" to currentGameTitle.take(80),
          "currentServer" to currentServer.take(80),
          "equippedOutfit" to equippedOutfit.take(40),
          "equippedHat" to equippedHat.take(40),
          "equippedBack" to equippedBack.take(40),
          "equippedFace" to equippedFace.take(40),
          "equippedTrail" to equippedTrail.take(40),
          "ownerTag" to ownerTag,
          "robux" to robux.coerceAtLeast(0L),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        docRef.update(updateMap).await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun searchPlayers(query: String): Result<List<PlayerProfile>> {
    val path = "players"
    return try {
      val uid = requireUserId()
      val q = query.trim().lowercase()
      val snap = db.collection("players")
        .whereEqualTo("searchable", true)
        .limit(80)
        .get()
        .await()
      val all = snap.toObjects(PlayerProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        .filter { it.userId != uid && (q.isEmpty() || it.usernameLower.contains(q)) }
      Result.success(all)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.LIST, path)
      Result.failure(e)
    }
  }

  fun observeSearchablePlayers(): Flow<List<PlayerProfile>> = flow {
    val uid = requireUserId()
    val path = "players"
    emitAll(
      db.collection("players")
        .whereEqualTo("searchable", true)
        .limit(100)
        .snapshots()
        .map { snap ->
          snap.toObjects(PlayerProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .filter { it.userId != uid }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  fun observeMyFriendships(): Flow<List<Friendship>> = flow {
    val uid = requireUserId()
    val path = "friendships"
    emitAll(
      db.collection("friendships")
        .whereArrayContains("memberUids", uid)
        .snapshots()
        .map { snap ->
          snap.toObjects(Friendship::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun sendFriendRequest(
    targetUid: String,
    targetName: String,
    myName: String,
  ): Result<Unit> {
    val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
    if (targetUid.isBlank() || targetUid == uid) return Result.failure(IllegalArgumentException("Invalid target user"))
    val pair = listOf(uid, targetUid).sorted()
    val friendshipId = sanitizeId("${pair[0]}_${pair[1]}")
    val path = "friendships/$friendshipId"
    return try {
      val docRef = db.collection("friendships").document(friendshipId)
      val existing = docRef.get().await()
      if (existing.exists()) return Result.success(Unit)
      val payload = mapOf(
        "memberUids" to pair,
        "requesterId" to uid,
        "recipientId" to targetUid,
        "requesterName" to myName.trim().take(24).ifEmpty { "Player" },
        "recipientName" to targetName.trim().take(24).ifEmpty { "Friend" },
        "status" to "pending",
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      docRef.set(payload).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun acceptFriendRequest(friendshipId: String): Result<Unit> {
    val path = "friendships/$friendshipId"
    return try {
      requireUserId()
      db.collection("friendships").document(friendshipId)
        .update(mapOf("status" to "accepted", "updatedAt" to FieldValue.serverTimestamp()))
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun removeFriendship(friendshipId: String): Result<Unit> {
    val path = "friendships/$friendshipId"
    return try {
      requireUserId()
      db.collection("friendships").document(friendshipId).delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, path)
      Result.failure(e)
    }
  }

  suspend fun joinRoom(
    gameId: String,
    gameTitle: String,
    serverName: String,
    username: String,
    equippedOutfit: String,
    equippedHat: String,
    equippedBack: String,
    equippedFace: String,
    equippedTrail: String,
    ownerTag: Boolean,
  ): Result<String> {
    val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
    val roomId = sanitizeId("${gameId}__${serverName}")
    val roomPath = "rooms/$roomId"
    return try {
      val roomRef = db.collection("rooms").document(roomId)
      val roomSnap = roomRef.get().await()
      if (!roomSnap.exists()) {
        roomRef.set(
          mapOf(
            "gameId" to gameId.take(80),
            "serverName" to serverName.take(60),
            "hostId" to uid,
            "publicRoom" to true,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        ).await()
      } else {
        roomRef.update(mapOf("updatedAt" to FieldValue.serverTimestamp())).await()
      }

      val avatarRef = roomRef.collection("avatars").document(uid)
      avatarRef.set(
        mapOf(
          "userId" to uid,
          "roomId" to roomId,
          "username" to username.trim().take(24).ifEmpty { "Player" },
          "x" to 0.0,
          "y" to 2.2,
          "z" to 0.0,
          "ry" to 0.0,
          "score" to 0L,
          "equippedOutfit" to equippedOutfit.take(40),
          "equippedHat" to equippedHat.take(40),
          "equippedBack" to equippedBack.take(40),
          "equippedFace" to equippedFace.take(40),
          "equippedTrail" to equippedTrail.take(40),
          "ownerTag" to ownerTag,
          "active" to true,
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      ).await()

      db.collection("players").document(uid).update(
        mapOf(
          "online" to true,
          "currentGameId" to gameId.take(80),
          "currentGameTitle" to gameTitle.take(80),
          "currentServer" to serverName.take(80),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      ).await()

      Result.success(roomId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, roomPath)
      Result.failure(e)
    }
  }

  suspend fun updateRoomAvatar(
    roomId: String,
    username: String,
    x: Double,
    y: Double,
    z: Double,
    ry: Double,
    score: Long,
    equippedOutfit: String,
    equippedHat: String,
    equippedBack: String,
    equippedFace: String,
    equippedTrail: String,
    ownerTag: Boolean,
  ): Result<Unit> {
    val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
    val path = "rooms/$roomId/avatars/$uid"
    return try {
      db.collection("rooms").document(roomId).collection("avatars").document(uid)
        .update(
          mapOf(
            "username" to username.trim().take(24).ifEmpty { "Player" },
            "x" to x,
            "y" to y,
            "z" to z,
            "ry" to ry,
            "score" to score.coerceAtLeast(0L),
            "equippedOutfit" to equippedOutfit.take(40),
            "equippedHat" to equippedHat.take(40),
            "equippedBack" to equippedBack.take(40),
            "equippedFace" to equippedFace.take(40),
            "equippedTrail" to equippedTrail.take(40),
            "ownerTag" to ownerTag,
            "active" to true,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun leaveRoom(roomId: String): Result<Unit> {
    val uid = auth.currentUser?.uid ?: return Result.success(Unit)
    val path = "rooms/$roomId/avatars/$uid"
    return try {
      if (roomId.isNotBlank()) {
        db.collection("rooms").document(roomId).collection("avatars").document(uid).delete().await()
      }
      db.collection("players").document(uid).update(
        mapOf(
          "currentGameId" to "",
          "currentGameTitle" to "",
          "currentServer" to "",
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, path)
      Result.failure(e)
    }
  }

  fun observeRoomAvatars(roomId: String): Flow<List<RoomAvatar>> = flow {
    val uid = requireUserId()
    val path = "rooms/$roomId/avatars"
    emitAll(
      db.collection("rooms").document(roomId).collection("avatars")
        .whereEqualTo("active", true)
        .snapshots()
        .map { snap ->
          snap.toObjects(RoomAvatar::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .filter { it.userId != uid }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  fun observeRoomMessages(roomId: String): Flow<List<RoomMessage>> = flow {
    val uid = requireUserId()
    val path = "rooms/$roomId/messages"
    emitAll(
      db.collection("rooms").document(roomId).collection("messages")
        .whereEqualTo("visible", true)
        .snapshots()
        .map { snap ->
          snap.toObjects(RoomMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedBy { it.createdAt?.seconds ?: 0L }
            .takeLast(40)
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun sendRoomChat(
    roomId: String,
    senderName: String,
    text: String,
    ownerTag: Boolean,
  ): Result<Unit> {
    val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
    val msgId = sanitizeId("m_${System.currentTimeMillis()}_${uid.take(6)}")
    val path = "rooms/$roomId/messages/$msgId"
    return try {
      val cleanText = text.trim().take(140)
      require(cleanText.isNotEmpty()) { "Message empty" }
      db.collection("rooms").document(roomId).collection("messages").document(msgId)
        .set(
          mapOf(
            "userId" to uid,
            "roomId" to roomId,
            "senderName" to senderName.trim().take(24).ifEmpty { "Player" },
            "text" to cleanText,
            "ownerTag" to ownerTag,
            "visible" to true,
            "createdAt" to FieldValue.serverTimestamp(),
          )
        ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun publishCommunityGame(game: CommunityGame): Result<String> {
    val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
    val gameId = sanitizeId("cg_${System.currentTimeMillis()}_${uid.take(6)}")
    val path = "community_games/$gameId"
    return try {
      val payload = mapOf(
        "authorId" to uid,
        "authorName" to game.authorName.trim().take(24).ifEmpty { "Creator" },
        "title" to game.title.trim().take(60).let { if (it.length < 2) "Custom World" else it },
        "desc" to game.desc.trim().take(240),
        "genre" to game.genre.trim().take(30),
        "template" to game.template.trim().take(24),
        "sky" to game.sky.trim().take(24),
        "platforms" to game.platforms.coerceIn(5L, 45L),
        "coins" to game.coins.coerceIn(4L, 60L),
        "hazards" to game.hazards.coerceIn(0L, 25L),
        "speed" to game.speed.coerceIn(12L, 40L),
        "jump" to game.jump.coerceIn(10L, 30L),
        "reward" to game.reward.coerceIn(10L, 500L),
        "publicGame" to true,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      db.collection("community_games").document(gameId).set(payload).await()
      Result.success(gameId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  fun observeCommunityGames(): Flow<List<CommunityGame>> = flow {
    val uid = requireUserId()
    val path = "community_games"
    emitAll(
      db.collection("community_games")
        .whereEqualTo("publicGame", true)
        .limit(40)
        .snapshots()
        .map { snap ->
          snap.toObjects(CommunityGame::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }
}
