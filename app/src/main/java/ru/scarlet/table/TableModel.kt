package ru.scarlet.table

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import android.util.AtomicFile
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
private val personalStorage = Dispatchers.IO.limitedParallelism(1)

private class AndroidSave(context: Context) : SaveFile {
    private val file = AtomicFile(File(context.filesDir, "personal.json"))
    override fun read(): String? = try { file.readFully().decodeToString() } catch (_: FileNotFoundException) { null }
    override fun write(value: String) {
        val stream = file.startWrite()
        try {
            stream.write(value.encodeToByteArray())
            stream.fd.sync()
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        file.finishWrite(stream)
        if (file.readFully().decodeToString() != value) throw IOException("Сохранение не подтверждено")
    }
}

class TableModel(application: Application) : AndroidViewModel(application) {
    private class PendingAction(val request: Request, val onAccepted: () -> Unit)

    private var personal: Personal? = null
    private val prefs = application.getSharedPreferences("lan", Context.MODE_PRIVATE)
    private val exchange = Mutex()
    private var roomJob: Job? = null
    private var host: Tournament? = null
    private var server: RoomServer? = null
    private var closingServer: RoomServer? = null
    private var hostDiscoveryLock: WifiManager.MulticastLock? = null
    private var client: RoomClient? = null
    private var token = ""
    private var pending: PendingAction? = null
    private var serverOffset = 0L
    private var generation = 0

    internal val session = Session()
    var options by mutableStateOf(runCatching {
        kotlinx.serialization.json.Json.decodeFromString<Preferences>(prefs.getString("options", null) ?: "{}")
    }.getOrDefault(Preferences()))
        private set

    fun setPreferences(next: Preferences) {
        options = next
        prefs.edit { putString("options", kotlinx.serialization.json.Json.encodeToString(Preferences.serializer(), next)) }
    }

    fun canStart(): Boolean {
        if (!session.blocked(options,android.os.SystemClock.elapsedRealtime())) return true
        session.notice = "Лимит сессии достигнут. Сделайте перерыв. Таймер можно сбросить в настройках."
        return false
    }

    fun transfer(uri: android.net.Uri, importing: Boolean, done: () -> Unit) {
        if (loadingProfile || savingPersonal) return
        if (profileLoadError && importing) {
            // Recovery is available only after the explicit replace confirmation.
            savingPersonal = true
            viewModelScope.launch {
                try {
                    val app = getApplication<Application>()
                    val recovered = withContext(personalStorage) {
                        val file = AndroidSave(app)
                        val store = Personal(object : SaveFile by file {
                            override fun read(): String? = null
                        })
                        transferBackup(app, store, uri, true)
                        store
                    }
                    personal = recovered
                    profile = recovered.state
                    profileLoadError = false
                    done()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    issue(e)
                } finally {
                    savingPersonal = false
                }
            }
        } else transact(done) { transferBackup(getApplication<Application>(), it, uri, importing) }
    }

    fun improve(kind: String, index: Int) = transact { it.improve(kind, index) }

    var avatar by mutableStateOf(prefs.getInt("avatar",0))
        private set
    fun setAvatarIndex(index: Int) {
        avatar = index
        prefs.edit { putInt("avatar",index) }
    }

    fun submitExtra(request: Request) {
        val extra = request.extra
        if ((request.poker?.kind == "sit" || extra?.kind in setOf("shared-bet","duel-offer") ||
            (extra?.kind == "duel-answer" && extra.enabled)) && !canStart()) return
        submitRoomAction(request) {}
    }

    var liteMode by mutableStateOf(prefs.getBoolean("lite", false))
        private set
    var favorites by mutableStateOf(prefs.getStringSet("favorites", emptySet()).orEmpty().toSet())
        private set

    fun changeLiteMode(enabled: Boolean) {
        liteMode = enabled
        prefs.edit { putBoolean("lite", enabled) }
    }

