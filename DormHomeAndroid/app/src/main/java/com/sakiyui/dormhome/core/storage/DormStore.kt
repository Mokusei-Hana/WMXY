package com.sakiyui.dormhome.core.storage

import android.content.Context
import com.sakiyui.dormhome.core.modules.ModuleRegistry
import com.sakiyui.dormhome.core.network.DoorAction
import com.sakiyui.dormhome.core.network.DoorDevice
import com.sakiyui.dormhome.core.network.ElectricityUsagePoint
import com.sakiyui.dormhome.core.network.OneCardSnapshot
import com.sakiyui.dormhome.core.network.SWAERoomDetail
import com.sakiyui.dormhome.core.network.SWAERoomSummary
import com.sakiyui.dormhome.core.network.UnlockRecord
import com.sakiyui.dormhome.core.network.WMXYLoginResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

@Serializable
enum class ThemeMode(val title: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色")
}

@Serializable
data class PersistedState(
    val schemaVersion: Int = 2,
    val deviceId: String,
    val sessionId: String? = null,
    val sessionTimestampMillis: Long? = null,
    val outid: String? = null,
    val userName: String? = null,
    val phone: String? = null,
    val isLoggedIn: Boolean = false,
    val devices: List<DoorDevice> = emptyList(),
    val history: List<UnlockRecord> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val enabledModuleIDs: List<String> = ModuleRegistry.defaultEnabledIds,
    val autoRelockSeconds: Int = 30,
    val rememberCredentials: Boolean = true,
    val electricityKWh: Double = 42.6,
    val waterBalance: Double = 18.3,
    val cardBalance: Double = 128.5,
    val electricityUsage: List<ElectricityUsagePoint> = emptyList(),
    val boundRooms: List<SWAERoomSummary> = emptyList(),
    val selectedRoomVerify: String? = null,
    val selectedRoomName: String? = null,
    val roomDetail: SWAERoomDetail? = null,
    val lastUtilitySyncMillis: Long? = null,
    val demoModeEnabled: Boolean = false,
    val oneCardSnapshot: OneCardSnapshot? = null,
    val selectedCardId: String? = null
) {
    val isDemoMode: Boolean get() = !isLoggedIn && demoModeEnabled

    val activeDevices: List<DoorDevice>
        get() = when {
            isLoggedIn -> devices
            isDemoMode -> listOf(DoorDevice.demo)
            else -> emptyList()
        }

    val roomName: String
        get() {
            activeDevices.firstOrNull()?.let { first ->
                if (!first.roomName.isNullOrEmpty()) return first.roomName
                val parts = first.name.split(" ")
                if (parts.size > 1) return parts.dropLast(1).joinToString(" ")
                return first.name
            }
            if (!selectedRoomName.isNullOrEmpty()) return selectedRoomName
            return if (isDemoMode) "3栋 412" else "我的宿舍"
        }

    val sessionStatusText: String
        get() = when {
            isLoggedIn -> "已连接"
            isDemoMode -> "演示模式"
            else -> "未登录"
        }

    val visibleHistory: List<UnlockRecord> by lazy(LazyThreadSafetyMode.NONE) {
        (if (isDemoMode) history else history.filter { !it.isDemo })
            .sortedByDescending { it.timestampMillis }
    }

    val historyThisWeekCount: Int
        get() {
            val startOfWeekMillis = startOfWeekMillis()
            return visibleHistory.count { it.timestampMillis >= startOfWeekMillis }
        }

    val unlockThisWeekCount: Int
        get() {
            val startOfWeekMillis = startOfWeekMillis()
            return visibleHistory.count { it.timestampMillis >= startOfWeekMillis && it.action == DoorAction.UNLOCK }
        }

    val averageElectricity: Double
        get() = if (electricityUsage.isEmpty()) 0.0 else electricityUsage.sumOf { it.kwh } / electricityUsage.size

    val estimatedElectricityDays: Int
        get() {
            val avg = averageElectricity
            return if (avg > 0) (electricityKWh / avg).roundToInt() else 0
        }

    val hasLiveUtilities: Boolean get() = roomDetail != null

    val lastUtilitySyncText: String
        get() = syncText(lastUtilitySyncMillis)

    val lastOneCardSyncText: String
        get() = syncText(oneCardSnapshot?.updatedAtMillis)

    private fun syncText(timestamp: Long?): String {
        val ts = timestamp ?: return "暂未更新"
        val zone = ZoneId.systemDefault()
        val dt = Instant.ofEpochMilli(ts).atZone(zone)
        val today = LocalDate.now(zone)
        val fmt = if (dt.toLocalDate() == today) TODAY_TIME_FMT else MONTH_DAY_TIME_FMT
        return "更新于 ${dt.format(fmt)}"
    }

    private fun startOfWeekMillis(): Long {
        val zone = ZoneId.systemDefault()
        val monday = LocalDate.now(zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return monday.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    companion object {
        private val TODAY_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val MONTH_DAY_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

        fun fresh(): PersistedState {
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val samples = listOf(3.1, 2.6, 4.2, 3.0, 2.2, 3.7, 2.4)
            val usage = samples.mapIndexed { idx, kwh ->
                val date = today.plusDays((idx - 6).toLong())
                ElectricityUsagePoint(
                    dateMillis = date.atStartOfDay(zone).toInstant().toEpochMilli(),
                    kwh = kwh
                )
            }
            return PersistedState(
                deviceId = "wx-door-${System.currentTimeMillis() / 1000}",
                electricityUsage = usage
            )
        }
    }
}

class DormStore(context: Context) {

    companion object {
        private const val PREFS_NAME = "dormhome.store.v1"
        private const val KEY_STATE = "dormhome.state.v1"
        private const val PERSIST_DEBOUNCE_MS = 250L
    }

    val vault = CredentialVault(context)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistLock = Any()
    private var persistJob: Job? = null

    private val _state: MutableStateFlow<PersistedState>
    val state: StateFlow<PersistedState> get() = _state.asStateFlow()

    init {
        val raw = prefs.getString(KEY_STATE, null)
        var loaded = raw?.let {
            runCatching { json.decodeFromString<PersistedState>(it) }.getOrNull()
        }
        var dirty = false
        if (loaded == null) {
            loaded = PersistedState.fresh()
            dirty = true
        }
        if (loaded.deviceId.isEmpty()) {
            loaded = loaded.copy(deviceId = "wx-door-${System.currentTimeMillis() / 1000}")
            dirty = true
        }
        if (loaded.autoRelockSeconds < 10) {
            loaded = loaded.copy(autoRelockSeconds = 30)
            dirty = true
        }
        if (loaded.isLoggedIn || !loaded.demoModeEnabled) {
            val cleaned = loaded.history.filter { !it.isDemo }
            if (cleaned.size != loaded.history.size) {
                loaded = loaded.copy(history = cleaned)
                dirty = true
            }
        }
        _state = MutableStateFlow(loaded)
        if (dirty) {
            schedulePersist(loaded)
        }
    }

    val current: PersistedState get() = _state.value

    private fun update(immediate: Boolean = false, transform: (PersistedState) -> PersistedState) {
        val next = _state.updateAndGet(transform)
        schedulePersist(next, immediate = immediate)
    }

    private fun schedulePersist(value: PersistedState, immediate: Boolean = false) {
        synchronized(persistLock) {
            persistJob?.cancel()
            persistJob = ioScope.launch {
                if (!immediate) {
                    delay(PERSIST_DEBOUNCE_MS)
                }
                runCatching {
                    val encoded = json.encodeToString(value)
                    prefs.edit().putString(KEY_STATE, encoded).apply()
                }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    fun setModule(id: String, enabled: Boolean) = update { cur ->
        val set = cur.enabledModuleIDs.toMutableSet()
        if (enabled) set.add(id) else set.remove(id)
        val ordered = ModuleRegistry.all.map { it.id }.filter { it in set }
        cur.copy(enabledModuleIDs = ordered)
    }

    fun setAutoRelockSeconds(seconds: Int) = update {
        it.copy(autoRelockSeconds = seconds.coerceIn(10, 60))
    }

    fun setRememberCredentials(enabled: Boolean) {
        if (!enabled) {
            ioScope.launch { vault.clear() }
        }
        update { it.copy(rememberCredentials = enabled) }
    }

    fun applyLogin(result: WMXYLoginResult, preserveDevicesIfEmpty: Boolean = false) {
        if (!result.loginToken.isNullOrEmpty() && !result.userId.isNullOrEmpty()) {
            ioScope.launch {
                vault.saveToken(result.phone, result.userId, result.loginToken)
            }
        }
        update(immediate = true) { cur ->
            val nextDevices = if (preserveDevicesIfEmpty && result.devices.isEmpty() && cur.devices.isNotEmpty()) {
                cur.devices
            } else {
                result.devices
            }
            cur.copy(
                sessionId = result.sessionId,
                sessionTimestampMillis = result.loginTimestampMillis,
                outid = result.outid,
                userName = result.userName,
                phone = result.phone,
                isLoggedIn = true,
                demoModeEnabled = false,
                devices = nextDevices,
                oneCardSnapshot = cur.oneCardSnapshot.takeIf { cur.phone == result.phone },
                selectedCardId = cur.selectedCardId.takeIf { cur.phone == result.phone },
                history = cur.history.filter { !it.isDemo }
            )
        }
    }

    fun setDemoMode(enabled: Boolean) = update { cur ->
        if (cur.isLoggedIn) {
            cur.copy(demoModeEnabled = false, history = cur.history.filter { !it.isDemo })
        } else {
            cur.copy(
                demoModeEnabled = enabled,
                history = if (!enabled) cur.history.filter { !it.isDemo } else cur.history
            )
        }
    }

    fun updateDevices(devices: List<DoorDevice>) = update { cur ->
        if (!cur.isLoggedIn) cur else cur.copy(devices = devices)
    }

    fun applyBoundRooms(rooms: List<SWAERoomSummary>) = update { cur ->
        val merged = rooms.toMutableList()
        val selVerify = cur.selectedRoomVerify
        val selName = cur.selectedRoomName
        if (!selVerify.isNullOrEmpty() && merged.none { it.roomVerify == selVerify } && !selName.isNullOrEmpty()) {
            val meters = if (cur.roomDetail?.roomVerify == selVerify) cur.roomDetail.meters else emptyList()
            merged.add(SWAERoomSummary(selName, selVerify, null, meters))
        }
        val nextVerify = selVerify ?: rooms.firstOrNull()?.roomVerify
        val nextName = if (selVerify == null) rooms.firstOrNull()?.roomFullName else selName
        val nextDetail = if (rooms.isEmpty() && nextVerify == null) null else cur.roomDetail
        cur.copy(
            boundRooms = merged,
            selectedRoomVerify = nextVerify,
            selectedRoomName = nextName,
            roomDetail = nextDetail
        )
    }

    fun selectUtilityRoom(room: SWAERoomSummary) = update { cur ->
        val nextRooms = if (cur.boundRooms.none { it.roomVerify == room.roomVerify }) {
            cur.boundRooms + room
        } else {
            cur.boundRooms
        }
        cur.copy(
            selectedRoomVerify = room.roomVerify,
            selectedRoomName = room.roomFullName,
            roomDetail = null,
            boundRooms = nextRooms
        )
    }

    fun selectUtilityRoom(roomVerify: String, name: String) = update { cur ->
        cur.copy(
            selectedRoomVerify = roomVerify,
            selectedRoomName = name,
            roomDetail = null
        )
    }

    fun applyRoomDetail(detail: SWAERoomDetail) = update { cur ->
        cur.copy(
            roomDetail = detail,
            selectedRoomVerify = detail.roomVerify.ifEmpty { cur.selectedRoomVerify },
            selectedRoomName = detail.roomFullName.ifEmpty { cur.selectedRoomName },
            lastUtilitySyncMillis = detail.updatedAtMillis
        )
    }

    fun markUtilitySynced(millis: Long = System.currentTimeMillis()) = update {
        it.copy(lastUtilitySyncMillis = millis)
    }

    fun applyOneCardSnapshot(snapshot: OneCardSnapshot, cardId: String?) = update {
        it.copy(oneCardSnapshot = snapshot, selectedCardId = cardId)
    }

    fun signOut() {
        ioScope.launch {
            vault.clear()
            vault.clearToken()
        }
        update(immediate = true) { cur ->
            cur.copy(
                isLoggedIn = false,
                demoModeEnabled = false,
                sessionId = null,
                sessionTimestampMillis = null,
                outid = null,
                userName = null,
                phone = null,
                devices = emptyList(),
                boundRooms = emptyList(),
                selectedRoomVerify = null,
                selectedRoomName = null,
                roomDetail = null,
                lastUtilitySyncMillis = null,
                oneCardSnapshot = null,
                selectedCardId = null,
                history = cur.history.filter { !it.isDemo }
            )
        }
    }

    fun record(record: UnlockRecord) = update { cur ->
        val next = (listOf(record) + cur.history).take(120)
        cur.copy(history = next)
    }

    fun clearHistory() = update { it.copy(history = emptyList()) }

    fun deleteHistory(id: String) = update { cur ->
        cur.copy(history = cur.history.filter { it.id != id })
    }
}
