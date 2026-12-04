//
//  DormAppModel.swift
//  DormHome
//
//  门锁交互状态机、登录流程与演示模式。
//

import Foundation
import Observation
import SwiftUI
import UIKit

// MARK: - Toast

struct ToastMessage: Identifiable, Equatable {
    enum Style {
        case success
        case info
        case error

        var symbol: String {
            switch self {
            case .success: return "checkmark.circle.fill"
            case .info: return "sparkles"
            case .error: return "exclamationmark.triangle.fill"
            }
        }

        var tint: Color {
            switch self {
            case .success: return AppTheme.onlineGreen
            case .info: return AppTheme.actionBlue
            case .error: return AppTheme.dangerRed
            }
        }
    }

    let id = UUID()
    var message: String
    var style: Style
}

// MARK: - 触觉（复用生成器并预热）

@MainActor
enum Haptics {
    private static let lightGenerator: UIImpactFeedbackGenerator = {
        let generator = UIImpactFeedbackGenerator(style: .light)
        generator.prepare()
        return generator
    }()

    private static let mediumGenerator: UIImpactFeedbackGenerator = {
        let generator = UIImpactFeedbackGenerator(style: .medium)
        generator.prepare()
        return generator
    }()

    private static let heavyGenerator: UIImpactFeedbackGenerator = {
        let generator = UIImpactFeedbackGenerator(style: .heavy)
        generator.prepare()
        return generator
    }()

    private static let notificationGenerator: UINotificationFeedbackGenerator = {
        let generator = UINotificationFeedbackGenerator()
        generator.prepare()
        return generator
    }()

    static func impact(_ style: UIImpactFeedbackGenerator.FeedbackStyle) {
        let generator: UIImpactFeedbackGenerator
        switch style {
        case .light: generator = lightGenerator
        case .medium: generator = mediumGenerator
        case .heavy: generator = heavyGenerator
        default: generator = UIImpactFeedbackGenerator(style: style)
        }
        generator.impactOccurred()
        generator.prepare()
    }

    static func notify(_ type: UINotificationFeedbackGenerator.FeedbackType) {
        notificationGenerator.notificationOccurred(type)
        notificationGenerator.prepare()
    }
}

// MARK: - 独立倒计时状态（隔离每秒重绘，仅锁芯组件订阅）

@Observable
@MainActor
final class DoorCountdownState {
    var remaining: Int?
    var total: Int = 30

    var progress: Double {
        guard let remaining, total > 0 else { return 0 }
        return 1 - Double(remaining) / Double(total)
    }
}

// MARK: - App Model

@Observable
@MainActor
final class DormAppModel {

    let store: DormStore
    let countdown = DoorCountdownState()

    private let client = WMXYClient()
    private let swae = SWAEClient()
    private let oneCard = OneCardClient()

    var selectedTab: AppTab = .home
    var doorState: DoorVisualState = .locked
    var selectedDeviceID: String?
    var isBusy = false
    var isRefreshing = false
    var showLogin = false
    var loginNotice: String?
    var toast: ToastMessage?
    var lastOperationText: String?

    // MARK: 水电状态
    var isUtilitiesLoading = false
    var utilitiesError: String?
    var utilityConfig: SWAEConfig?

    var isLoadingCard = false
    var isLoadingTrades = false
    var isLoadingMoreTrades = false
    var cardError: String?
    var tradesError: String?
    var selectedCardId: String?
    var multiCards: [OneCardAccount] = []
    var cardOverview: OneCardSnapshot?
    var selectedMonth: OneCardYearMonth = .current
    var trades: [OneCardTradeItem] = []
    var hasMoreTrades = false

    @ObservationIgnored private var isSessionReady = false
    @ObservationIgnored private var sessionPrepareTask: Task<Void, Error>?
    @ObservationIgnored private var sessionGeneration = 0
    @ObservationIgnored nonisolated(unsafe) private var relockTask: Task<Void, Never>?
    @ObservationIgnored nonisolated(unsafe) private var toastTask: Task<Void, Never>?
    @ObservationIgnored private var operationStartedAt: Date?
    @ObservationIgnored private var lastUtilitiesRefreshAt: Date?
    @ObservationIgnored private var utilitiesRefreshTask: Task<Void, Never>?
    @ObservationIgnored private var cardTask: Task<Void, Never>?
    @ObservationIgnored private var tradesTask: Task<Void, Never>?
    @ObservationIgnored private var lastOneCardRefreshAt: ContinuousClock.Instant?
    @ObservationIgnored private var pendingOneCardId: String?

