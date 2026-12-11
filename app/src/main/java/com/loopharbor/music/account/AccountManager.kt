package com.loopharbor.music.account

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.local.CachedTrackDao
import com.loopharbor.music.data.local.GUEST_OWNER_ID
import com.loopharbor.music.data.local.ListeningEventEntity
import com.loopharbor.music.data.local.ListeningHistoryDao
import com.loopharbor.music.data.local.PlaylistDao
import com.loopharbor.music.data.local.toDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class AccountManager(
    context: Context,
    private val playlistDao: PlaylistDao,
    private val listeningHistoryDao: ListeningHistoryDao,
    private val cachedTrackDao: CachedTrackDao,
    private val onBeforeAccountSwitch: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = appContext.getSharedPreferences("mixpocket_account_prefs", Context.MODE_PRIVATE)

    val isFirebaseConfigured: Boolean = FirebaseApp.getApps(appContext).isNotEmpty() ||
        runCatching { FirebaseApp.initializeApp(appContext) != null }.getOrDefault(false)

    private val auth: FirebaseAuth? = if (isFirebaseConfigured) {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    } else {
        null
    }

    val syncManager = FirestoreSyncManager(
        firestoreProvider = {
            if (isFirebaseConfigured) runCatching { FirebaseFirestore.getInstance() }.getOrNull() else null
        },
        playlistDao = playlistDao,
        listeningHistoryDao = listeningHistoryDao,
        cachedTrackDao = cachedTrackDao,
        scope = scope,
    )

    private val _accountState = MutableStateFlow(
        AccountState(
            isFirebaseConfigured = isFirebaseConfigured,
            currentUser = auth?.currentUser?.toAuthUser(),
            ownerId = auth?.currentUser?.uid ?: GUEST_OWNER_ID,
        )
    )
    val accountState: StateFlow<AccountState> = _accountState.asStateFlow()

    val currentOwnerId: StateFlow<String> = _accountState
        .map { it.ownerId }
        .stateIn(scope, SharingStarted.Eagerly, _accountState.value.ownerId)

    init {
        auth?.addAuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser?.toAuthUser()
            handleUserChanged(user)
        }
        auth?.currentUser?.toAuthUser()?.let { existing ->
            handleUserChanged(existing)
        }
    }

    private fun handleUserChanged(newUser: AuthUser?) {
        val prevUid = _accountState.value.currentUser?.uid
        val nextUid = newUser?.uid

        if (prevUid != nextUid) {
            syncManager.detach()
            onBeforeAccountSwitch()
        }

        if (newUser == null) {
            _accountState.update {
                it.copy(
                    currentUser = null,
                    ownerId = GUEST_OWNER_ID,
                    profileSyncPending = false,
                    showGuestImportPrompt = false,
                    isSyncing = false,
                    lastSyncError = null,
                )
            }
            return
        }

        _accountState.update {
            it.copy(
                currentUser = newUser,
                ownerId = newUser.uid,
                isSyncing = true,
            )
        }

        scope.launch {
            val profileOk = withContext(Dispatchers.IO) {
                syncManager.ensureUserProfile(newUser.uid, newUser.displayName)
            }
            val shouldOfferImport = withContext(Dispatchers.IO) {
                checkShouldOfferGuestImport(newUser.uid)
            }
            syncManager.attachListeners(newUser.uid) { err ->
                _accountState.update { it.copy(lastSyncError = err, isSyncing = false) }
            }
            _accountState.update {
                it.copy(
                    profileSyncPending = !profileOk,
                    showGuestImportPrompt = shouldOfferImport,
                    isSyncing = false,
                )
            }
        }
    }

    private suspend fun checkShouldOfferGuestImport(uid: String): Boolean {
        if (prefs.getBoolean(guestImportKey(uid), false)) return false
        val guestPlaylists = playlistDao.countPlaylists(GUEST_OWNER_ID)
        val guestEvents = listeningHistoryDao.countEvents(GUEST_OWNER_ID)
        return guestPlaylists > 0 || guestEvents > 0
    }

    suspend fun signUp(displayName: String, email: String, password: String): AuthActionResult {
        val firebaseAuth = auth ?: return AuthActionResult.Error(
            "Firebase is not configured. Add app/google-services.json to enable accounts."
        )
        return try {
            val result = firebaseAuth.createUserWithEmailAndPassword(email.trim(), password).await()
            val firebaseUser = result.user ?: return AuthActionResult.Error("Account creation failed.")

            val profileUpdate = UserProfileChangeRequest.Builder()
                .setDisplayName(displayName.trim())
                .build()
            runCatching { firebaseUser.updateProfile(profileUpdate).await() }

            val profileOk = withContext(Dispatchers.IO) {
                syncManager.ensureUserProfile(firebaseUser.uid, displayName.trim())
            }
            _accountState.update {
                it.copy(
                    currentUser = firebaseUser.toAuthUser(overrideName = displayName.trim()),
                    ownerId = firebaseUser.uid,
                    profileSyncPending = !profileOk,
                )
            }
            AuthActionResult.Success
        } catch (e: Exception) {
            AuthActionResult.Error(e.localizedMessage ?: "Unable to create account.")
        }
    }

    suspend fun logIn(email: String, password: String): AuthActionResult {
        val firebaseAuth = auth ?: return AuthActionResult.Error(
            "Firebase is not configured. Add app/google-services.json to enable accounts."
        )
        return try {
            firebaseAuth.signInWithEmailAndPassword(email.trim(), password).await()
            AuthActionResult.Success
        } catch (e: Exception) {
            AuthActionResult.Error(e.localizedMessage ?: "Unable to sign in.")
        }
    }

    suspend fun sendPasswordReset(email: String): AuthActionResult {
        val firebaseAuth = auth ?: return AuthActionResult.Error(
            "Firebase is not configured. Add app/google-services.json to enable password reset."
        )
        return try {
            firebaseAuth.sendPasswordResetEmail(email.trim()).await()
            AuthActionResult.Success
        } catch (e: Exception) {
            AuthActionResult.Error(e.localizedMessage ?: "Unable to send reset email.")
        }
    }

    fun signOut() {
        syncManager.detach()
        onBeforeAccountSwitch()
        auth?.signOut()
        _accountState.update {
            it.copy(
                currentUser = null,
                ownerId = GUEST_OWNER_ID,
                profileSyncPending = false,
                showGuestImportPrompt = false,
                isSyncing = false,
                lastSyncError = null,
            )
        }
    }

    fun retryProfileSync() {
        val user = _accountState.value.currentUser ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                syncManager.ensureUserProfile(user.uid, user.displayName)
            }
            _accountState.update { it.copy(profileSyncPending = !ok) }
        }
    }

    suspend fun importGuestDataToCurrentAccount(): Int {
        val uid = _accountState.value.currentUser?.uid ?: return 0
        return withContext(Dispatchers.IO) {
            val guestPlaylists = playlistDao.getPlaylistsForOwnerOnce(GUEST_OWNER_ID)
            val guestEvents = listeningHistoryDao.getEventsForOwnerOnce(GUEST_OWNER_ID)

            var importedCount = 0
            for (gp in guestPlaylists) {
                val importSyncId = "guest_import_${gp.syncId}"
                val refs = playlistDao.getPlaylistTrackRefsOnce(gp.id)
                val trackPairs = refs.map { it.trackId to it.position }
                playlistDao.upsertSyncedPlaylist(
                    ownerId = uid,
                    syncId = importSyncId,
                    name = gp.name,
                    createdAt = gp.createdAt,
                    trackRefs = trackPairs,
                )
                val savedPlaylist = playlistDao.getPlaylistBySyncId(uid, importSyncId)
                if (savedPlaylist != null) {
                    val tracks = refs.mapNotNull { ref ->
                        CatalogRepository.getTrackById(ref.trackId)
                            ?: cachedTrackDao.getById(ref.trackId)?.toDomain()
                    }
                    syncManager.pushPlaylist(uid, savedPlaylist, tracks)
                }
                importedCount++
            }

            for (ev in guestEvents) {
                val importEventSyncId = "guest_import_${ev.syncId}"
                val newEvent = ListeningEventEntity(
                    ownerId = uid,
                    syncId = importEventSyncId,
                    trackId = ev.trackId,
                    genre = ev.genre,
                    playedAt = ev.playedAt,
                )
                listeningHistoryDao.insertEvent(newEvent)
                syncManager.pushListeningEvent(uid, newEvent)
            }

            prefs.edit().putBoolean(guestImportKey(uid), true).apply()
            _accountState.update { it.copy(showGuestImportPrompt = false) }
            importedCount
        }
    }

    fun skipGuestImport() {
        val uid = _accountState.value.currentUser?.uid ?: return
        prefs.edit().putBoolean(guestImportKey(uid), true).apply()
        _accountState.update { it.copy(showGuestImportPrompt = false) }
    }

    private fun guestImportKey(uid: String) = "guest_import_handled_$uid"

    private fun FirebaseUser.toAuthUser(overrideName: String? = null): AuthUser {
        return AuthUser(
            uid = uid,
            email = email.orEmpty(),
            displayName = overrideName ?: displayName.orEmpty().ifBlank { email?.substringBefore('@') ?: "Listener" },
        )
    }
}
