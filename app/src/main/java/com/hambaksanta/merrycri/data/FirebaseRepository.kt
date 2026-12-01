// data/FirebaseRepository.kt
package com.hambaksanta.merrycri.data

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import com.hambaksanta.merrycri.data.model.FriendProfile
import com.hambaksanta.merrycri.data.model.Letter
import com.hambaksanta.merrycri.data.model.Ornament
import com.hambaksanta.merrycri.data.model.Score
import com.hambaksanta.merrycri.data.model.UserProfile
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** v2 Firebase 진입점. 화면은 이 클래스의 공개 함수로만 DB를 사용한다. 담당: B */
class FirebaseRepository(context: Context) {
    val isAvailable: Boolean = FirebaseApp.getApps(context).isNotEmpty()

    private val _authState = MutableStateFlow<AuthState>(
        if (isAvailable) AuthState.Loading else AuthState.Offline,
    )
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    var uid: String? = null
        private set

    fun signIn(onDone: (Boolean) -> Unit = {}) {
        if (!isAvailable) {
            _authState.value = AuthState.Offline
            onDone(false)
            return
        }

        val auth = FirebaseAuth.getInstance()
        auth.currentUser?.let { user ->
            uid = user.uid
            _authState.value = AuthState.SignedIn
            onDone(true)
            return
        }

        _authState.value = AuthState.Loading
        auth.signInAnonymously().addOnCompleteListener { task ->
            uid = auth.currentUser?.uid
            val success = task.isSuccessful && uid != null
            _authState.value = if (success) AuthState.SignedIn else AuthState.Error
            if (!success) Log.w(TAG, "anonymous sign-in failed", task.exception)
            onDone(success)
        }
    }

    /** 로그인한 사용자의 프로필을 읽는다. 아직 생성 전이면 null이다. */
    suspend fun getCurrentUser(): UserProfile? {
        val userId = requireUid()
        val snapshot = requireDatabase().child(USERS).child(userId).get().awaitResult()
        return snapshot.toUserProfile()
    }

    /** 로그인한 사용자의 표시 이름을 변경한다. */
    suspend fun updateNickname(nickname: String): String {
        val cleaned = nickname.trim()
        require(cleaned.length in 1..12) { "nickname must be 1..12 characters" }
        requireDatabase().child(USERS).child(requireUid()).child("nickname")
            .setValue(cleaned).awaitResult()
        return cleaned
    }

    /**
     * [A] 설정 화면 '트리 삭제하기'. 내 트리(장식·편지·점수), 친구 관계(양쪽), 프로필·친구 코드를 한 번에 지운다.
     * 친구 트리에 남긴 내 장식·편지·점수는 그대로 둔다.
     * 서버 규칙: 같은 업데이트에서 users/{내 uid}도 지울 때만 나머지 삭제가 허용된다 (merrycri-server feat/delete-tree).
     */
    suspend fun deleteMyTree() {
        val userId = requireUid()
        val root = requireDatabase()
        val friendCode = root.child(USERS).child(userId).child("friendCode").get().awaitResult()
            .getValue(String::class.java)
        val friendIds = root.child(FRIENDS).child(userId).get().awaitResult().children.mapNotNull { it.key }
        val paths = mutableMapOf<String, Any?>(
            "$USERS/$userId" to null,
            "$ORNAMENTS/$userId" to null,
            "$LETTERS/$userId" to null,
            "$SCORES/$userId" to null,
            "$FRIENDS/$userId" to null,
        )
        if (friendCode != null) paths["$FRIEND_CODES/$friendCode"] = null
        friendIds.forEach { friendId -> paths["$FRIENDS/$friendId/$userId"] = null }
        // [A] 편지별 장식 기록: 서버 규칙이 있어 읽힐 때만 같이 지운다 (규칙 배포 전에는 이 경로 때문에 삭제 전체가 막히지 않게)
        val hasLog = runCatching { root.child(ORNAMENT_LOG).child(userId).get().awaitResult().exists() }.getOrDefault(false)
        if (hasLog) paths["$ORNAMENT_LOG/$userId"] = null
        root.updateChildren(paths).awaitResult()
    }