    fun toggleFavorite(game: Game) {
        favorites = if (game.name in favorites) favorites - game.name else favorites + game.name
        prefs.edit { putStringSet("favorites", favorites) }
    }

    private val practiceGames = Games()
    var practice by mutableStateOf(Wallet("10000"))
        private set
    var practicing by mutableStateOf(false)
        private set

    fun resetPractice() {
        if (!practicing) practice = Wallet("10000")
    }

    fun updatePractice(move: Move? = null) {
        if (practicing) return
        val time = System.currentTimeMillis()
        if (move == null && practice.round(Game.CRASH)?.let { flightSettles(it, time) } != true) return
        val before = practice
        practicing = true
        viewModelScope.launch {
            try {
                practice = withContext(Dispatchers.Default) {
                    if (move == null) practiceGames.tick(before, time) else practiceGames.play(before, move, time)
                }
            } catch (e: IllegalArgumentException) {
                issue(e)
            } finally {
                practicing = false
            }
        }
    }

    var profile by mutableStateOf(PersonalState())
        private set
    var loadingProfile by mutableStateOf(true)
        private set
    var profileLoadError by mutableStateOf(false)
        private set
    var match by mutableStateOf<MatchView?>(null)
        private set
    var rooms by mutableStateOf<List<FoundRoom>>(emptyList())
        private set
    var addresses by mutableStateOf<List<String>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var connecting by mutableStateOf(false)
        private set
    var awaiting by mutableStateOf(false)
        private set
    var configuringRoom by mutableStateOf(false)
        private set
    var savingPersonal by mutableStateOf(false)
        private set
    var disconnected by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    val hosting get() = host != null
    val lastIp: String get() = prefs.getString("last_ip", "").orEmpty()
    val lastName: String get() = prefs.getString("last_name", "").orEmpty()
    val tournamentTime get() = monotonic() + serverOffset

    init { loadProfile() }

    fun retryProfileLoad() {
        if (profileLoadError && !savingPersonal && !loadingProfile) loadProfile()
    }

    private fun loadProfile() {
        loadingProfile = true
        profileLoadError = false
        viewModelScope.launch {
            try {
                val loaded = withContext(personalStorage) { Personal(AndroidSave(getApplication())) }
                personal = loaded
                profile = withContext(personalStorage) { loaded.refreshDaily() }
                refreshPersonal()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                profileLoadError = true
            } finally {
                loadingProfile = false
            }
        }
    }

    fun clearError() { error = null }
    private fun issue(e: Exception) { error = e.message ?: "Действие не выполнено" }
    private fun transact(onSaved: () -> Unit = {}, block: (Personal) -> PersonalState) {
        val store = personal ?: return
        if (savingPersonal) return
        savingPersonal = true
        viewModelScope.launch {
            try {
                profile = withContext(personalStorage) { block(store) }
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                issue(e)
            } finally {
                savingPersonal = false
            }
        }
    }

    fun refreshPersonal() {
        val round = profile.wallet.round(Game.CRASH) ?: return
        val now = System.currentTimeMillis()
        if (flightSettles(round, now)) transact { it.tick(now) }
    }

    fun startRise() = transact { it.startRise() }
    fun abandonRise() = transact { it.abandonRise() }
    fun playRise(move: Move) {
        val pressedAt = System.currentTimeMillis()
        transact { it.playRise(move, pressedAt) }
    }
    fun refreshRise() {
        val round = profile.rise.wallet.round(Game.CRASH) ?: return
        val now = System.currentTimeMillis()
        if (profile.rise.status == "active" && flightSettles(round, now)) transact { it.tickRise(now) }
    }

    fun refreshDailyMissions() = transact { it.refreshDaily() }

    fun claimAll() = transact { it.claimAll() }

    fun claimMission(id: String) = transact { it.claimMission(id) }

    fun topUp(amount: String, onSaved: () -> Unit = {}) =
        transact(onSaved) { it.topUp(amount) }

