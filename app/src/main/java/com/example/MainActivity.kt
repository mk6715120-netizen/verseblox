package com.example

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ui.theme.MyApplicationTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import org.json.JSONObject

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
    )

    setContent {
      MyApplicationTheme(darkTheme = true) {
        AppContent(onExitApp = { finish() })
      }
    }
  }
}

@Composable
fun AppContent(onExitApp: () -> Unit) {
  var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
  DisposableEffect(Unit) {
    val listener = FirebaseAuth.AuthStateListener { auth ->
      currentUser = auth.currentUser
    }
    Firebase.auth.addAuthStateListener(listener)
    onDispose { Firebase.auth.removeAuthStateListener(listener) }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color(0xFF111214))
      .windowInsetsPadding(WindowInsets.safeDrawing)
  ) {
    val user = currentUser
    if (user == null) {
      AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
      key(user.uid) {
        BloxVerseHost(user = user, onExitApp = onExitApp)
      }
    }
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BloxVerseHost(user: FirebaseUser, onExitApp: () -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  val vm: BloxOnlineViewModel = viewModel(
    key = user.uid,
    factory = viewModelFactory {
      initializer {
        val app = checkNotNull(this[APPLICATION_KEY])
        val dbId = app.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(dbId)
        BloxOnlineViewModel(BloxOnlineRepository(db), user.uid)
      }
    }
  )

  val friendsJson by vm.friendsPayloadJson.collectAsStateWithLifecycle()
  val searchJson by vm.searchResultsJson.collectAsStateWithLifecycle()
  val roomAvatarsJson by vm.roomAvatarsJson.collectAsStateWithLifecycle()
  val roomMessagesJson by vm.roomMessagesJson.collectAsStateWithLifecycle()
  val communityGamesJson by vm.communityGamesJson.collectAsStateWithLifecycle()

  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var pageLoaded by remember { mutableStateOf(false) }

  fun pushJs(fnName: String, jsonArg: String) {
    val wv = webViewRef ?: return
    if (!pageLoaded) return
    val escaped = JSONObject.quote(jsonArg)
    wv.post {
      wv.evaluateJavascript("window.$fnName && window.$fnName($escaped);", null)
    }
  }

  LaunchedEffect(pageLoaded, friendsJson) { pushJs("onOnlineFriendsUpdate", friendsJson) }
  LaunchedEffect(pageLoaded, searchJson) { pushJs("onSearchPlayersResult", searchJson) }
  LaunchedEffect(pageLoaded, roomAvatarsJson) { pushJs("onOnlineRoomAvatars", roomAvatarsJson) }
  LaunchedEffect(pageLoaded, roomMessagesJson) { pushJs("onOnlineRoomMessages", roomMessagesJson) }
  LaunchedEffect(pageLoaded, communityGamesJson) { pushJs("onCommunityGamesUpdate", communityGamesJson) }

  BackHandler {
    val wv = webViewRef
    if (wv != null) {
      wv.evaluateJavascript("window.handleAndroidBack ? window.handleAndroidBack() : false") { res ->
        if (res != "true") {
          onExitApp()
        }
      }
    } else {
      onExitApp()
    }
  }

  AndroidView(
    modifier = Modifier
      .fillMaxSize()
      .testTag("bloxverse_webview"),
    factory = { ctx ->
      val mainHandler = Handler(Looper.getMainLooper())
      WebView(ctx).apply {
        layoutParams = ViewGroup.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(AndroidColor.parseColor("#111214"))
        setLayerType(View.LAYER_TYPE_HARDWARE, null)

        settings.apply {
          javaScriptEnabled = true
          domStorageEnabled = true
          databaseEnabled = true
          allowFileAccess = true
          @Suppress("DEPRECATION")
          allowFileAccessFromFileURLs = true
          @Suppress("DEPRECATION")
          allowUniversalAccessFromFileURLs = true
          mediaPlaybackRequiresUserGesture = false
          mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
          useWideViewPort = true
          loadWithOverviewMode = true
          setSupportZoom(false)
          builtInZoomControls = false
        }

        val bridge = BloxBridge(
          user = user,
          vm = vm,
          mainHandler = mainHandler,
          onEvaluateJs = { script -> post { evaluateJavascript(script, null) } },
          onSignOut = {
            vm.leaveRoom("")
            signOutUser(credentialManager, scope)
          }
        )
        addJavascriptInterface(bridge, "BloxBridge")

        webChromeClient = WebChromeClient()
        webViewClient = object : WebViewClient() {
          override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            pageLoaded = true
          }
        }
        loadUrl("file:///android_asset/bloxverse.html")
        webViewRef = this
      }
    },
    onRelease = { wv ->
      vm.leaveRoom("")
      wv.removeJavascriptInterface("BloxBridge")
      wv.destroy()
    }
  )
}

class BloxBridge(
  private val user: FirebaseUser,
  private val vm: BloxOnlineViewModel,
  private val mainHandler: Handler,
  private val onEvaluateJs: (String) -> Unit,
  private val onSignOut: () -> Unit,
) {
  @JavascriptInterface
  fun getAuthUserJson(): String {
    val isAdminAcct = user.email?.equals("mk6715120@gmail.com", ignoreCase = true) == true
    return JSONObject().apply {
      put("uid", user.uid)
      put("displayName", user.displayName ?: "Player_${user.uid.take(4)}")
      put("isAdminAccount", isAdminAcct)
    }.toString()
  }

  @JavascriptInterface
  fun syncProfile(jsonStr: String) {
    mainHandler.post { vm.syncProfile(jsonStr) }
  }

  @JavascriptInterface
  fun searchPlayers(query: String) {
    mainHandler.post { vm.searchPlayers(query) }
  }

  @JavascriptInterface
  fun sendFriendRequest(targetUid: String, targetName: String, myName: String) {
    mainHandler.post { vm.sendFriendRequest(targetUid, targetName, myName) }
  }

  @JavascriptInterface
  fun acceptFriendRequest(friendshipId: String) {
    mainHandler.post { vm.acceptFriendRequest(friendshipId) }
  }

  @JavascriptInterface
  fun removeFriendship(friendshipId: String) {
    mainHandler.post { vm.removeFriendship(friendshipId) }
  }

  @JavascriptInterface
  fun joinRoom(gameId: String, gameTitle: String, serverName: String, avatarJson: String) {
    mainHandler.post {
      vm.joinRoom(gameId, gameTitle, serverName, avatarJson) { roomId ->
        onEvaluateJs("window.onRoomJoined && window.onRoomJoined(${JSONObject.quote(roomId)});")
      }
    }
  }

  @JavascriptInterface
  fun updateRoomAvatar(roomId: String, payloadJson: String) {
    mainHandler.post { vm.updateRoomAvatar(roomId, payloadJson) }
  }

  @JavascriptInterface
  fun leaveRoom(roomId: String) {
    mainHandler.post { vm.leaveRoom(roomId) }
  }

  @JavascriptInterface
  fun sendRoomChat(roomId: String, senderName: String, text: String, ownerTag: Boolean) {
    mainHandler.post { vm.sendRoomChat(roomId, senderName, text, ownerTag) }
  }

  @JavascriptInterface
  fun publishCommunityGame(gameJson: String) {
    mainHandler.post { vm.publishCommunityGame(gameJson) }
  }

  @JavascriptInterface
  fun signOut() {
    mainHandler.post { onSignOut() }
  }
}