    private static let utilityConfigTTL: TimeInterval = 24 * 60 * 60
    private static let oneCardPageSize = 20

    init(store: DormStore) {
        self.store = store
        self.selectedDeviceID = store.devices.first?.deviceId
        self.utilityConfig = store.utilityConfig
        self.cardOverview = store.oneCardSnapshot
        self.multiCards = store.oneCardSnapshot?.multiCards ?? []
        self.selectedCardId = store.selectedCardId
        self.countdown.total = max(1, store.autoRelockSeconds)
        if store.isLoggedIn, let outid = store.outid, !outid.isEmpty {
            scheduleUtilitiesRefresh(minInterval: 0)
        }
        refreshEnabledOneCard()
    }

    deinit {
        relockTask?.cancel()
        toastTask?.cancel()
    }

    // MARK: 派生状态

    var devices: [DoorDevice] { store.devices }

    var selectedDevice: DoorDevice? {
        if let selectedDeviceID,
           let match = store.devices.first(where: { $0.deviceId == selectedDeviceID }) {
            return match
        }
        return store.devices.first
    }

    var isUnlocked: Bool { doorState == .unlocked }

    var relockTotal: Int { max(1, store.autoRelockSeconds) }

    var relockProgress: Double { countdown.progress }

    var statusLabel: String {
        switch doorState {
        case .locked:
            return "轻触开锁"
        case .unlocking:
            return "开锁中…"
        case .unlocked:
            if let remaining = countdown.remaining {
                return "已开锁 · \(remaining)s"
            }
            return "已开锁"
        }
    }

    var microStatus: String? {
        if let lastOperationText, !lastOperationText.isEmpty {
            return lastOperationText
        }
        if store.isDemoMode {
            return "演示模式 · 仅模拟开锁"
        }
        return nil
    }

    // MARK: 开锁 / 上锁

    func unlock() {
        guard !isBusy, doorState != .unlocking else { return }
        if !store.isLoggedIn && !store.isDemoMode {
            openLogin()
            return
        }
        guard let device = selectedDevice else {
            showToast("未找到可用门锁，请尝试刷新", style: .error)
            return
        }
        guard device.isOnline else {
            Haptics.notify(.error)
            showToast("门锁当前离线", style: .error)
            return
        }

        Haptics.impact(.medium)
        operationStartedAt = Date()
        lastOperationText = nil
        withAnimation(AppTheme.stateSpring) {
            doorState = .unlocking
        }
        isBusy = true

        Task { @MainActor in
            do {
                let successMessage: String
                if store.isLoggedIn {
                    _ = try await withSessionRetry(includeDevices: false) {
                        try await client.openDoor(device)
                    }
                    successMessage = "开锁成功"
                } else {
                    try await Task.sleep(nanoseconds: 900_000_000)
                    successMessage = "演示开锁成功"
                }

                withAnimation(AppTheme.stateSpring) {
                    doorState = .unlocked
                }
                Haptics.notify(.success)

                store.record(UnlockRecord(
                    deviceID: device.deviceId,
                    deviceName: device.name,
                    action: .unlock,
                    channel: store.isLoggedIn ? .remote : .demo,
                    detail: successMessage,
                    isDemo: !store.isLoggedIn
                ))
                lastOperationText = successMessage
                startRelockCountdown()
            } catch {
                withAnimation(AppTheme.stateSpring) {
                    doorState = .locked
                }
                handleFailure(error)
            }
            isBusy = false
        }
    }