    fun borrow(amount: String, onSaved: () -> Unit) =
        transact(onSaved) { it.borrow(amount, System.currentTimeMillis()) }

    fun pay(slot: Int, amount: String?, onSaved: () -> Unit = {}) =
        transact(onSaved) { it.repay(slot, amount, System.currentTimeMillis()) }

    fun play(tournament: Boolean, move: Move) {
        if (!tournament) {
            val pressedAt = System.currentTimeMillis()
            transact { it.play(move, pressedAt) }
            return
        }
        submitRoomAction(Request("move", move = move)) {}
    }

    fun borrowInRoom(amount: String, onSaved: () -> Unit) =
        submitRoomAction(Request("credit", credit = CreditAction(amount = amount)), onSaved)

    fun payInRoom(slot: Int, amount: String?, onSaved: () -> Unit = {}) =
        submitRoomAction(Request("credit", credit = CreditAction(amount, slot)), onSaved)

    private fun submitRoomAction(request: Request, onAccepted: () -> Unit) {
        val current = match ?: return
        if (awaiting || disconnected || (current.phase != "active" && !(current.phase == "lobby" && request.op == "extra"))) return
        pending = PendingAction(request.copy(token = token, sequence = current.next), onAccepted)
        awaiting = true
        val id = generation
        viewModelScope.launch { refreshRoom(id) }
    }

    private fun discoveryLock(): WifiManager.MulticastLock? = runCatching {
        val wifi = getApplication<Application>().getSystemService(WifiManager::class.java)
        wifi?.createMulticastLock("scarlet-room-discovery")?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }.getOrNull()

    fun retryConnection() {
        val id = generation
        viewModelScope.launch { refreshRoom(id) }
    }

    fun discover() {
        if (searching) return
        searching = true
        viewModelScope.launch {
            try {
                rooms = withContext(Dispatchers.IO) {
                    val lock = discoveryLock()
                    try { findRooms() } finally { runCatching { lock?.release() } }
                }
            }
            catch (e: IOException) { issue(e) }
            finally { searching = false }
        }
    }

    fun create(name: String) {
        if (connecting || match != null) return
        connecting = true
        val id = generation
        val previous = closingServer
        closingServer = null
        viewModelScope.launch {
            var opened: RoomServer? = null
            var lock: WifiManager.MulticastLock? = null
            try {
                val created = Tournament(name).also { it.setHostAvatar(avatar) }
                val ips = withContext(Dispatchers.IO) {
                    previous?.close()
                    opened = RoomServer(created)
                    lock = discoveryLock()
                    localAddresses()
                }
                if (generation != id) return@launch
                val view = checkNotNull(created.handle(Request("poll", token = created.hostToken)).view)
                prefs.edit { putString("last_name", view.name) }
                server = opened
                hostDiscoveryLock = lock
                opened = null
                lock = null
                host = created
                token = created.hostToken
                addresses = ips
                accept(view)
                watch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == id) issue(e)
            } finally {
                opened?.close()
                runCatching { lock?.release() }
                if (generation == id) connecting = false
            }
        }
    }

    fun join(address: String, name: String) {
        if (connecting || match != null) return
        val ip = address.trim()
        if (ip.split('.').size != 4 || ip.split('.').any { (it.toIntOrNull() ?: -1) !in 0..255 || it.any { c -> c !in '0'..'9' } }) {
            error = "Введите IPv4-адрес ведущего"
            return
        }
        val key = "seat:$ip"
        val identity = prefs.getString(key, null) ?: UUID.randomUUID().toString().also {
            prefs.edit { putString(key, it) }
        }
        val remote = RoomClient(ip)
        connecting = true
        val id = generation
        viewModelScope.launch {
            try {
                val reply = withContext(Dispatchers.IO) { remote.call(Request(JOIN_ROOM, name, identity, avatar = avatar)) }
                if (id != generation) return@launch
                val view = reply.view
                if (view == null) {
                    error = when (reply.error) {
                        "Место игрока в этой комнате не найдено", "Неизвестное действие комнаты" ->
                            "Для LAN обновите приложение до версии 4.0 на обоих устройствах"
                        else -> reply.error ?: "Не удалось присоединиться"
                    }
                    return@launch
                }
                client = remote
                token = identity
                prefs.edit { putString("last_ip", ip).putString("last_name", view.name) }
                accept(view)
                watch()
            } catch (e: IOException) { if (id == generation) error = "Ведущий недоступен по адресу $ip" }
            catch (e: IllegalArgumentException) { if (id == generation) issue(e) }
            finally { if (id == generation) connecting = false }
        }
    }