    /**
     * [C] 설정 화면 '계정 삭제'. deleteMyTree()와 같은 범위로 서버의 내 정보를 지우고,
     * 추가로 인증 세션도 새로 발급받아 완전히 새 uid로 바꾼다 (같은 uid로는 '새 사람'이 될 수 없다).
     * 내가 친구 트리에 남긴 장식·편지·점수는(그 데이터는 친구의 uid 아래 있으므로) 그대로 남는다.
     */
    suspend fun deleteAccountAndStartFresh() {
        deleteMyTree()
        val auth = FirebaseAuth.getInstance()
        auth.signOut()
        uid = null
        _authState.value = AuthState.Loading
        val result = auth.signInAnonymously().awaitResult()
        uid = result.user?.uid
        _authState.value = if (uid != null) AuthState.SignedIn else AuthState.Error
    }

    /** 친구 코드를 트랜잭션으로 선점한 뒤 사용자 프로필을 생성한다. */
    suspend fun createUser(nickname: String): UserProfile {
        val cleanNickname = nickname.trim()
        require(cleanNickname.isNotEmpty()) { "nickname must not be blank" }
        getCurrentUser()?.let { return it }

        val userId = requireUid()
        val root = requireDatabase()
        repeat(MAX_CODE_ATTEMPTS) {
            val code = generateFriendCode()
            if (!reserveFriendCode(root, userId, code)) return@repeat

            return try {
                val userRef = root.child(USERS).child(userId)
                userRef.setValue(
                    mapOf(
                        "nickname" to cleanNickname,
                        "friendCode" to code,
                        "createdAt" to ServerValue.TIMESTAMP,
                    ),
                ).awaitResult()
                requireNotNull(userRef.get().awaitResult().toUserProfile())
            } catch (error: Throwable) {
                runCatching { root.child(FRIEND_CODES).child(code).removeValue().awaitResult() }
                throw error
            }
        }
        throw IllegalStateException("친구 코드를 발급하지 못했습니다.")
    }