    func lock(auto: Bool = false) {
        stopRelockCountdown()
        Haptics.impact(.light)
        withAnimation(AppTheme.stateSpring) {
            doorState = .locked
        }
        countdown.remaining = nil

        let device = selectedDevice
        if let device {
            store.record(UnlockRecord(
                deviceID: device.deviceId,
                deviceName: device.name,
                action: .lock,
                channel: auto ? .autoRelock : .local,
                detail: auto ? "自动上锁" : "手动上锁",
                isDemo: !store.isLoggedIn
            ))
        }
        lastOperationText = auto ? "已自动上锁" : "已手动上锁"
        if auto {
            Haptics.notify(.success)
        }
    }

    func toggleDoor() {
        if doorState == .unlocked {
            lock()
        } else {
            unlock()
        }
    }

    func selectDevice(_ device: DoorDevice) {
        guard device.deviceId != selectedDeviceID else { return }
        if doorState == .unlocked {
            lock()
        }
        selectedDeviceID = device.deviceId
        Haptics.impact(.light)
        withAnimation(AppTheme.stateSpring) {
            doorState = .locked
        }
    }

    private func startRelockCountdown() {
        stopRelockCountdown()
        let total = relockTotal
        countdown.total = total
        countdown.remaining = total
        relockTask = Task { @MainActor [weak self] in
            guard let self else { return }
            var remaining = total
            while remaining > 0 {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                if Task.isCancelled { return }
                remaining -= 1
                withAnimation(.linear(duration: 0.22)) {
                    self.countdown.remaining = remaining
                }
            }
            if !Task.isCancelled {
                self.lock(auto: true)
            }
        }
    }

    private func stopRelockCountdown() {
        relockTask?.cancel()
        relockTask = nil
    }

    // MARK: 刷新

    func refreshDevices() {
        guard !isRefreshing, !isBusy else { return }
        isRefreshing = true
        Task { @MainActor in
            defer { isRefreshing = false }
            if store.isLoggedIn {
                do {
                    let list = try await withSessionRetry(includeDevices: false) {
                        try await client.fetchDevicesAfterLogin()
                    }
                    store.updateDevices(list)
                    if selectedDevice == nil {
                        selectedDeviceID = list.first?.deviceId
                    }
                    showToast("门锁列表已同步 · \(list.count) 把", style: .success)
                    Haptics.notify(.success)
                } catch {
                    handleFailure(error)
                }
            } else if store.isDemoMode {
                try? await Task.sleep(nanoseconds: 500_000_000)
                showToast("门锁状态已刷新", style: .info)
            } else {
                openLogin()
            }
        }
    }

    // MARK: 实时水电

    var utilityAccount: String { store.outid ?? "" }
    var hasLiveUtilities: Bool { store.roomDetail != nil }
    var utilityDataStateLabel: String { hasLiveUtilities ? "实时数据" : "演示数据" }