    fun configure(minutes: String, chips: String, startMatch: Boolean = false) {
        val authority = host ?: return
        if (configuringRoom) return
        val id = generation
        configuringRoom = true
        viewModelScope.launch {
            try {
                exchange.withLock {
                    if (id != generation) return@withLock
                    val view = withContext(Dispatchers.IO) {
                        authority.configure(requireNotNull(minutes.toIntOrNull()) { "Введите длительность в минутах" }, chips)
                        if (startMatch) authority.start()
                        else checkNotNull(authority.handle(Request("poll", token = authority.hostToken)).view)
                    }
                    if (id == generation) accept(view)
                }
            } catch (e: IllegalArgumentException) {
                if (id == generation) issue(e)
            } finally {
                if (id == generation) configuringRoom = false
            }
        }
    }

    private fun accept(view: MatchView) {
        val prior = match
        if (prior != null && prior.room != view.room) {
            disconnected = true
            return
        }
        serverOffset = view.serverTime - monotonic()
        match = view
        disconnected = false
    }

    private fun watch() {
        roomJob?.cancel()
        val id = generation
        roomJob = viewModelScope.launch {
            while (isActive && match?.phase !in listOf("ended", "cancelled")) {
                refreshRoom(id)
                val shared = match?.extras?.shared
                delay(if (match?.wallet?.round(Game.CRASH) != null ||
                    (shared?.game == Game.CRASH && shared.status in setOf("betting","running"))) 220 else 700)
            }
        }
    }

    private suspend fun refreshRoom(id: Int) = exchange.withLock {
        if (id != generation || match == null) return@withLock
        val action = pending
        val request = action?.request ?: Request("poll", token = token)
        val authority = host
        val remote = client
        try {
            val reply = withContext(Dispatchers.IO) {
                authority?.handle(request) ?: checkNotNull(remote).call(request)
            }
            if (id != generation) return@withLock
            val view = reply.view
            if (view == null || view.room != match?.room) {
                leave()
                error = reply.error ?: "Комната закрылась. Найдите её снова."
                return@withLock
            }
            accept(view)
            // A server reply is final for this request, even when it rejects its sequence.
            if (action != null) {
                pending = null
                awaiting = false
                error = reply.error
                if (reply.error == null) action.onAccepted()
            }
        } catch (_: IOException) { if (id == generation) disconnected = true }
        catch (_: IllegalArgumentException) { if (id == generation) disconnected = true }
    }

    fun leave() {
        generation++
        roomJob?.cancel()
        roomJob = null
        val remote = client
        val identity = token
        if (remote != null && match?.phase == "lobby") viewModelScope.launch(Dispatchers.IO) {
            runCatching { remote.call(Request("leave", token = identity)) }
        }
        runCatching { hostDiscoveryLock?.release() }
        hostDiscoveryLock = null
        closingServer?.close()
        closingServer = server
        server?.cancelWithNotice()
        host = null
        server = null
        client = null
        pending = null
        match = null
        token = ""
        awaiting = false
        configuringRoom = false
        disconnected = false
        connecting = false
    }

    override fun onCleared() {
        runCatching { hostDiscoveryLock?.release() }
        server?.cancelWithNotice()
        super.onCleared()
    }

    private fun monotonic() = System.nanoTime() / 1_000_000
}
