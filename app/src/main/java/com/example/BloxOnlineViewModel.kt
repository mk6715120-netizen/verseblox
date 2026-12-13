package com.example

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

sealed interface UiState<out T> {
  data object Loading : UiState<Nothing>
  data class Success<T>(val data: T) : UiState<T>
  data class Error(val message: String) : UiState<Nothing>
}

class BloxOnlineViewModel(
  private val repository: BloxOnlineRepository,
  val currentUserId: String,
) : ViewModel() {

  private val _activeRoomId = MutableStateFlow("")
  val activeRoomId: StateFlow<String> = _activeRoomId.asStateFlow()

  private val _searchResultsJson = MutableStateFlow("[]")
  val searchResultsJson: StateFlow<String> = _searchResultsJson.asStateFlow()

  private val playersState: StateFlow<UiState<List<PlayerProfile>>> =
    repository.observeSearchablePlayers()
      .map<List<PlayerProfile>, UiState<List<PlayerProfile>>> { UiState.Success(it) }
      .catch { error ->
        val fsErr = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (fsErr == null && error is CancellationException) throw error
        val root = fsErr ?: error
        Log.w(TAG, "Error observing players", root)
        emit(UiState.Error(root.message ?: "Failed to load players"))
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

  private val friendshipsState: StateFlow<UiState<List<Friendship>>> =
    repository.observeMyFriendships()
      .map<List<Friendship>, UiState<List<Friendship>>> { UiState.Success(it) }
      .catch { error ->
        val fsErr = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (fsErr == null && error is CancellationException) throw error
        val root = fsErr ?: error
        Log.w(TAG, "Error observing friendships", root)
        emit(UiState.Error(root.message ?: "Failed to load friendships"))
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

  val friendsPayloadJson: StateFlow<String> =
    combine(playersState, friendshipsState) { pState, fState ->
      val players = (pState as? UiState.Success)?.data.orEmpty()
      val friendships = (fState as? UiState.Success)?.data.orEmpty()
      buildFriendsJson(players, friendships)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "{\"friends\":[],\"incoming\":[],\"outgoing\":[]}")

  val communityGamesJson: StateFlow<String> =
    repository.observeCommunityGames()
      .map { list ->
        val arr = JSONArray()
        list.forEach { g ->
          arr.put(JSONObject().apply {
            put("id", g.id)
            put("authorId", g.authorId)
            put("authorName", g.authorName)
            put("title", g.title)
            put("desc", g.desc)
            put("genre", g.genre)
            put("template", g.template)
            put("sky", g.sky)
            put("platforms", g.platforms)
            put("coins", g.coins)
            put("hazards", g.hazards)
            put("speed", g.speed)
            put("jump", g.jump)
            put("reward", g.reward)
            put("isUserCreated", true)
            put("players", 1)
            put("rating", 100)
          })
        }
        arr.toString()
      }
      .catch { error ->
        val fsErr = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (fsErr == null && error is CancellationException) throw error
        Log.w(TAG, "Error observing community games", fsErr ?: error)
        emit("[]")
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "[]")

  @OptIn(ExperimentalCoroutinesApi::class)
  val roomAvatarsJson: StateFlow<String> =
    _activeRoomId
      .flatMapLatest { roomId ->
        if (roomId.isBlank()) flowOf(emptyList())
        else repository.observeRoomAvatars(roomId)
      }
      .map { list ->
        val arr = JSONArray()
        list.forEach { a ->
          arr.put(JSONObject().apply {
            put("userId", a.userId)
            put("name", a.username)
            put("x", a.x)
            put("y", a.y)
            put("z", a.z)
            put("ry", a.ry)
            put("score", a.score)
            put("isOwner", a.ownerTag)
            put("equipped", JSONObject().apply {
              put("outfit", a.equippedOutfit)
              put("hat", a.equippedHat)
              put("back", a.equippedBack)
              put("face", a.equippedFace)
              put("trail", a.equippedTrail)
            })
          })
        }
        arr.toString()
      }
      .catch { error ->
        val fsErr = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (fsErr == null && error is CancellationException) throw error
        Log.w(TAG, "Error observing room avatars", fsErr ?: error)
        emit("[]")
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "[]")

  @OptIn(ExperimentalCoroutinesApi::class)
  val roomMessagesJson: StateFlow<String> =
    _activeRoomId
      .flatMapLatest { roomId ->
        if (roomId.isBlank()) flowOf(emptyList())
        else repository.observeRoomMessages(roomId)
      }
      .map { list ->
        val arr = JSONArray()
        list.forEach { m ->
          arr.put(JSONObject().apply {
            put("id", m.id)
            put("userId", m.userId)
            put("name", m.senderName)
            put("text", m.text)
            put("isOwner", m.ownerTag)
          })
        }
        arr.toString()
      }
      .catch { error ->
        val fsErr = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (fsErr == null && error is CancellationException) throw error
        Log.w(TAG, "Error observing room messages", fsErr ?: error)
        emit("[]")
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "[]")

  private fun buildFriendsJson(players: List<PlayerProfile>, friendships: List<Friendship>): String {
    val playerMap = players.associateBy { it.userId }
    val friendsArr = JSONArray()
    val incomingArr = JSONArray()
    val outgoingArr = JSONArray()

    friendships.forEach { f ->
      val otherId = f.memberUids.firstOrNull { it != currentUserId } ?: return@forEach
      val p = playerMap[otherId]
      val otherName = p?.username?.ifBlank { null }
        ?: if (f.requesterId == currentUserId) f.recipientName else f.requesterName
      val obj = JSONObject().apply {
        put("friendshipId", f.id)
        put("userId", otherId)
        put("username", otherName)
        put("online", p?.online ?: false)
        put("currentGameId", p?.currentGameId ?: "")
        put("currentGameTitle", p?.currentGameTitle ?: "")
        put("currentServer", p?.currentServer ?: "")
        put("ownerTag", p?.ownerTag ?: false)
        put("equippedOutfit", p?.equippedOutfit ?: "outfit_noob")
      }
      when (f.status) {
        "accepted" -> friendsArr.put(obj)
        "pending" -> {
          if (f.recipientId == currentUserId) incomingArr.put(obj)
          else outgoingArr.put(obj)
        }
      }
    }

    return JSONObject().apply {
      put("friends", friendsArr)
      put("incoming", incomingArr)
      put("outgoing", outgoingArr)
    }.toString()
  }

  fun syncProfile(jsonStr: String) {
    viewModelScope.launch {
      val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return@launch
      repository.upsertMyProfile(
        username = obj.optString("username", "Player"),
        online = obj.optBoolean("online", true),
        currentGameId = obj.optString("currentGameId", ""),
        currentGameTitle = obj.optString("currentGameTitle", ""),
        currentServer = obj.optString("currentServer", ""),
        equippedOutfit = obj.optString("equippedOutfit", "outfit_noob"),
        equippedHat = obj.optString("equippedHat", "hat_none"),
        equippedBack = obj.optString("equippedBack", "back_none"),
        equippedFace = obj.optString("equippedFace", "face_smile"),
        equippedTrail = obj.optString("equippedTrail", "trail_none"),
        ownerTag = obj.optBoolean("ownerTag", false),
        robux = obj.optLong("robux", 250L),
      )
    }
  }

  fun searchPlayers(query: String) {
    viewModelScope.launch {
      val res = repository.searchPlayers(query)
      val list = res.getOrNull().orEmpty()
      val arr = JSONArray()
      list.forEach { p ->
        arr.put(JSONObject().apply {
          put("userId", p.userId)
          put("username", p.username)
          put("online", p.online)
          put("currentGameId", p.currentGameId)
          put("currentGameTitle", p.currentGameTitle)
          put("currentServer", p.currentServer)
          put("ownerTag", p.ownerTag)
        })
      }
      _searchResultsJson.value = arr.toString()
    }
  }

  fun sendFriendRequest(targetUid: String, targetName: String, myName: String) {
    viewModelScope.launch {
      repository.sendFriendRequest(targetUid, targetName, myName)
    }
  }

  fun acceptFriendRequest(friendshipId: String) {
    viewModelScope.launch {
      repository.acceptFriendRequest(friendshipId)
    }
  }

  fun removeFriendship(friendshipId: String) {
    viewModelScope.launch {
      repository.removeFriendship(friendshipId)
    }
  }

  fun joinRoom(gameId: String, gameTitle: String, serverName: String, avatarJson: String, onJoined: (String) -> Unit) {
    viewModelScope.launch {
      val obj = runCatching { JSONObject(avatarJson) }.getOrNull() ?: JSONObject()
      val res = repository.joinRoom(
        gameId = gameId,
        gameTitle = gameTitle,
        serverName = serverName,
        username = obj.optString("username", "Player"),
        equippedOutfit = obj.optString("outfit", "outfit_noob"),
        equippedHat = obj.optString("hat", "hat_none"),
        equippedBack = obj.optString("back", "back_none"),
        equippedFace = obj.optString("face", "face_smile"),
        equippedTrail = obj.optString("trail", "trail_none"),
        ownerTag = obj.optBoolean("ownerTag", false),
      )
      val roomId = res.getOrNull()
      if (roomId != null) {
        _activeRoomId.value = roomId
        onJoined(roomId)
      }
    }
  }

  fun updateRoomAvatar(roomId: String, payloadJson: String) {
    if (roomId.isBlank()) return
    viewModelScope.launch {
      val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return@launch
      repository.updateRoomAvatar(
        roomId = roomId,
        username = obj.optString("username", "Player"),
        x = obj.optDouble("x", 0.0),
        y = obj.optDouble("y", 2.0),
        z = obj.optDouble("z", 0.0),
        ry = obj.optDouble("ry", 0.0),
        score = obj.optLong("score", 0L),
        equippedOutfit = obj.optString("outfit", "outfit_noob"),
        equippedHat = obj.optString("hat", "hat_none"),
        equippedBack = obj.optString("back", "back_none"),
        equippedFace = obj.optString("face", "face_smile"),
        equippedTrail = obj.optString("trail", "trail_none"),
        ownerTag = obj.optBoolean("ownerTag", false),
      )
    }
  }

  fun leaveRoom(roomId: String) {
    val target = roomId.ifBlank { _activeRoomId.value }
    _activeRoomId.value = ""
    viewModelScope.launch {
      withContext(NonCancellable) {
        repository.leaveRoom(target)
      }
    }
  }

  fun sendRoomChat(roomId: String, senderName: String, text: String, ownerTag: Boolean) {
    if (roomId.isBlank()) return
    viewModelScope.launch {
      repository.sendRoomChat(roomId, senderName, text, ownerTag)
    }
  }

  fun publishCommunityGame(gameJson: String) {
    viewModelScope.launch {
      val obj = runCatching { JSONObject(gameJson) }.getOrNull() ?: return@launch
      repository.publishCommunityGame(
        CommunityGame(
          authorName = obj.optString("authorName", "Creator"),
          title = obj.optString("title", "Custom World"),
          desc = obj.optString("desc", ""),
          genre = obj.optString("genre", "Obby"),
          template = obj.optString("template", "obby"),
          sky = obj.optString("sky", "neon"),
          platforms = obj.optLong("platforms", 18L),
          coins = obj.optLong("coins", 22L),
          hazards = obj.optLong("hazards", 6L),
          speed = obj.optLong("speed", 20L),
          jump = obj.optLong("jump", 16L),
          reward = obj.optLong("reward", 75L),
        )
      )
    }
  }

  override fun onCleared() {
    val room = _activeRoomId.value
    if (room.isNotBlank()) {
      // Best-effort cleanup handled when leaving room
      _activeRoomId.value = ""
    }
    super.onCleared()
  }

  private companion object {
    const val TAG = "BloxOnlineVM"
  }
}