    func scheduleUtilitiesRefresh(minInterval: TimeInterval = 8) {
        if utilitiesRefreshTask != nil { return }
        if minInterval > 0,
           let last = lastUtilitiesRefreshAt,
           Date().timeIntervalSince(last) < minInterval {
            return
        }
        utilitiesRefreshTask = Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.utilitiesRefreshTask = nil }
            await self.refreshUtilities(silent: true)
        }
    }

    /// 登录 / 复用会话 / 进入页面时静默刷新。失败只更新错误文案，不阻断开门。
    func refreshUtilities(silent: Bool = false) async {
        guard !isUtilitiesLoading else { return }
        isUtilitiesLoading = true
        defer {
            isUtilitiesLoading = false
            lastUtilitiesRefreshAt = Date()
        }

        let account = utilityAccount
        let shouldFetchConfig: Bool = {
            guard store.utilityConfig != nil, let updatedAt = store.utilityConfigUpdatedAt else {
                return true
            }
            return Date().timeIntervalSince(updatedAt) >= Self.utilityConfigTTL
        }()

        // 若 H5Config 超过 24h TTL 或未缓存，与主查询并行拉取，不增加总 RTT。
        async let configTask: SWAEConfig? = shouldFetchConfig
            ? (try? await swae.fetchH5Config(account: account))
            : nil

        do {
            let rooms = try await swae.fetchBoundRooms(account: account)
            store.applyBoundRooms(rooms)

            if let verify = store.selectedRoomVerify, !verify.isEmpty {
                do {
                    let detail = try await swae.fetchRoomDetail(roomverify: verify, account: account)
                    store.applyRoomDetail(detail)
                } catch {
                    // 手动选中的房间不属于当前绑定列表时，回退到第一个已绑定房间。
                    if !rooms.contains(where: { $0.roomVerify == verify }),
                       let fallback = rooms.first {
                        let detail = try await swae.fetchRoomDetail(
                            roomverify: fallback.roomVerify,
                            account: account
                        )
                        store.selectUtilityRoom(fallback)
                        store.applyRoomDetail(detail)
                    } else {
                        throw error
                    }
                }
            } else {
                store.markUtilitySynced()
            }

            utilitiesError = nil
            if !silent {
                Haptics.notify(.success)
                showToast("水电数据已更新", style: .success)
            }
        } catch {
            let message = utilityMessage(for: error)
            utilitiesError = message
            if !silent {
                Haptics.notify(.error)
                showToast("水电同步失败 · \(message)", style: .error)
            }
        }

        if let config = await configTask {
            store.applyUtilityConfig(config)
            utilityConfig = config
        } else if utilityConfig == nil {
            utilityConfig = store.utilityConfig
        }
    }

    func selectUtilityRoom(_ room: SWAERoomSummary) {
        store.selectUtilityRoom(room)
        Task { @MainActor [weak self] in
            await self?.reloadSelectedRoom(announce: true)
        }
    }

    private func reloadSelectedRoom(announce: Bool) async {
        guard !isUtilitiesLoading else { return }
        guard let verify = store.selectedRoomVerify, !verify.isEmpty else {
            if announce { showToast("请先选择宿舍房间", style: .info) }
            return
        }

        isUtilitiesLoading = true
        defer { isUtilitiesLoading = false }

        do {
            let detail = try await swae.fetchRoomDetail(roomverify: verify, account: utilityAccount)
            store.applyRoomDetail(detail)
            utilitiesError = nil
            if announce {
                Haptics.notify(.success)
                showToast("已更新 \(detail.roomFullName)", style: .success)
            }
        } catch {
            let message = utilityMessage(for: error)
            utilitiesError = message
            if announce {
                Haptics.notify(.error)
                showToast("水电查询失败 · \(message)", style: .error)
            }
        }
    }

    /// 手动级联选房：成功后立即查询该房间实时水电。
    func selectUtilityRoom(
        room: SWAERoomOption,
        zone: SWAEZone,
        building: SWAEBuilding,
        floor: SWAEFloor
    ) async throws {
        guard !isUtilitiesLoading else { return }
        isUtilitiesLoading = true
        defer { isUtilitiesLoading = false }

        do {
            let preferredVerify = store.boundRooms.first {
                UtilityRoomName.matches(bound: $0.roomFullName, selected: room.name)
            }?.roomVerify
            let detail = try await swae.fetchRoomDetail(
                room: room,
                zoneID: zone.id,
                buildID: building.id,
                floorID: floor.id,
                preferredVerify: preferredVerify,
                account: utilityAccount
            )
            store.selectUtilityRoom(roomVerify: detail.roomVerify, name: detail.roomFullName)
            store.applyRoomDetail(detail)
            utilitiesError = nil
            Haptics.notify(.success)
            showToast("已切换 · \(detail.roomFullName)", style: .success)
        } catch {
            let message = utilityMessage(for: error)
            utilitiesError = message
            Haptics.notify(.error)
            throw error
        }
    }

    func loadZones() async throws -> [SWAEZone] {
        try await swae.fetchZones(account: utilityAccount)
    }

    func loadBuildings(zone: SWAEZone) async throws -> [SWAEBuilding] {
        try await swae.fetchBuildings(zoneId: zone.id, account: utilityAccount)
    }

    func loadFloors(building: SWAEBuilding) async throws -> [SWAEFloor] {
        try await swae.fetchFloors(buildId: building.id, account: utilityAccount)
    }

    func loadRooms(floor: SWAEFloor) async throws -> [SWAERoomOption] {
        try await swae.fetchRooms(floorId: floor.id, account: utilityAccount)
    }

    private func utilityMessage(for error: Error) -> String {
        (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
    }

    // MARK: 登录

    func refreshOneCard(silent: Bool = false) async {
        guard store.isLoggedIn, !isLoadingCard else { return }
        let now = ContinuousClock().now
        if silent, let lastOneCardRefreshAt, now - lastOneCardRefreshAt < .seconds(15) { return }
        lastOneCardRefreshAt = now

        let pendingCardId = pendingOneCardId
        let cardId = pendingCardId ?? selectedCardId
        let fallbackCustomerCode = store.oneCardSnapshot?.info.customerCode
        isLoadingCard = true
        cardError = nil
        let task = Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                if !Task.isCancelled { self.isLoadingCard = false }
            }
            do {
                var snapshot = try await self.withOneCardSession { token in
                    try await self.oneCard.fetchOverview(token: token, cardId: cardId, fallbackCustomerCode: fallbackCustomerCode)
                }
                try Task.checkCancellation()
                if snapshot.multiCards.isEmpty { snapshot.multiCards = self.multiCards }
                self.store.applyOneCardSnapshot(snapshot, cardId: cardId)
                self.selectedCardId = cardId
                self.cardOverview = snapshot
                self.multiCards = snapshot.multiCards
                if pendingCardId != nil {
                    self.pendingOneCardId = nil
                    self.tradesTask?.cancel()
                    self.trades = []
                    self.hasMoreTrades = false
                    self.tradesError = nil
                    self.isLoadingTrades = false
                    self.isLoadingMoreTrades = false
                    await self.loadOneCardTrades(month: self.selectedMonth)
                }
            } catch {
                if !Task.isCancelled { self.cardError = error.localizedDescription }
            }
        }
        cardTask = task
        if pendingCardId == nil { await loadOneCardTrades(month: selectedMonth) }
        await task.value
    }

    func switchOneCard(cardId: String) async {
        guard store.isLoggedIn, !(pendingOneCardId == cardId && isLoadingCard) else { return }
        let selectedId = selectedCardId ?? multiCards.first(where: { $0.isDefault })?.id
        guard cardId != selectedId || pendingOneCardId != nil else { return }
        cardTask?.cancel()
        pendingOneCardId = cardId == selectedId ? nil : cardId
        cardError = nil
        isLoadingCard = false
        if pendingOneCardId != nil { await refreshOneCard() }
    }

    func loadOneCardTrades(month: OneCardYearMonth, reset: Bool = true) async {
        guard store.isLoggedIn else { return }
        let sameMonth = selectedMonth == month
        if !reset, sameMonth, !hasMoreTrades || isLoadingTrades || isLoadingMoreTrades { return }
        if reset, sameMonth, isLoadingTrades { return }

        let replace = reset || !sameMonth
        let beginIndex = replace ? 0 : trades.count
        let cardId = selectedCardId
        tradesTask?.cancel()
        if !sameMonth {
            trades = []
            hasMoreTrades = false
        }
        selectedMonth = month
        tradesError = nil
        isLoadingTrades = replace
        isLoadingMoreTrades = !replace

        let task = Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                if !Task.isCancelled {
                    self.isLoadingTrades = false
                    self.isLoadingMoreTrades = false
                }
            }
            do {
                let page = try await self.withOneCardSession { token in
                    try await self.oneCard.fetchTrades(
                        token: token, beginDate: month.beginDateString, endDate: month.endDateString,
                        beginIndex: beginIndex, count: Self.oneCardPageSize, cardId: cardId
                    )
                }
                try Task.checkCancellation()
                self.trades = replace ? page : self.trades + page
                self.hasMoreTrades = page.count == Self.oneCardPageSize
            } catch {
                if !Task.isCancelled { self.tradesError = error.localizedDescription }
            }
        }
        tradesTask = task
        await task.value
    }

    func loadMoreOneCardTrades() async {
        await loadOneCardTrades(month: selectedMonth, reset: false)
    }

    private func withOneCardSession<T: Sendable>(_ operation: @MainActor (String) async throws -> T) async throws -> T {
        if store.sessionId?.isEmpty != false { try await prepareSession(includeDevices: false) }
        guard let token = store.sessionId, !token.isEmpty else {
            throw OneCardError.invalidSession("登录会话已过期，请重新登录")
        }
        do {
            return try await operation(token)
        } catch let error as OneCardError {
            guard case .invalidSession = error else { throw error }
            try Task.checkCancellation()
            try await prepareSession(forceRefresh: true, includeDevices: false, rejectedSessionId: token)
            try Task.checkCancellation()
            guard let renewed = store.sessionId, !renewed.isEmpty, renewed != token else { throw error }
            return try await operation(renewed)
        }
    }

    private func refreshEnabledOneCard() {
        guard store.isLoggedIn, store.isModuleEnabled(DormServiceModule.Kind.campusCard.rawValue) else { return }
        Task { @MainActor [weak self] in
            await self?.refreshOneCard(silent: true)
        }
    }

    private func resetOneCardState() {
        cardTask?.cancel()
        tradesTask?.cancel()
        cardTask = nil
        tradesTask = nil
        lastOneCardRefreshAt = nil
        pendingOneCardId = nil
        isLoadingCard = false
        isLoadingTrades = false
        isLoadingMoreTrades = false
        cardError = nil
        tradesError = nil
        selectedCardId = store.selectedCardId
        multiCards = store.oneCardSnapshot?.multiCards ?? []
        cardOverview = store.oneCardSnapshot
        selectedMonth = .current
        trades = []
        hasMoreTrades = false
    }

    func loginWithPassword(phone: String, password: String) async throws {
        let result = try await client.loginPassword(phone: phone, password: password, deviceId: store.deviceId)
        applyLogin(result, password: password)
    }

    func requestSMSCode(phone: String) async throws {
        guard isValidPhone(phone) else {
            throw WMXYError.server("请输入 11 位手机号")
        }
        try await client.sendSMSCode(phone: phone, deviceId: store.deviceId)
    }

    func loginWithSMS(phone: String, code: String) async throws {
        guard isValidPhone(phone) else {
            throw WMXYError.server("请输入 11 位手机号")
        }
        guard (4...8).contains(code.count) else {
            throw WMXYError.server("请输入有效的短信验证码")
        }
        let result = try await client.loginSMS(phone: phone, code: code, deviceId: store.deviceId)
        applyLogin(result, password: nil)
    }

    private func applyLogin(_ result: WMXYLoginResult, password: String?) {
        sessionGeneration += 1
        sessionPrepareTask?.cancel()
        sessionPrepareTask = nil
        if !store.rememberCredentials {
            CredentialVault.clear()
        } else if let password, !password.isEmpty {
            CredentialVault.save(phone: result.phone, password: password)
        } else if let existing = CredentialVault.load(), existing.phone != result.phone {
            CredentialVault.clear()
        }
        store.applyLogin(result)
        resetOneCardState()
        isSessionReady = true
        stopRelockCountdown()
        countdown.remaining = nil
        doorState = .locked
        selectedDeviceID = result.devices.first?.deviceId
        showLogin = false
        loginNotice = nil
        lastOperationText = nil
        Haptics.notify(.success)
        showToast("登录成功，已同步 \(result.devices.count) 把门锁", style: .success)
        scheduleUtilitiesRefresh(minInterval: 0)
        refreshEnabledOneCard()
    }

    func setDemoMode(_ enabled: Bool) {
        stopRelockCountdown()
        countdown.remaining = nil
        withAnimation(AppTheme.stateSpring) {
            doorState = .locked
        }
        store.setDemoMode(enabled)
        selectedDeviceID = store.devices.first?.deviceId
        lastOperationText = nil
        Haptics.impact(.light)
        showToast(enabled ? "已开启演示模式" : "已关闭演示模式", style: .info)
    }

    func signOut() {
        sessionGeneration += 1
        sessionPrepareTask?.cancel()
        sessionPrepareTask = nil
        Task {
            await client.reset()
            await swae.clearCache()
        }
        isSessionReady = false
        lastUtilitiesRefreshAt = nil
        utilitiesRefreshTask?.cancel()
        utilitiesRefreshTask = nil
        stopRelockCountdown()
        countdown.remaining = nil
        doorState = .locked
        selectedDeviceID = nil
        store.signOut()
        resetOneCardState()
        utilityConfig = nil
        utilitiesError = nil
        lastOperationText = nil
        showToast("已退出登录", style: .info)
    }

    func openLogin(notice: String? = nil) {
        loginNotice = notice
        showLogin = true
    }

    func handleSceneDidBecomeActive() {
        guard store.isLoggedIn else { return }
        Task { @MainActor [weak self] in
            guard let self else { return }
            let stale = await self.client.isH5SessionStale(threshold: 10 * 60)
            guard !self.isSessionReady || stale else { return }
            try? await self.prepareSession(includeDevices: self.store.devices.isEmpty)
        }
    }

    func saveAutoReloginPassword(_ password: String) {
        let trimmed = password.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            showToast("请输入有效密码", style: .error)
            return
        }
        if store.saveAutoReloginPassword(trimmed) {
            Haptics.notify(.success)
            showToast("已保存密码，后续过期将自动续登", style: .success)
        } else {
            showToast("保存失败，请先确认已登录账号", style: .error)
        }
    }

    private func withSessionRetry<T>(
        includeDevices: Bool = true,
        _ operation: () async throws -> T
    ) async throws -> T {
        try await prepareSession(includeDevices: includeDevices)
        do {
            return try await operation()
        } catch WMXYError.invalidSession, WMXYError.missingParams {
            isSessionReady = false
            try await prepareSession(forceRefresh: true, includeDevices: includeDevices)
            return try await operation()
        }
    }

    private func prepareSession(
        forceRefresh: Bool = false,
        includeDevices: Bool = true,
        rejectedSessionId: String? = nil
    ) async throws {
        guard store.isLoggedIn else { return }
        let generation = sessionGeneration
        if !forceRefresh, isSessionReady, !(await client.isH5SessionStale()) {
            return
        }
        if let running = sessionPrepareTask {
            try await running.value
            if !forceRefresh, isSessionReady, !(await client.isH5SessionStale()) {
                return
            }
        }
        try Task.checkCancellation()
        guard store.isLoggedIn, sessionGeneration == generation else { return }
        if let rejectedSessionId {
            guard store.sessionId == rejectedSessionId else { return }
            isSessionReady = false
        }

        let task = Task<Void, Error> { @MainActor [weak self] in
            guard let self else { return }
            defer {
                if self.sessionGeneration == generation { self.sessionPrepareTask = nil }
            }
            try Task.checkCancellation()
            if let cached = self.store.sessionId, !cached.isEmpty, cached != rejectedSessionId {
                do {
                    let result = try await self.client.resume(
                        sessionId: cached,
                        phone: self.store.phone ?? "",
                        includeDevices: includeDevices
                    )
                    try Task.checkCancellation()
                    self.isSessionReady = true
                    self.store.applyLogin(result, preserveExistingDevices: !includeDevices)
                    self.scheduleUtilitiesRefresh()
                    return
                } catch is CancellationError {
                    throw CancellationError()
                } catch let error as WMXYError {
                    if case .network = error {
                        throw error
                    }
                    self.isSessionReady = false
                } catch {
                    self.isSessionReady = false
                }
            }

            try Task.checkCancellation()
            if let savedToken = CredentialVault.loadToken(),
               !savedToken.token.isEmpty,
               !savedToken.userId.isEmpty,
               self.store.phone == nil || self.store.phone == savedToken.phone {
                do {
                    let result = try await self.client.loginWithToken(
                        phone: savedToken.phone,
                        userId: savedToken.userId,
                        token: savedToken.token,
                        deviceId: self.store.deviceId,
                        includeDevices: includeDevices
                    )
                    try Task.checkCancellation()
                    self.isSessionReady = true
                    self.store.applyLogin(result, preserveExistingDevices: !includeDevices)
                    self.scheduleUtilitiesRefresh()
                    return
                } catch is CancellationError {
                    throw CancellationError()
                } catch let error as WMXYError {
                    if case .network = error {
                        throw error
                    }
                    self.isSessionReady = false
                } catch {
                    self.isSessionReady = false
                }
            }

            try Task.checkCancellation()
            guard self.store.rememberCredentials,
                  let credentials = CredentialVault.load(),
                  !credentials.password.isEmpty,
                  self.store.phone == nil || self.store.phone == credentials.phone else {
                throw WMXYError.invalidSession
            }
            let result = try await self.client.loginPassword(
                phone: credentials.phone,
                password: credentials.password,
                deviceId: self.store.deviceId,
                includeDevices: includeDevices
            )
            try Task.checkCancellation()
            self.isSessionReady = true
            self.store.applyLogin(result, preserveExistingDevices: !includeDevices)
            self.scheduleUtilitiesRefresh()
        }

        sessionPrepareTask = task
        try await task.value
    }

    // MARK: 辅助

    private func isValidPhone(_ phone: String) -> Bool {
        phone.count == 11 && phone.allSatisfy(\.isNumber) && phone.hasPrefix("1")
    }

    private func handleFailure(_ error: Error) {
        Haptics.notify(.error)
        let message = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        lastOperationText = "操作失败 · \(message)"
        showToast(message, style: .error)

        if case WMXYError.invalidSession = error {
            openLogin(notice: message)
        } else if case WMXYError.newDeviceVerification = error {
            openLogin(notice: message)
        }
    }

    func showToast(_ message: String, style: ToastMessage.Style, duration: Double = 2.8) {
        withAnimation(.spring(response: 0.4, dampingFraction: 0.82)) {
            toast = ToastMessage(message: message, style: style)
        }
        toastTask?.cancel()
        toastTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(duration * 1_000_000_000))
            guard !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.22)) {
                self?.toast = nil
            }
        }
    }

    // MARK: 生活服务文案

    func detail(for module: DormServiceModule) -> String {
        switch module.kind {
        case .utilities:
            if let detail = store.roomDetail, let meter = detail.primaryMeter {
                let kind = detail.kind(for: meter)
                return "今日 \(formatUtility(meter.todayUse)) \(kind.unit)"
            }
            if store.isDemoMode {
                return "约可用 \(store.estimatedElectricityDays) 天"
            }
            return "选择宿舍查询"
        case .history:
            return store.unlockThisWeekCount > 0
                ? "本周开锁 \(store.unlockThisWeekCount) 次"
                : "暂无记录"
        case .climate:
            return "未连接"
        case .campusCard:
            if store.isDemoMode { return "演示数据" }
            guard store.isLoggedIn else { return "未登录" }
            guard let snapshot = cardOverview ?? store.oneCardSnapshot else { return "轻触刷新" }
            if snapshot.unclaimed.count > 0, snapshot.unclaimed.totalAmount > 0 {
                return String(format: "待领 ¥%.2f", snapshot.unclaimed.totalAmount)
            }
            return "\(snapshot.info.status.label) · \(store.lastOneCardSyncText)"
        }
    }

    func value(for module: DormServiceModule) -> String {
        switch module.kind {
        case .utilities:
            if let detail = store.roomDetail, let meter = detail.primaryMeter {
                let kind = detail.kind(for: meter)
                return "\(formatUtility(meter.remaining)) \(kind.unit)"
            }
            if store.isDemoMode {
                return String(format: "%.1f kWh", store.electricityKWh)
            }
            return "—"
        case .history:
            return store.historyThisWeekCount > 0 ? "\(store.historyThisWeekCount) 条" : "0 条"
        case .climate:
            return "26°C"
        case .campusCard:
            if store.isDemoMode { return String(format: "¥%.2f", OneCardSnapshot.demo.info.totalBalance) }
            guard store.isLoggedIn, let snapshot = cardOverview ?? store.oneCardSnapshot else { return "—" }
            return String(format: "¥%.2f", snapshot.info.totalBalance)
        }
    }

    private func formatUtility(_ value: Double) -> String {
        if value >= 1000 {
            return String(format: "%.0f", value)
        }
        if value >= 100 {
            return String(format: "%.1f", value)
        }
        return value == value.rounded()
            ? String(format: "%.0f", value)
            : String(format: "%.1f", value)
    }
}