    /**
     * 친구 코드로 수신자를 찾아 편지와 트리 장식을 한 번에 저장한다.
     * 트리 단계용 편지 수는 ornaments/{recipientUid}의 자식 개수로 계산한다.
     */
    /**
     * [font]·[postcard]: 쓴 사람이 고른 글씨체·엽서 ([A] 엽서 꾸미기). 서버 규칙이 아직 이 두 항목을 모르면
     * 쓰기가 거절되므로, 그때는 두 항목을 빼고 한 번 더 보낸다 (편지는 꼭 전해지게).
     */
    suspend fun sendLetter(
        recipientFriendCode: String,
        content: String,
        ornamentType: String,
        font: String? = null,
        postcard: String? = null,
    ) {
        val code = recipientFriendCode.trim().uppercase(Locale.ROOT)
        require(code.length == FRIEND_CODE_LENGTH) { "friend code must be 6 characters" }
        val cleanContent = content.trim()
        require(cleanContent.isNotEmpty() && cleanContent.length <= MAX_LETTER_LENGTH) {
            "letter must be 1..300 characters"
        }
        val cleanOrnamentType = ornamentType.trim().lowercase(Locale.ROOT)
        require(cleanOrnamentType in ORNAMENT_TYPES) { "unsupported ornament type" }

        val senderUid = requireUid()
        val root = requireDatabase()
        val recipientUid = root.child(FRIEND_CODES).child(code).get().awaitResult()
            .getValue(String::class.java)
            ?: throw NoSuchElementException("friend code not found")
        require(recipientUid != senderUid) { "cannot send a letter to self" }

        val sender = getCurrentUser() ?: throw IllegalStateException("user profile not found")
        val recipientOrnaments = root.child(ORNAMENTS).child(recipientUid).get().awaitResult()
        // 편지 장식은 친구당 한 자리(senderUid가 키)라서, 그 createdAt이 '이 친구에게 마지막으로 편지를
        // 쓴 시각'이다. 편지는 친구당 하루 한 통으로 제한한다(한국 시간 기준 자정에 초기화).
        val myLastSentAt = recipientOrnaments.child(senderUid).child("createdAt").getValue(Long::class.java)
        if (myLastSentAt != null && isSameDaySeoul(myLastSentAt)) {
            throw AlreadySentTodayException()
        }
        // 전에 이 친구에게 쓴 적이 있으면 장식을 덮어쓰므로, 트리에서 자리가 바뀌지 않게 원래 slot을 그대로 쓴다.
        val mySlot = recipientOrnaments.child(senderUid).child("slot").getValue(Long::class.java)?.toInt()
        val slot = mySlot?.coerceIn(0, MAX_ORNAMENT_SLOT)
            ?: recipientOrnaments.childrenCount.toInt().coerceAtMost(MAX_ORNAMENT_SLOT)
        val letterId = root.child(LETTERS).child(recipientUid).push().key
            ?: throw IllegalStateException("letter id creation failed")

        val letter = mutableMapOf<String, Any>(
            "senderUid" to senderUid,
            "senderNickname" to sender.nickname,
            "content" to cleanContent,
            "ornamentType" to cleanOrnamentType,
            "createdAt" to ServerValue.TIMESTAMP,
            "opened" to false,
        )
        val decorations = buildMap {
            font?.takeIf { it in LETTER_FONTS }?.let { put("font", it) }
            postcard?.takeIf { it in POSTCARD_STYLES }?.let { put("postcard", it) }
        }
        // [A] 편지 한 통마다 트리 장식 하나 (ornamentLog). 같은 친구가 매일 써도 장식이 하나씩 늘어난다
        val logEntry = mapOf(
            "writerUid" to senderUid,
            "type" to cleanOrnamentType,
            "createdAt" to ServerValue.TIMESTAMP,
        )
        fun update(fields: Map<String, Any>, withLog: Boolean) = root.updateChildren(
            buildMap<String, Any> {
                put("$LETTERS/$recipientUid/$letterId", fields)
                put(
                    "$ORNAMENTS/$recipientUid/$senderUid",
                    mapOf(
                        "type" to cleanOrnamentType,
                        "slot" to slot,
                        "createdAt" to ServerValue.TIMESTAMP,
                    ),
                )
                if (withLog) put("$ORNAMENT_LOG/$recipientUid/$letterId", logEntry)
            },
        )
        fun Exception.isDenied() =
            generateSequence<Throwable>(this) { it.cause }.any { it.message?.contains("ermission denied") == true }
        // 서버 규칙이 아직 새 항목(편지별 장식·글씨체·엽서)을 모르면 거절되므로, 하나씩 빼고 다시 보낸다 (편지는 꼭 전해지게)
        val attempts = listOf(
            letter + decorations to true,
            letter + decorations to false,
            letter.toMap() to false,
        ).distinct()
        var lastError: Exception? = null
        for ((fields, withLog) in attempts) {
            try {
                update(fields, withLog).awaitResult()
                return
            } catch (e: Exception) {
                if (!e.isDenied()) throw e
                Log.w(TAG, "letter rejected by rules (log=$withLog, fields=${fields.keys}); retrying with less", e)
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("letter rejected")
    }

    /** 공개일 이후 로그인 사용자가 받은 편지를 최신순으로 읽는다. */
    suspend fun getReceivedLetters(): List<Letter> {
        val snapshot = requireDatabase().child(LETTERS).child(requireUid()).get().awaitResult()
        return snapshot.children.mapNotNull { it.toLetter() }.sortedByDescending { it.createdAt }
    }

    /** 수신자가 편지를 열었음을 저장한다. */
    suspend fun markLetterOpened(letterId: String) {
        require(letterId.isNotBlank()) { "letter id must not be blank" }
        requireDatabase().child(LETTERS).child(requireUid()).child(letterId).child("opened")
            .setValue(true).awaitResult()
    }

    /** uid로 사용자 정보를 읽는다. 존재하지 않는 uid면 null이다. */
    suspend fun getUser(userId: String): UserProfile? =
        requireDatabase().child(USERS).child(userId).get().awaitResult().toUserProfile()

    /** 친구 코드로 사용자를 찾아 양쪽 친구 목록을 한 번에 저장한다. */
    suspend fun addFriendByCode(friendCode: String): FriendProfile {
        val code = friendCode.trim().uppercase(Locale.ROOT)
        require(code.length == FRIEND_CODE_LENGTH) { "friend code must be 6 characters" }

        val userId = requireUid()
        val root = requireDatabase()
        val friendId = root.child(FRIEND_CODES).child(code).get().awaitResult()
            .getValue(String::class.java)
            ?: throw NoSuchElementException("friend code not found")
        require(friendId != userId) { "cannot add self" }
        val friend = getUser(friendId) ?: throw NoSuchElementException("friend not found")

        root.updateChildren(
            mapOf(
                "$FRIENDS/$userId/$friendId" to ServerValue.TIMESTAMP,
                "$FRIENDS/$friendId/$userId" to ServerValue.TIMESTAMP,
            ),
        ).awaitResult()

        val friendedAt = root.child(FRIENDS).child(userId).child(friendId)
            .get().awaitResult().getValue(Long::class.java) ?: 0L
        return FriendProfile(friendId, friend.nickname, friend.friendCode, friendedAt)
    }

    /** 내 친구 목록을 사용자 프로필과 합쳐 실시간으로 전달한다. */
    fun observeFriends(): Flow<List<FriendProfile>> = callbackFlow {
        val userId = requireUid()
        val root = requireDatabase()
        val friendsRef = root.child(FRIENDS).child(userId)
        var mappingJob: Job? = null
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                mappingJob?.cancel()
                mappingJob = launch {
                    runCatching {
                        snapshot.children.mapNotNull { friendSnapshot ->
                            val friendId = friendSnapshot.key ?: return@mapNotNull null
                            val profile = root.child(USERS).child(friendId).get().awaitResult()
                                .toUserProfile() ?: return@mapNotNull null
                            FriendProfile(
                                uid = friendId,
                                nickname = profile.nickname,
                                friendCode = profile.friendCode,
                                friendedAt = friendSnapshot.getValue(Long::class.java) ?: 0L,
                            )
                        }.sortedByDescending { it.friendedAt }
                    }.onSuccess { trySend(it) }
                        .onFailure { error ->
                            // [A] 새 값이 와서 이전 처리를 취소한 것은 실패가 아니다. 친구를 추가하면 서버 시각(TIMESTAMP) 때문에
                            // 값이 짧은 사이 두 번 바뀌는데, 이걸 오류로 닫으면 '불러오지 못했습니다'가 뜨고 목록이 멈춘다
                            if (error !is CancellationException) close(error)
                        }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        friendsRef.addValueEventListener(listener)
        awaitClose {
            mappingJob?.cancel()
            friendsRef.removeEventListener(listener)
        }
    }

    /** 해당 트리에 달린 장식을 실시간으로 전달한다. */
    fun observeOrnaments(ownerUid: String): Flow<List<Ornament>> = observeList(
        requireDatabase().child(ORNAMENTS).child(ownerUid),
    ) { snapshot ->
        val writerUid = snapshot.key ?: return@observeList null
        val type = snapshot.child("type").getValue(String::class.java) ?: return@observeList null
        val slot = snapshot.child("slot").getValue(Long::class.java)?.toInt()
            ?: return@observeList null
        Ornament(
            writerUid = writerUid,
            type = type,
            slot = slot,
            createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: 0L,
        )
    }

    /**
     * [A] 트리에 달린 편지 장식을 '편지 한 통마다 하나'로, 도착한 순서대로 전달한다 (트리 단계·단계별 앨범용).
     * ornamentLog(편지별)와 예전 ornaments(친구당 하나)를 합친다: 편지별 기록이 생기기 전에 쓴 편지는
     * 친구당 마지막 한 통만 남아 있으므로 그것을 한 통으로 센다. 같은 편지는 두 경로의 createdAt이 같아 한 번만 센다.
     * 서버 규칙 배포 전이라 ornamentLog를 못 읽으면 예전 장식만으로 센다.
     */
    fun observeTreeOrnaments(ownerUid: String): Flow<List<Ornament>> {
        val legacy = observeOrnaments(ownerUid)
        val log = observeList(requireDatabase().child(ORNAMENT_LOG).child(ownerUid)) { snapshot ->
            val letterId = snapshot.key ?: return@observeList null
            Ornament(
                writerUid = snapshot.child("writerUid").getValue(String::class.java) ?: return@observeList null,
                type = snapshot.child("type").getValue(String::class.java) ?: return@observeList null,
                slot = 0,
                createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: 0L,
                letterId = letterId,
            )
        }.catch { error ->
            Log.w(TAG, "ornamentLog unavailable; counting legacy ornaments only", error)
            emit(emptyList())
        }
        return combine(legacy, log) { old, perLetter ->
            val logged = perLetter.mapTo(HashSet()) { it.writerUid to it.createdAt }
            (perLetter + old.filter { (it.writerUid to it.createdAt) !in logged })
                .sortedWith(compareBy({ it.createdAt }, { it.letterId.orEmpty() }))
                .mapIndexed { index, ornament -> ornament.copy(slot = index) }
        }
    }

    /**
     * [A] 서버(Realtime Database)와 지금 연결돼 있는지. Firebase가 알려 주는 .info/connected 값을 그대로 흘려보낸다.
     * 앱을 켠 직후에는 잠깐 false였다가 연결되면 true가 된다. Firebase를 못 쓰면 false 한 번.
     */
    fun observeConnected(): Flow<Boolean> = callbackFlow {
        if (!isAvailable) {
            trySend(false)
            awaitClose { }
            return@callbackFlow
        }
        val ref = FirebaseDatabase.getInstance().getReference(".info/connected")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.getValue(Boolean::class.java) == true)
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(false)
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    /** [A] 연결이 끊겼을 때 [다시 시도]: 연결을 한 번 끊었다 다시 붙이고, 로그인이 안 됐으면 다시 로그인한다 */
    fun reconnect() {
        if (!isAvailable) return
        val database = FirebaseDatabase.getInstance()
        database.goOffline()
        database.goOnline()
        if (_authState.value != AuthState.SignedIn) signIn()
    }

    /** 로그인 사용자가 해당 트리에 이미 편지를 썼는지 확인한다. */
    suspend fun hasWrittenLetter(ownerUid: String): Boolean = requireDatabase()
        .child(ORNAMENTS).child(ownerUid).child(requireUid()).get().awaitResult().exists()

    /**
     * 편지를 쓴 트리의 최고점을 기존 점수보다 높을 때만 올린다(트랜잭션 로직은 원래대로).
     * 다만 최고점을 못 깨서 트랜잭션이 abort돼도, 닉네임이 바뀌었으면 "nickname" 필드만
     * 따로 최신화한다. "best"/"updatedAt"은 전혀 건드리지 않아서 서버의 최고점 검증 규칙과
     * 부딪힐 일이 없다. (처음엔 트랜잭션 안에서 매번 best까지 다시 써서 닉네임을 갱신하려
     * 했는데, 그러면 점수가 안 올랐을 때도 서버에 "같은 값으로 best를 다시 쓰는" 요청이
     * 가서 점수 저장 실패가 났다. nickname만 따로 건드리는 걸로 되돌림.)
     */
    suspend fun saveBestScore(ownerUid: String, score: Int): Boolean {
        require(score >= 0) { "score must not be negative" }
        val writerUid = requireUid()
        val nickname = getCurrentUser()?.nickname
            ?: throw IllegalStateException("user profile not found")
        val scoreRef = requireDatabase().child(SCORES).child(ownerUid).child(writerUid)
        val isNewBest = suspendCancellableCoroutine<Boolean> { continuation ->
            scoreRef.runTransaction(
                object : Transaction.Handler {
                    override fun doTransaction(currentData: MutableData): Transaction.Result {
                        val oldBest = currentData.child("best").getValue(Long::class.java)?.toInt() ?: -1
                        if (score <= oldBest) return Transaction.abort()
                        currentData.value = mapOf(
                            "nickname" to nickname,
                            "best" to score,
                            "updatedAt" to ServerValue.TIMESTAMP,
                        )
                        return Transaction.success(currentData)
                    }

                    override fun onComplete(
                        error: DatabaseError?,
                        committed: Boolean,
                        currentData: DataSnapshot?,
                    ) {
                        if (!continuation.isActive) return
                        if (error != null) continuation.resumeWithException(error.toException())
                        else continuation.resume(committed)
                    }
                },
            )
        }
        if (!isNewBest) {
            // best를 못 깼어도 닉네임은 최신으로. 실패해도(네트워크 등) 점수 저장 자체를
            // 막을 이유는 없으니 조용히 무시한다.
            runCatching { scoreRef.child("nickname").setValue(nickname).awaitResult() }
        }
        return isNewBest
    }

    /** 해당 트리의 리더보드를 점수 높은 순서로 실시간 전달한다. */
    fun observeScores(ownerUid: String): Flow<List<Score>> = observeList(
        requireDatabase().child(SCORES).child(ownerUid),
    ) { snapshot ->
        val writerUid = snapshot.key ?: return@observeList null
        Score(
            writerUid = writerUid,
            nickname = snapshot.child("nickname").getValue(String::class.java)
                ?: return@observeList null,
            best = snapshot.child("best").getValue(Long::class.java)?.toInt()
                ?: return@observeList null,
            updatedAt = snapshot.child("updatedAt").getValue(Long::class.java) ?: 0L,
        )
    }.map { scores -> scores.sortedByDescending(Score::best) }

    private suspend fun reserveFriendCode(
        root: DatabaseReference,
        userId: String,
        code: String,
    ): Boolean = suspendCancellableCoroutine { continuation ->
        root.child(FRIEND_CODES).child(code).runTransaction(
            object : Transaction.Handler {
                override fun doTransaction(currentData: MutableData): Transaction.Result {
                    if (currentData.value != null) return Transaction.abort()
                    currentData.value = userId
                    return Transaction.success(currentData)
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?,
                ) {
                    if (!continuation.isActive) return
                    if (error != null) continuation.resumeWithException(error.toException())
                    else continuation.resume(committed)
                }
            },
        )
    }

    private fun requireUid(): String = uid ?: FirebaseAuth.getInstance().currentUser?.uid
        ?: throw IllegalStateException("로그인이 필요합니다.")

    /** epochMillis가 한국 시간(Asia/Seoul) 기준 오늘인지. 편지 하루 한 통 제한에 쓴다. */
    private fun isSameDaySeoul(epochMillis: Long): Boolean {
        val zone = ZoneId.of("Asia/Seoul")
        val day = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        return day == LocalDate.now(zone)
    }

    private fun requireDatabase(): DatabaseReference = if (isAvailable) {
        FirebaseDatabase.getInstance().reference
    } else {
        throw IllegalStateException("Firebase를 사용할 수 없습니다.")
    }

    private fun generateFriendCode(): String = buildString(FRIEND_CODE_LENGTH) {
        repeat(FRIEND_CODE_LENGTH) {
            append(FRIEND_CODE_ALPHABET[random.nextInt(FRIEND_CODE_ALPHABET.length)])
        }
    }

    private fun DataSnapshot.toUserProfile(): UserProfile? {
        if (!exists()) return null
        val nickname = child("nickname").getValue(String::class.java) ?: return null
        val friendCode = child("friendCode").getValue(String::class.java) ?: return null
        val createdAt = child("createdAt").getValue(Long::class.java) ?: 0L
        return UserProfile(nickname, friendCode, createdAt)
    }

    private fun DataSnapshot.toLetter(): Letter? {
        val letterId = key ?: return null
        val senderNickname = child("senderNickname").getValue(String::class.java) ?: return null
        val content = child("content").getValue(String::class.java) ?: return null
        val ornamentType = child("ornamentType").getValue(String::class.java) ?: return null
        return Letter(
            font = child("font").getValue(String::class.java).orEmpty(),
            postcard = child("postcard").getValue(String::class.java).orEmpty(),
            id = letterId,
            // [C] 닉네임 실시간 반영: uid로 현재 닉네임을 다시 찾아 쓴다. 예전 편지는 빈 값일 수 있다.
            senderUid = child("senderUid").getValue(String::class.java).orEmpty(),
            senderNickname = senderNickname,
            content = content,
            ornamentType = ornamentType,
            createdAt = child("createdAt").getValue(Long::class.java) ?: 0L,
            opened = child("opened").getValue(Boolean::class.java) ?: false,
        )
    }

    private fun <T> observeList(
        reference: DatabaseReference,
        mapper: (DataSnapshot) -> T?,
    ): Flow<List<T>> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.children.mapNotNull(mapper))
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        reference.addValueEventListener(listener)
        awaitClose { reference.removeEventListener(listener) }
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
        addOnCompleteListener { task ->
            if (!continuation.isActive) return@addOnCompleteListener
            if (task.isSuccessful) continuation.resume(task.result)
            else continuation.resumeWithException(
                task.exception ?: IllegalStateException("Firebase 요청 실패"),
            )
        }
    }

    private companion object {
        const val TAG = "FirebaseRepository"
        const val USERS = "users"
        const val FRIEND_CODES = "friendCodes"
        const val FRIENDS = "friends"
        const val LETTERS = "letters"
        const val ORNAMENTS = "ornaments"
        const val SCORES = "scores"
        /** [A] 편지 한 통마다 장식 하나 (트리 단계·단계별 앨범) */
        const val ORNAMENT_LOG = "ornamentLog"
        const val FRIEND_CODE_LENGTH = 6
        const val MAX_CODE_ATTEMPTS = 20
        const val MAX_LETTER_LENGTH = 300
        const val MAX_ORNAMENT_SLOT = 14
        const val FRIEND_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val ORNAMENT_TYPES = setOf("bauble", "star", "cane", "snow", "gift", "bell")
        // [A] 편지 엽서 꾸미기 (서버 규칙 letters/$id/font·postcard 와 같은 값)
        val LETTER_FONTS = setOf("younglong", "dujun")
        val POSTCARD_STYLES = setOf("mint", "sky", "butter", "coral", "pink")
        val random = SecureRandom()
    }
}

/** 편지는 친구당 하루 한 통. 이미 오늘 보냈을 때 [FirebaseRepository.sendLetter]가 던진다. 담당: C */
class AlreadySentTodayException : IllegalStateException("already sent a letter to this recipient today")
