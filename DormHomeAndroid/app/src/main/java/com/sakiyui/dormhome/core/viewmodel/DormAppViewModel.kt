package com.sakiyui.dormhome.core.viewmodel

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sakiyui.dormhome.core.modules.DormServiceModule
import com.sakiyui.dormhome.core.modules.ServiceModuleKind
import com.sakiyui.dormhome.core.network.DoorAction
import com.sakiyui.dormhome.core.network.DoorDevice
import com.sakiyui.dormhome.core.network.OneCardAccount
import com.sakiyui.dormhome.core.network.OneCardClient
import com.sakiyui.dormhome.core.network.OneCardError
import com.sakiyui.dormhome.core.network.OneCardSnapshot
import com.sakiyui.dormhome.core.network.OneCardTradeItem
import com.sakiyui.dormhome.core.network.SWAEBuilding
import com.sakiyui.dormhome.core.network.SWAEClient
import com.sakiyui.dormhome.core.network.SWAEConfig
import com.sakiyui.dormhome.core.network.SWAEFloor
import com.sakiyui.dormhome.core.network.SWAERoomOption
import com.sakiyui.dormhome.core.network.SWAERoomSummary
import com.sakiyui.dormhome.core.network.SWAEZone
import com.sakiyui.dormhome.core.network.UnlockChannel
import com.sakiyui.dormhome.core.network.UnlockRecord
import com.sakiyui.dormhome.core.network.UtilityRoomName
import com.sakiyui.dormhome.core.network.WMXYClient
import com.sakiyui.dormhome.core.network.WMXYError
import com.sakiyui.dormhome.core.network.WMXYLoginResult
import com.sakiyui.dormhome.core.storage.DormStore
import com.sakiyui.dormhome.core.storage.PersistedState
import com.sakiyui.dormhome.core.storage.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.YearMonth
import java.util.UUID

enum class AppTab(val title: String) {
    HOME("首页"),
    LIFE("生活"),
    SETTINGS("设置")
}

enum class DoorVisualState {
    LOCKED,
    UNLOCKING,
    UNLOCKED
}

enum class ToastStyle {
    SUCCESS,
    INFO,
    ERROR
}

data class ToastMessage(
    val id: String = UUID.randomUUID().toString(),
    val message: String,
    val style: ToastStyle
)

/**
 * 顶层稳定 UI 状态（不含每秒变化的倒计时，倒计时由独立的 unlockCountdown StateFlow 驱动）。
 */
data class AppUiState(
    val selectedTab: AppTab = AppTab.HOME,
    val doorState: DoorVisualState = DoorVisualState.LOCKED,
    val selectedDeviceId: String? = null,
    val isBusy: Boolean = false,
    val isRefreshing: Boolean = false,
    val showLogin: Boolean = false,
    val loginNotice: String? = null,
    val toast: ToastMessage? = null,
    val lastOperationText: String? = null,
    val isUtilitiesLoading: Boolean = false,
    val utilitiesError: String? = null,
    val utilityConfig: SWAEConfig? = null,
    val isLoadingCard: Boolean = false,
    val isLoadingTrades: Boolean = false,
    val isLoadingMoreTrades: Boolean = false,
    val cardError: String? = null,
    val tradesError: String? = null,
    val selectedCardId: String? = null,
    val multiCards: List<OneCardAccount> = emptyList(),
    val cardOverview: OneCardSnapshot? = null,
    val selectedMonth: YearMonth = YearMonth.now(),
    val trades: List<OneCardTradeItem> = emptyList(),
    val hasMoreTrades: Boolean = false
)

/**
 * 选房弹窗状态（由 viewModelScope 托管，自动取消旧级联请求，避免 Composable 退出丢状态或竞态）。
 */
data class RoomPickerUiState(
    val zones: List<SWAEZone> = emptyList(),
    val buildings: List<SWAEBuilding> = emptyList(),
    val floors: List<SWAEFloor> = emptyList(),
    val rooms: List<SWAERoomOption> = emptyList(),
    val selectedZone: SWAEZone? = null,
    val selectedBuilding: SWAEBuilding? = null,
    val selectedFloor: SWAEFloor? = null,
    val loadingStep: Int? = null,
    val queryingRoomId: Int? = null,
    val errorMessage: String? = null
)

/**
 * 登录弹窗业务状态（由 viewModelScope 托管网络请求）。
 */
data class LoginActionState(
    val isSubmitting: Boolean = false,
    val isSendingCode: Boolean = false,
    val smsCooldownSeconds: Int = 0,
    val errorMessage: String? = null
)

class DormAppViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val H5_CONFIG_TTL_MILLIS = 24 * 60 * 60 * 1000L
        private const val SILENT_UTILITIES_THROTTLE_MILLIS = 15 * 1000L
        private const val SILENT_ONE_CARD_THROTTLE_MILLIS = 15 * 1000L
        private const val ONE_CARD_PAGE_SIZE = 20
    }

    val store = DormStore(application.applicationContext)
    val persistedState: StateFlow<PersistedState> = store.state

    private val client = WMXYClient()
    private val swae = SWAEClient()
    private val oneCard = OneCardClient()

    private val _ui = MutableStateFlow(
        AppUiState(
            selectedDeviceId = store.current.activeDevices.firstOrNull()?.deviceId,
            selectedCardId = store.current.selectedCardId,
            multiCards = store.current.oneCardSnapshot?.multiCards.orEmpty(),
            cardOverview = store.current.oneCardSnapshot
        )
    )
    val ui: StateFlow<AppUiState> = _ui.asStateFlow()

    /** 独立的高频倒计时状态流，仅在首页锁芯区域订阅，避免每秒触发整树与主题重组。 */
    private val _unlockCountdown = MutableStateFlow<Int?>(null)
    val unlockCountdown: StateFlow<Int?> = _unlockCountdown.asStateFlow()

    private val _roomPicker = MutableStateFlow(RoomPickerUiState())
    val roomPicker: StateFlow<RoomPickerUiState> = _roomPicker.asStateFlow()

    private val _loginAction = MutableStateFlow(LoginActionState())
    val loginAction: StateFlow<LoginActionState> = _loginAction.asStateFlow()

    private var isSessionReady = false
    private val sessionMutex = Mutex()
    private var relockJob: Job? = null
    private var toastJob: Job? = null
    private var smsCooldownJob: Job? = null
    private var roomPickerCascadeJob: Job? = null
    private var roomPickerQueryJob: Job? = null

    private var h5ConfigFetchedAtMillis: Long = 0L
    private var lastSilentUtilitiesTriggerAtMillis: Long = 0L
    private var cardJob: Job? = null
    private var tradesJob: Job? = null
    private var lastOneCardRefreshAt: Long? = null
    private var pendingOneCardId: String? = null

    init {
        refreshEnabledOneCard()
    }

    fun selectTab(tab: AppTab) {
        _ui.update { it.copy(selectedTab = tab) }
    }

    fun selectedDevice(persisted: PersistedState = store.current): DoorDevice? {
        val selId = _ui.value.selectedDeviceId
        if (selId != null) {
            persisted.activeDevices.firstOrNull { it.deviceId == selId }?.let { return it }
        }
        return persisted.activeDevices.firstOrNull()
    }

    // MARK: - 开锁 / 上锁

    fun toggleDoor() {
        if (_ui.value.doorState == DoorVisualState.UNLOCKED) {
            lock(auto = false)
        } else {
            unlock()
        }
    }

    fun unlock() {
        val curUi = _ui.value
        if (curUi.isBusy || curUi.doorState == DoorVisualState.UNLOCKING) return

        val persisted = store.current
        if (!persisted.isLoggedIn && !persisted.isDemoMode) {
            openLogin()
            return
        }
        val device = selectedDevice(persisted)
        if (device == null) {
            showToast("未找到可用门锁，请尝试刷新", ToastStyle.ERROR)
            return
        }
        if (!device.isOnline) {
            showToast("门锁当前离线", ToastStyle.ERROR)
            return
        }

        _ui.update {
            it.copy(
                doorState = DoorVisualState.UNLOCKING,
                isBusy = true,
                lastOperationText = null
            )
        }

        viewModelScope.launch {
            try {
                val successMessage: String
                if (store.current.isLoggedIn) {
                    // 开门场景无需重新拉取 pageList，按需跳过省 1 次 RTT
                    withSessionRetry(fetchDevicesOnResume = false) {
                        client.openDoor(device)
                    }
                    successMessage = "开锁成功"
                } else {
                    delay(900)
                    successMessage = "演示开锁成功"
                }

                store.record(
                    UnlockRecord(
                        deviceID = device.deviceId,
                        deviceName = device.name,
                        action = DoorAction.UNLOCK,
                        channel = if (store.current.isLoggedIn) UnlockChannel.REMOTE else UnlockChannel.DEMO,
                        detail = successMessage,
                        isDemo = !store.current.isLoggedIn
                    )
                )
                _ui.update {
                    it.copy(
                        doorState = DoorVisualState.UNLOCKED,
                        isBusy = false,
                        lastOperationText = successMessage
                    )
                }
                startRelockCountdown()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _ui.update {
                    it.copy(doorState = DoorVisualState.LOCKED, isBusy = false)
                }
                handleFailure(e)
            }
        }
    }

    fun lock(auto: Boolean = false) {
        stopRelockCountdown()
        val device = selectedDevice()
        if (device != null) {
            store.record(
                UnlockRecord(
                    deviceID = device.deviceId,
                    deviceName = device.name,
                    action = DoorAction.LOCK,
                    channel = if (auto) UnlockChannel.AUTO_RELOCK else UnlockChannel.LOCAL,
                    detail = if (auto) "自动上锁" else "手动上锁",
                    isDemo = !store.current.isLoggedIn
                )
            )
        }
        _unlockCountdown.value = null
        _ui.update {
            it.copy(
                doorState = DoorVisualState.LOCKED,
                lastOperationText = if (auto) "已自动上锁" else "已手动上锁"
            )
        }
    }

    fun selectDevice(device: DoorDevice) {
        if (device.deviceId == _ui.value.selectedDeviceId) return
        if (_ui.value.doorState == DoorVisualState.UNLOCKED) {
            lock(auto = false)
        }
        _ui.update {
            it.copy(selectedDeviceId = device.deviceId, doorState = DoorVisualState.LOCKED)
        }
    }

    private fun startRelockCountdown() {
        stopRelockCountdown()
        val total = maxOf(1, store.current.autoRelockSeconds)
        _unlockCountdown.value = total
        relockJob = viewModelScope.launch {
            var remaining = total
            while (remaining > 0) {
                delay(1000)
                remaining -= 1
                _unlockCountdown.value = remaining
            }
            lock(auto = true)
        }
    }

    private fun stopRelockCountdown() {
        relockJob?.cancel()
        relockJob = null
    }

    // MARK: - 刷新门锁

    fun refreshDevices() {
        if (_ui.value.isRefreshing || _ui.value.isBusy) return
        val persisted = store.current
        if (!persisted.isLoggedIn && !persisted.isDemoMode) {
            openLogin()
            return
        }
        _ui.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            try {
                if (store.current.isLoggedIn) {
                    val list = withSessionRetry(fetchDevicesOnResume = false) {
                        client.fetchDevicesAfterLogin()
                    }
                    store.updateDevices(list)
                    if (selectedDevice() == null) {
                        _ui.update { it.copy(selectedDeviceId = list.firstOrNull()?.deviceId) }
                    }
                    showToast("门锁列表已同步 · ${list.size} 把", ToastStyle.SUCCESS)
                } else {
                    delay(500)
                    showToast("门锁状态已刷新", ToastStyle.INFO)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                handleFailure(e)
            } finally {
                _ui.update { it.copy(isRefreshing = false) }
            }
        }
    }

    // MARK: - 实时水电

    private val utilityAccount: String get() = store.current.outid ?: ""

    fun triggerUtilitiesRefresh(silent: Boolean = false) {
        if (silent) {
            val now = System.currentTimeMillis()
            if (_ui.value.isUtilitiesLoading ||
                now - lastSilentUtilitiesTriggerAtMillis < SILENT_UTILITIES_THROTTLE_MILLIS
            ) {
                return
            }
            lastSilentUtilitiesTriggerAtMillis = now
        }
        viewModelScope.launch { refreshUtilities(silent = silent) }
    }

    fun scheduleUtilitiesRefresh() = triggerUtilitiesRefresh(silent = true)

    suspend fun refreshUtilities(silent: Boolean = false) {
        if (_ui.value.isUtilitiesLoading) return
        _ui.update { it.copy(isUtilitiesLoading = true) }
        val account = utilityAccount
        val now = System.currentTimeMillis()
        val needConfig = _ui.value.utilityConfig == null ||
            (now - h5ConfigFetchedAtMillis >= H5_CONFIG_TTL_MILLIS)

        try {
            coroutineScope {
                val configDeferred = if (needConfig) {
                    async { runCatching { swae.fetchH5Config(account) }.getOrNull() }
                } else {
                    null
                }
                val roomsDeferred = async { swae.fetchBoundRooms(account) }

                val rooms = roomsDeferred.await()
                store.applyBoundRooms(rooms)
                val verify = store.current.selectedRoomVerify
                if (!verify.isNullOrEmpty()) {
                    try {
                        val detail = swae.fetchRoomDetail(verify, account)
                        store.applyRoomDetail(detail)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        val fallback = rooms.firstOrNull()
                        if (rooms.none { it.roomVerify == verify } && fallback != null) {
                            val detail = swae.fetchRoomDetail(fallback.roomVerify, account)
                            store.selectUtilityRoom(fallback)
                            store.applyRoomDetail(detail)
                        } else {
                            throw e
                        }
                    }
                } else {
                    store.markUtilitySynced()
                }

                configDeferred?.await()?.let { cfg ->
                    h5ConfigFetchedAtMillis = System.currentTimeMillis()
                    _ui.update { it.copy(utilityConfig = cfg) }
                }
            }
            _ui.update { it.copy(utilitiesError = null) }
            if (!silent) showToast("水电数据已更新", ToastStyle.SUCCESS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val msg = e.message ?: "水电同步失败"
            _ui.update { it.copy(utilitiesError = msg) }
            if (!silent) showToast("水电同步失败 · $msg", ToastStyle.ERROR)
        } finally {
            _ui.update { it.copy(isUtilitiesLoading = false) }
        }
    }

    fun selectUtilityRoom(room: SWAERoomSummary) {
        store.selectUtilityRoom(room)
        viewModelScope.launch { reloadSelectedRoom(announce = true) }
    }

    private suspend fun reloadSelectedRoom(announce: Boolean) {
        if (_ui.value.isUtilitiesLoading) return
        val verify = store.current.selectedRoomVerify
        if (verify.isNullOrEmpty()) {
            if (announce) showToast("请先选择宿舍房间", ToastStyle.INFO)
            return
        }
        _ui.update { it.copy(isUtilitiesLoading = true) }
        try {
            val detail = swae.fetchRoomDetail(verify, utilityAccount)
            store.applyRoomDetail(detail)
            _ui.update { it.copy(utilitiesError = null) }
            if (announce) showToast("已更新 ${detail.roomFullName}", ToastStyle.SUCCESS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val msg = e.message ?: "水电查询失败"
            _ui.update { it.copy(utilitiesError = msg) }
            if (announce) showToast("水电查询失败 · $msg", ToastStyle.ERROR)
        } finally {
            _ui.update { it.copy(isUtilitiesLoading = false) }
        }
    }

    // MARK: - 级联选房（由 viewModelScope 托管）

    fun openRoomPicker() {
        roomPickerCascadeJob?.cancel()
        roomPickerQueryJob?.cancel()
        _roomPicker.value = RoomPickerUiState(loadingStep = 1)
        roomPickerCascadeJob = viewModelScope.launch {
            try {
                val zones = swae.fetchZones(utilityAccount)
                _roomPicker.update { it.copy(zones = zones, loadingStep = null, errorMessage = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _roomPicker.update { it.copy(loadingStep = null, errorMessage = e.message ?: "加载校区失败") }
            }
        }
    }

    fun selectPickerZone(zone: SWAEZone) {
        roomPickerCascadeJob?.cancel()
        _roomPicker.update {
            it.copy(
                selectedZone = zone,
                selectedBuilding = null,
                selectedFloor = null,
                buildings = emptyList(),
                floors = emptyList(),
                rooms = emptyList(),
                loadingStep = 2,
                errorMessage = null
            )
        }
        roomPickerCascadeJob = viewModelScope.launch {
            try {
                val res = swae.fetchBuildings(zone.id, utilityAccount)
                _roomPicker.update { cur ->
                    if (cur.selectedZone?.id == zone.id) {
                        cur.copy(buildings = res, loadingStep = null)
                    } else cur
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _roomPicker.update { cur ->
                    if (cur.selectedZone?.id == zone.id) {
                        cur.copy(loadingStep = null, errorMessage = e.message ?: "加载楼栋失败")
                    } else cur
                }
            }
        }
    }

    fun selectPickerBuilding(building: SWAEBuilding) {
        roomPickerCascadeJob?.cancel()
        _roomPicker.update {
            it.copy(
                selectedBuilding = building,
                selectedFloor = null,
                floors = emptyList(),
                rooms = emptyList(),
                loadingStep = 3,
                errorMessage = null
            )
        }
        roomPickerCascadeJob = viewModelScope.launch {
            try {
                val res = swae.fetchFloors(building.id, utilityAccount)
                _roomPicker.update { cur ->
                    if (cur.selectedBuilding?.id == building.id) {
                        cur.copy(floors = res, loadingStep = null)
                    } else cur
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _roomPicker.update { cur ->
                    if (cur.selectedBuilding?.id == building.id) {
                        cur.copy(loadingStep = null, errorMessage = e.message ?: "加载楼层失败")
                    } else cur
                }
            }
        }
    }

    fun selectPickerFloor(floor: SWAEFloor) {
        roomPickerCascadeJob?.cancel()
        _roomPicker.update {
            it.copy(
                selectedFloor = floor,
                rooms = emptyList(),
                loadingStep = 4,
                errorMessage = null
            )
        }
        roomPickerCascadeJob = viewModelScope.launch {
            try {
                val res = swae.fetchRooms(floor.id, utilityAccount)
                _roomPicker.update { cur ->
                    if (cur.selectedFloor?.id == floor.id) {
                        cur.copy(rooms = res, loadingStep = null)
                    } else cur
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _roomPicker.update { cur ->
                    if (cur.selectedFloor?.id == floor.id) {
                        cur.copy(loadingStep = null, errorMessage = e.message ?: "加载房间失败")
                    } else cur
                }
            }
        }
    }

    fun selectPickerRoom(room: SWAERoomOption, onSuccess: () -> Unit) {
        val state = _roomPicker.value
        if (state.queryingRoomId != null) return
        val zone = state.selectedZone ?: return
        val building = state.selectedBuilding ?: return
        val floor = state.selectedFloor ?: return

        _roomPicker.update { it.copy(queryingRoomId = room.id, errorMessage = null) }
        roomPickerQueryJob?.cancel()
        roomPickerQueryJob = viewModelScope.launch {
            _ui.update { it.copy(isUtilitiesLoading = true) }
            try {
                val preferredVerify = store.current.boundRooms.firstOrNull {
                    UtilityRoomName.matches(it.roomFullName, room.name)
                }?.roomVerify
                val detail = swae.fetchRoomDetail(
                    room = room,
                    zoneID = zone.id,
                    buildID = building.id,
                    floorID = floor.id,
                    preferredVerify = preferredVerify,
                    account = utilityAccount
                )
                store.selectUtilityRoom(detail.roomVerify, detail.roomFullName)
                store.applyRoomDetail(detail)
                _ui.update { it.copy(utilitiesError = null) }
                _roomPicker.update { it.copy(queryingRoomId = null, errorMessage = null) }
                showToast("已切换 · ${detail.roomFullName}", ToastStyle.SUCCESS)
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val msg = e.message ?: "查询房间水电失败"
                _ui.update { it.copy(utilitiesError = msg) }
                _roomPicker.update { it.copy(queryingRoomId = null, errorMessage = msg) }
            } finally {
                _ui.update { it.copy(isUtilitiesLoading = false) }
            }
        }
    }

    // MARK: - 登录 / 退出 / 演示（由 viewModelScope 托管）

    fun refreshOneCard(silent: Boolean = false) {
        if (!store.current.isLoggedIn || _ui.value.isLoadingCard) return
        val now = SystemClock.elapsedRealtime()
        if (silent && lastOneCardRefreshAt?.let { now - it < SILENT_ONE_CARD_THROTTLE_MILLIS } == true) return
        lastOneCardRefreshAt = now
        val pendingCardId = pendingOneCardId
        val cardId = pendingCardId ?: _ui.value.selectedCardId
        val fallbackCustomerCode = store.current.oneCardSnapshot?.info?.customerCode
        _ui.update { it.copy(isLoadingCard = true, cardError = null) }
        cardJob = viewModelScope.launch {
            try {
                val overview = withOneCardSession { oneCard.fetchOverview(it, cardId, fallbackCustomerCode) }
                ensureActive()
                val snapshot = if (overview.multiCards.isEmpty()) {
                    overview.copy(multiCards = _ui.value.multiCards)
                } else {
                    overview
                }
                store.applyOneCardSnapshot(snapshot, cardId)
                if (pendingCardId != null) {
                    pendingOneCardId = null
                    tradesJob?.cancel()
                    _ui.update {
                        it.copy(selectedCardId = cardId, cardOverview = snapshot, multiCards = snapshot.multiCards,
                            trades = emptyList(), hasMoreTrades = false, tradesError = null,
                            isLoadingTrades = false, isLoadingMoreTrades = false)
                    }
                    loadTrades(_ui.value.selectedMonth)
                } else {
                    _ui.update { it.copy(cardOverview = snapshot, multiCards = snapshot.multiCards) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (isActive) _ui.update { it.copy(cardError = error.message ?: "一卡通余额加载失败") }
            } finally {
                if (isActive) _ui.update { it.copy(isLoadingCard = false) }
            }
        }
        if (pendingCardId == null) loadTrades(_ui.value.selectedMonth)
    }

    fun switchOneCard(cardId: String) {
        if (!store.current.isLoggedIn || (pendingOneCardId == cardId && _ui.value.isLoadingCard)) return
        val selectedId = _ui.value.selectedCardId ?: _ui.value.multiCards.firstOrNull { it.isDefault }?.id
        if (selectedId == cardId && pendingOneCardId == null) return
        cardJob?.cancel()
        pendingOneCardId = cardId.takeUnless { it == selectedId }
        _ui.update { it.copy(isLoadingCard = false, cardError = null) }
        if (pendingOneCardId != null) refreshOneCard()
    }

    fun loadTrades(yearMonth: YearMonth, reset: Boolean = true) {
        if (!store.current.isLoggedIn) return
        val state = _ui.value
        val sameMonth = state.selectedMonth == yearMonth
        if (!reset && sameMonth && (!state.hasMoreTrades || state.isLoadingTrades || state.isLoadingMoreTrades)) return
        if (reset && sameMonth && state.isLoadingTrades) return

        val replace = reset || !sameMonth
        val beginIndex = if (replace) 0 else state.trades.size
        tradesJob?.cancel()
        _ui.update {
            it.copy(
                selectedMonth = yearMonth, tradesError = null,
                trades = if (sameMonth) it.trades else emptyList(),
                hasMoreTrades = sameMonth && it.hasMoreTrades,
                isLoadingTrades = replace, isLoadingMoreTrades = !replace
            )
        }
        tradesJob = viewModelScope.launch {
            try {
                val page = withOneCardSession { token ->
                    oneCard.fetchTrades(token, yearMonth.atDay(1).toString(), yearMonth.atEndOfMonth().toString(),
                        beginIndex, ONE_CARD_PAGE_SIZE, state.selectedCardId)
                }
                ensureActive()
                _ui.update {
                    it.copy(trades = if (replace) page else it.trades + page,
                        hasMoreTrades = page.size == ONE_CARD_PAGE_SIZE)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (isActive) _ui.update { it.copy(tradesError = error.message ?: "一卡通流水加载失败") }
            } finally {
                if (isActive) _ui.update { it.copy(isLoadingTrades = false, isLoadingMoreTrades = false) }
            }
        }
    }

    fun loadMoreTrades() = loadTrades(_ui.value.selectedMonth, reset = false)

    private suspend fun <T> withOneCardSession(operation: suspend (String) -> T): T {
        if (store.current.sessionId.isNullOrEmpty()) prepareSession(fetchDevicesOnResume = false)
        val token = store.current.sessionId?.takeIf { it.isNotEmpty() } ?: throw OneCardError.InvalidSession()
        return try {
            operation(token)
        } catch (error: OneCardError.InvalidSession) {
            currentCoroutineContext().ensureActive()
            prepareSession(forceRefresh = true, fetchDevicesOnResume = false, rejectedSessionId = token)
            currentCoroutineContext().ensureActive()
            val renewed = store.current.sessionId?.takeIf { it.isNotEmpty() && it != token } ?: throw error
            operation(renewed)
        }
    }

    private fun refreshEnabledOneCard() {
        if (ServiceModuleKind.CAMPUS_CARD.id in store.current.enabledModuleIDs) refreshOneCard(silent = true)
    }

    private fun resetOneCardState() {
        cardJob?.cancel()
        tradesJob?.cancel()
        lastOneCardRefreshAt = null
        pendingOneCardId = null
        val cached = store.current.oneCardSnapshot
        _ui.update {
            it.copy(
                isLoadingCard = false, isLoadingTrades = false, isLoadingMoreTrades = false,
                cardError = null, tradesError = null, selectedCardId = store.current.selectedCardId,
                multiCards = cached?.multiCards.orEmpty(), cardOverview = cached, selectedMonth = YearMonth.now(),
                trades = emptyList(), hasMoreTrades = false
            )
        }
    }

    suspend fun loadSavedPhoneAsync(): String? = store.vault.loadAsync()?.phone

    fun clearLoginError() {
        _loginAction.update { it.copy(errorMessage = null) }
    }

    fun sendSmsCodeInViewModel(phone: String) {
        val cur = _loginAction.value
        if (cur.isSendingCode || cur.smsCooldownSeconds > 0) return
        if (!isValidPhone(phone)) {
            _loginAction.update { it.copy(errorMessage = "请输入 11 位手机号") }
            return
        }
        _loginAction.update { it.copy(isSendingCode = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                client.sendSMSCode(phone, store.current.deviceId)
                startSmsCooldown()
                showToast("验证码已发送，请查看短信", ToastStyle.SUCCESS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _loginAction.update { it.copy(errorMessage = e.message ?: "发送失败") }
            } finally {
                _loginAction.update { it.copy(isSendingCode = false) }
            }
        }
    }

    private fun startSmsCooldown() {
        smsCooldownJob?.cancel()
        _loginAction.update { it.copy(smsCooldownSeconds = 60) }
        smsCooldownJob = viewModelScope.launch {
            var remaining = 60
            while (remaining > 0) {
                delay(1000)
                remaining -= 1
                _loginAction.update { it.copy(smsCooldownSeconds = remaining) }
            }
        }
    }

    fun submitPasswordLogin(phone: String, password: String, onSuccess: () -> Unit) {
        if (_loginAction.value.isSubmitting) return
        _loginAction.update { it.copy(isSubmitting = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val result = client.loginPassword(phone, password, store.current.deviceId)
                applyLogin(result, password)
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _loginAction.update { it.copy(errorMessage = e.message ?: "登录失败") }
            } finally {
                _loginAction.update { it.copy(isSubmitting = false) }
            }
        }
    }

    fun submitSmsLogin(phone: String, code: String, onSuccess: () -> Unit) {
        if (_loginAction.value.isSubmitting) return
        if (!isValidPhone(phone)) {
            _loginAction.update { it.copy(errorMessage = "请输入 11 位手机号") }
            return
        }
        if (code.length !in 4..8) {
            _loginAction.update { it.copy(errorMessage = "请输入有效的短信验证码") }
            return
        }
        _loginAction.update { it.copy(isSubmitting = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val result = client.loginSMS(phone, code, store.current.deviceId)
                applyLogin(result, null)
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _loginAction.update { it.copy(errorMessage = e.message ?: "登录失败") }
            } finally {
                _loginAction.update { it.copy(isSubmitting = false) }
            }
        }
    }

    private suspend fun applyLogin(result: WMXYLoginResult, password: String?) {
        store.applyLogin(result)
        resetOneCardState()
        if (!store.current.rememberCredentials) {
            store.vault.clearAsync()
        } else if (!password.isNullOrEmpty()) {
            store.vault.saveAsync(result.phone, password)
        } else {
            val existing = store.vault.loadAsync()
            if (existing != null && existing.phone != result.phone) {
                store.vault.clearAsync()
            }
        }
        isSessionReady = true
        stopRelockCountdown()
        _unlockCountdown.value = null
        _ui.update {
            it.copy(
                doorState = DoorVisualState.LOCKED,
                selectedDeviceId = result.devices.firstOrNull()?.deviceId,
                showLogin = false,
                loginNotice = null,
                lastOperationText = null
            )
        }
        showToast("登录成功，已同步 ${result.devices.size} 把门锁", ToastStyle.SUCCESS)
        triggerUtilitiesRefresh(silent = true)
        refreshEnabledOneCard()
    }

    fun setDemoMode(enabled: Boolean) {
        stopRelockCountdown()
        _unlockCountdown.value = null
        store.setDemoMode(enabled)
        _ui.update {
            it.copy(
                doorState = DoorVisualState.LOCKED,
                selectedDeviceId = store.current.activeDevices.firstOrNull()?.deviceId,
                lastOperationText = null
            )
        }
        showToast(if (enabled) "已开启演示模式" else "已关闭演示模式", ToastStyle.INFO)
    }

    fun signOut() {
        client.reset()
        swae.clearCache()
        isSessionReady = false
        h5ConfigFetchedAtMillis = 0L
        lastSilentUtilitiesTriggerAtMillis = 0L
        stopRelockCountdown()
        _unlockCountdown.value = null
        store.signOut()
        resetOneCardState()
        _ui.update {
            it.copy(
                doorState = DoorVisualState.LOCKED,
                selectedDeviceId = null,
                utilityConfig = null,
                utilitiesError = null,
                lastOperationText = null
            )
        }
        showToast("已退出登录", ToastStyle.INFO)
    }

    fun openLogin(notice: String? = null) {
        _loginAction.update { it.copy(errorMessage = null) }
        _ui.update { it.copy(showLogin = true, loginNotice = notice) }
    }

    fun dismissLogin() {
        _ui.update { it.copy(showLogin = false, loginNotice = null) }
    }

    fun consumeLoginNotice(): String? {
        val current = _ui.value.loginNotice
        if (current != null) _ui.update { it.copy(loginNotice = null) }
        return current
    }

    fun setThemeMode(mode: ThemeMode) = store.setThemeMode(mode)
    fun setModule(id: String, enabled: Boolean) = store.setModule(id, enabled)
    fun setAutoRelockSeconds(seconds: Int) = store.setAutoRelockSeconds(seconds)
    fun setRememberCredentials(enabled: Boolean) = store.setRememberCredentials(enabled)

    fun clearHistory() {
        store.clearHistory()
        showToast("开门记录已清空", ToastStyle.INFO)
    }

    fun deleteHistory(id: String) {
        store.deleteHistory(id)
    }

    /**
     * 统一协调冷启动与切回前台的会话预热及水电刷新，避免 init 与 onResume 重复触发。
     */
    fun onForeground() {
        if (!store.current.isLoggedIn) return
        viewModelScope.launch {
            val needSession = !isSessionReady || client.isH5SessionStale(10 * 60 * 1000L)
            if (needSession) {
                val prepared = runCatching { prepareSession(fetchDevicesOnResume = true) }.isSuccess
                if (!prepared && !store.current.outid.isNullOrEmpty()) {
                    triggerUtilitiesRefresh(silent = true)
                }
            } else if (!store.current.outid.isNullOrEmpty() && store.current.roomDetail == null) {
                triggerUtilitiesRefresh(silent = true)
            }
        }
    }

    private suspend fun <T> withSessionRetry(
        fetchDevicesOnResume: Boolean = true,
        operation: suspend () -> T
    ): T {
        prepareSession(fetchDevicesOnResume = fetchDevicesOnResume)
        return try {
            operation()
        } catch (e: WMXYError.InvalidSession) {
            isSessionReady = false
            prepareSession(forceRefresh = true, fetchDevicesOnResume = fetchDevicesOnResume)
            operation()
        } catch (e: WMXYError.MissingParams) {
            isSessionReady = false
            prepareSession(forceRefresh = true, fetchDevicesOnResume = fetchDevicesOnResume)
            operation()
        }
    }

    private suspend fun prepareSession(
        forceRefresh: Boolean = false,
        fetchDevicesOnResume: Boolean = true,
        rejectedSessionId: String? = null
    ) {
        if (!store.current.isLoggedIn) return
        sessionMutex.withLock {
            if (!store.current.isLoggedIn) return
            val cached = store.current.sessionId
            if (rejectedSessionId != null && cached != rejectedSessionId) return
            if (!forceRefresh && isSessionReady && !client.isH5SessionStale()) return
            if (rejectedSessionId != null) isSessionReady = false
            if (!cached.isNullOrEmpty() && cached != rejectedSessionId) {
                try {
                    val result = client.resume(
                        sessionId = cached,
                        phone = store.current.phone ?: "",
                        fetchDevices = fetchDevicesOnResume
                    )
                    isSessionReady = true
                    store.applyLogin(result, preserveDevicesIfEmpty = !fetchDevicesOnResume)
                    triggerUtilitiesRefresh(silent = true)
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: WMXYError.Network) {
                    throw e
                } catch (_: Throwable) {
                    isSessionReady = false
                }
            }
            val savedToken = store.vault.loadTokenAsync()
            val currentPhone = store.current.phone
            if (savedToken != null &&
                savedToken.token.isNotEmpty() &&
                savedToken.userId.isNotEmpty() &&
                (currentPhone.isNullOrEmpty() || savedToken.phone == currentPhone)
            ) {
                try {
                    val result = client.loginWithToken(
                        savedToken.phone,
                        savedToken.userId,
                        savedToken.token,
                        store.current.deviceId,
                        fetchDevices = fetchDevicesOnResume
                    )
                    isSessionReady = true
                    store.applyLogin(result, preserveDevicesIfEmpty = !fetchDevicesOnResume)
                    triggerUtilitiesRefresh(silent = true)
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: WMXYError.Network) {
                    throw e
                } catch (_: Throwable) {
                    isSessionReady = false
                }
            }
            val creds = if (store.current.rememberCredentials) store.vault.loadAsync() else null
            if (creds == null || creds.password.isEmpty() ||
                (!currentPhone.isNullOrEmpty() && creds.phone != currentPhone)
            ) {
                throw WMXYError.InvalidSession
            }
            val result = client.loginPassword(creds.phone, creds.password, store.current.deviceId,
                fetchDevices = fetchDevicesOnResume)
            isSessionReady = true
            store.applyLogin(result, preserveDevicesIfEmpty = !fetchDevicesOnResume)
            triggerUtilitiesRefresh(silent = true)
        }
    }

    private fun isValidPhone(phone: String): Boolean =
        phone.length == 11 && phone.all { it.isDigit() } && phone.startsWith("1")

    private fun handleFailure(error: Throwable) {
        val message = error.message ?: "操作失败"
        _ui.update { it.copy(lastOperationText = "操作失败 · $message") }
        showToast(message, ToastStyle.ERROR)
        if (error is WMXYError.InvalidSession || error is WMXYError.NewDeviceVerification) {
            openLogin(message)
        }
    }

    fun showToast(message: String, style: ToastStyle, durationMillis: Long = 2800L) {
        _ui.update { it.copy(toast = ToastMessage(message = message, style = style)) }
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(durationMillis)
            _ui.update { it.copy(toast = null) }
        }
    }

    // MARK: - 服务模块展示文案

    fun valueFor(module: DormServiceModule, persisted: PersistedState): String {
        return when (module.kind) {
            ServiceModuleKind.UTILITIES -> {
                val detail = persisted.roomDetail
                val meter = detail?.primaryMeter
                if (detail != null && meter != null) {
                    val kind = detail.kindFor(meter)
                    "${formatUtility(meter.remaining)} ${kind.unit}"
                } else if (persisted.isDemoMode) {
                    String.format("%.1f kWh", persisted.electricityKWh)
                } else {
                    "—"
                }
            }
            ServiceModuleKind.HISTORY -> "${persisted.historyThisWeekCount} 条"
            ServiceModuleKind.CLIMATE -> "26°C"
            ServiceModuleKind.CAMPUS_CARD -> {
                val snapshot = when {
                    persisted.isDemoMode -> OneCardSnapshot.demo
                    persisted.isLoggedIn -> ui.value.cardOverview ?: persisted.oneCardSnapshot
                    else -> null
                }
                snapshot?.let { String.format("¥%.2f", it.info.totalBalance) } ?: "—"
            }
        }
    }

    fun detailFor(module: DormServiceModule, persisted: PersistedState): String {
        return when (module.kind) {
            ServiceModuleKind.UTILITIES -> {
                val detail = persisted.roomDetail
                val meter = detail?.primaryMeter
                if (detail != null && meter != null) {
                    val kind = detail.kindFor(meter)
                    "今日 ${formatUtility(meter.todayUse)} ${kind.unit}"
                } else if (persisted.isDemoMode) {
                    "约可用 ${persisted.estimatedElectricityDays} 天"
                } else {
                    "选择宿舍查询"
                }
            }
            ServiceModuleKind.HISTORY -> if (persisted.unlockThisWeekCount > 0) {
                "本周开锁 ${persisted.unlockThisWeekCount} 次"
            } else {
                "暂无记录"
            }
            ServiceModuleKind.CLIMATE -> "未连接"
            ServiceModuleKind.CAMPUS_CARD -> when {
                persisted.isDemoMode -> "演示数据"
                !persisted.isLoggedIn -> "未登录"
                else -> {
                    val snapshot = ui.value.cardOverview ?: persisted.oneCardSnapshot
                    val unclaimed = snapshot?.unclaimed
                    when {
                        snapshot == null -> "轻触刷新"
                        unclaimed != null && unclaimed.count > 0 && unclaimed.totalAmount > 0 ->
                            String.format("待领 ¥%.2f", unclaimed.totalAmount)
                        else -> "${snapshot.info.status.label} · ${persisted.lastOneCardSyncText}"
                    }
                }
            }
        }
    }

    private fun formatUtility(value: Double): String {
        if (value >= 1000.0) return String.format("%.0f", value)
        if (value >= 100.0) return String.format("%.1f", value)
        return if (value == kotlin.math.round(value)) {
            String.format("%.0f", value)
        } else {
            String.format("%.1f", value)
        }
    }
}
