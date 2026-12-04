//
//  DormStore.swift
//  DormHome
//
//  本地持久化：固定设备 ID、登录态、门锁缓存、开门历史、外观与模块偏好。
//  密码仅写入 Keychain（Security），绝不进入 UserDefaults。
//

import Foundation
import Observation
import Security
import SwiftUI

// MARK: - 静态 Formatter 与日历复用（主线程安全）

@MainActor
enum DormFormatters {
    static let zhLocale = Locale(identifier: "zh_CN")

    static let monthDayTime: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = zhLocale
        formatter.dateFormat = "M月d日 HH:mm"
        return formatter
    }()

    static let hourMinute: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = zhLocale
        formatter.dateFormat = "HH:mm"
        return formatter
    }()

    static let monthDayWeekday: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = zhLocale
        formatter.dateFormat = "M月d日 EEEE"
        return formatter
    }()

    static let monthDayDash: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = zhLocale
        formatter.dateFormat = "MM-dd"
        return formatter
    }()

    static let shortWeekday: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = zhLocale
        formatter.dateFormat = "EEE"
        return formatter
    }()

    static let relativeShort: RelativeDateTimeFormatter = {
        let formatter = RelativeDateTimeFormatter()
        formatter.locale = zhLocale
        formatter.unitsStyle = .short
        return formatter
    }()

    static let weekCalendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = zhLocale
        calendar.firstWeekday = 2
        return calendar
    }()
}

// MARK: - Keychain 凭证

enum CredentialVault {
    struct Credentials: Codable {
        var phone: String
        var password: String
    }

    struct SessionToken: Codable {
        var phone: String
        var userId: String
        var token: String
    }

    private static let service = "com.sakiyui.dormhome.credentials"
    private static let account = "wanxiao"
    private static let deviceIdAccount = "device_id"
    private static let tokenAccount = "login_token"

    static func save(phone: String, password: String) {
        guard let data = try? JSONEncoder().encode(Credentials(phone: phone, password: password)) else { return }
        clear()
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        SecItemAdd(query as CFDictionary, nil)
    }

    static func load() -> Credentials? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data else { return nil }
        return try? JSONDecoder().decode(Credentials.self, from: data)
    }

    static func clear() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
    }

    static func saveDeviceId(_ deviceId: String) {
        guard !deviceId.isEmpty, let data = deviceId.data(using: .utf8) else { return }
        let deleteQuery: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: deviceIdAccount
        ]
        SecItemDelete(deleteQuery as CFDictionary)
        let addQuery: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: deviceIdAccount,
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        SecItemAdd(addQuery as CFDictionary, nil)
    }

    static func loadDeviceId() -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: deviceIdAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data,
              let value = String(data: data, encoding: .utf8),
              !value.isEmpty else { return nil }
        return value
    }

    static func saveToken(phone: String, userId: String, token: String) {
        guard !phone.isEmpty, !userId.isEmpty, !token.isEmpty,
              let data = try? JSONEncoder().encode(SessionToken(phone: phone, userId: userId, token: token)) else { return }
        clearToken()
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: tokenAccount,
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        SecItemAdd(query as CFDictionary, nil)
    }

    static func loadToken() -> SessionToken? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: tokenAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data else { return nil }
        return try? JSONDecoder().decode(SessionToken.self, from: data)
    }

    static func clearToken() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: tokenAccount
        ]
        SecItemDelete(query as CFDictionary)
    }
}

// MARK: - 持久化状态

struct PersistedState: Codable {
    var schemaVersion: Int
    var deviceId: String
    var sessionId: String?
    var sessionTimestamp: Date?
    var outid: String?
    var userName: String?
    var phone: String?
    var isLoggedIn: Bool
    var devices: [DoorDevice]
    var history: [UnlockRecord]
    var themeMode: ThemeMode
    var enabledModuleIDs: [String]
    var autoRelockSeconds: Int
    var rememberCredentials: Bool
    var electricityKWh: Double
    var waterBalance: Double
    var cardBalance: Double
    var electricityUsage: [ElectricityUsagePoint]
    var hasSeededDemoHistory: Bool

    // SWAE 水电缓存（可选字段，兼容旧版本持久化数据）
    var boundRooms: [SWAERoomSummary]?
    var selectedRoomVerify: String?
    var selectedRoomName: String?
    var roomDetail: SWAERoomDetail?
    var lastUtilitySyncDate: Date?
    var utilityConfig: SWAEConfig?
    var utilityConfigUpdatedAt: Date?
    var demoModeEnabled: Bool?
    var oneCardSnapshot: OneCardSnapshot?
    var selectedCardId: String?

    static func fresh() -> PersistedState {
        let calendar = Calendar.current
        let today = calendar.startOfDay(for: Date())
        let samples: [Double] = [3.1, 2.6, 4.2, 3.0, 2.2, 3.7, 2.4]
        let usage = samples.enumerated().map { index, value in
            ElectricityUsagePoint(
                date: calendar.date(byAdding: .day, value: index - 6, to: today) ?? today,
                kwh: value
            )
        }

        return PersistedState(
            schemaVersion: 2,
            deviceId: "wx-door-\(Int(Date().timeIntervalSince1970))",
            sessionId: nil,
            sessionTimestamp: nil,
            outid: nil,
            userName: nil,
            phone: nil,
            isLoggedIn: false,
            devices: [],
            history: [],
            themeMode: .system,
            enabledModuleIDs: ModuleRegistry.defaultEnabledIDs,
            autoRelockSeconds: 30,
            rememberCredentials: true,
            electricityKWh: 42.6,
            waterBalance: 18.3,
            cardBalance: 128.5,
            electricityUsage: usage,
            hasSeededDemoHistory: false,
            boundRooms: [],
            selectedRoomVerify: nil,
            selectedRoomName: nil,
            roomDetail: nil,
            lastUtilitySyncDate: nil,
            utilityConfig: nil,
            utilityConfigUpdatedAt: nil,
            demoModeEnabled: false
        )
    }
}

// MARK: - Store

@Observable
@MainActor
final class DormStore {

    private(set) var state: PersistedState
    /// 内存缓存 Keychain 标志位，避免在 SwiftUI body 渲染期同步执行 SecItemCopyMatching IPC。
    private(set) var hasSavedPassword: Bool = false
    private(set) var hasSavedAutoLoginToken: Bool = false
    /// 缓存已过滤且按时间降序排列的历史记录，避免热路径反复 filter + sorted。
    private(set) var visibleHistory: [UnlockRecord] = []

    private let defaults: UserDefaults
    private let stateKey = "dormhome.state.v1"
    private let persistQueue = DispatchQueue(
        label: "com.sakiyui.dormhome.store.persist",
        qos: .utility
    )
    @ObservationIgnored private var persistWorkItem: DispatchWorkItem?
    private let persistEncoder: JSONEncoder

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        self.persistEncoder = encoder

        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601

        var needsPersist = false
        let existingKeychainDeviceId = CredentialVault.loadDeviceId()

        if let data = defaults.data(forKey: stateKey),
           let decoded = try? decoder.decode(PersistedState.self, from: data) {
            self.state = decoded
        } else {
            var fresh = PersistedState.fresh()
            if let existingKeychainDeviceId, !existingKeychainDeviceId.isEmpty {
                fresh.deviceId = existingKeychainDeviceId
            }
            self.state = fresh
            needsPersist = true
        }

        if state.deviceId.isEmpty {
            state.deviceId = existingKeychainDeviceId ?? "wx-door-\(Int(Date().timeIntervalSince1970))"
            needsPersist = true
        }
        if existingKeychainDeviceId != state.deviceId {
            CredentialVault.saveDeviceId(state.deviceId)
        }
        if state.autoRelockSeconds < 10 {
            state.autoRelockSeconds = 30
            needsPersist = true
        }
        if state.isLoggedIn || !(state.demoModeEnabled ?? false) {
            let before = state.history.count
            state.history.removeAll { $0.isDemo }
            if state.history.count != before {
                needsPersist = true
            }
        }
        if !Self.isDescendingByDate(state.history) {
            state.history.sort { $0.date > $1.date }
            needsPersist = true
        }

        rebuildVisibleHistory()
        refreshCredentialFlags()

        if needsPersist {
            schedulePersistence()
        }
    }

    // MARK: 账户与门锁

    var deviceId: String { state.deviceId }
    var isLoggedIn: Bool { state.isLoggedIn }
    var isDemoMode: Bool { !state.isLoggedIn && (state.demoModeEnabled ?? false) }
    var userName: String? { state.userName }
    var phone: String? { state.phone }
    var outid: String? { state.outid }
    var sessionId: String? { state.sessionId }
    var sessionTimestamp: Date? { state.sessionTimestamp }
    var rememberCredentials: Bool { state.rememberCredentials }

    func refreshCredentialFlags() {
        let currentPhone = state.phone
        if state.rememberCredentials,
           let currentPhone, !currentPhone.isEmpty,
           let saved = CredentialVault.load() {
            hasSavedPassword = saved.phone == currentPhone && !saved.password.isEmpty
        } else {
            hasSavedPassword = false
        }

        if let currentPhone, !currentPhone.isEmpty,
           let savedToken = CredentialVault.loadToken() {
            hasSavedAutoLoginToken = savedToken.phone == currentPhone
                && !savedToken.token.isEmpty
                && !savedToken.userId.isEmpty
        } else {
            hasSavedAutoLoginToken = false
        }
    }

    /// 真实账号使用已授权门锁；演示模式提供 1 把模拟门锁；未登录且非演示模式为空。
    var devices: [DoorDevice] {
        if isLoggedIn { return state.devices }
        if isDemoMode { return [DoorDevice.demo] }
        return []
    }

    var roomName: String {
        if let first = devices.first {
            if let room = first.roomName, !room.isEmpty { return room }
            let prefix = first.name.components(separatedBy: " ").dropLast().joined(separator: " ")
            if !prefix.isEmpty { return prefix }
            return first.name
        }
        if let selected = state.selectedRoomName, !selected.isEmpty {
            return selected
        }
        return isDemoMode ? "3栋 412" : "我的宿舍"
    }

    var sessionShortID: String {
        guard let sessionId, !sessionId.isEmpty else { return "—" }
        return String(sessionId.prefix(10)) + "…"
    }

    var sessionAgeText: String {
        guard let timestamp = state.sessionTimestamp else { return "未登录" }
        return DormFormatters.relativeShort.localizedString(for: timestamp, relativeTo: Date())
    }

    var sessionStatusText: String {
        if isLoggedIn { return "已连接" }
        if isDemoMode { return "演示模式" }
        return "未登录"
    }

    var history: [UnlockRecord] { visibleHistory }

    var historyThisWeekCount: Int {
        guard let week = DormFormatters.weekCalendar.dateInterval(of: .weekOfYear, for: Date()) else {
            return visibleHistory.count
        }
        return visibleHistory.reduce(0) { count, item in
            week.contains(item.date) ? count + 1 : count
        }
    }

    var unlockThisWeekCount: Int {
        guard let week = DormFormatters.weekCalendar.dateInterval(of: .weekOfYear, for: Date()) else {
            return 0
        }
        return visibleHistory.reduce(0) { count, item in
            (item.action == .unlock && week.contains(item.date)) ? count + 1 : count
        }
    }

    var lastUnlock: UnlockRecord? {
        visibleHistory.first(where: { $0.action == .unlock })
    }

    var lastActivityText: String {
        guard let record = visibleHistory.first else { return "还没有操作记录" }
        return "\(DormFormatters.monthDayTime.string(from: record.date)) · \(record.detail)"
    }

    // MARK: 外观与模块

    var themeMode: ThemeMode { state.themeMode }

    func setThemeMode(_ mode: ThemeMode) {
        state.themeMode = mode
        schedulePersistence()
    }

    var enabledModuleIDs: [String] { state.enabledModuleIDs }

    func isModuleEnabled(_ id: String) -> Bool {
        state.enabledModuleIDs.contains(id)
    }

    func setModule(_ id: String, enabled: Bool) {
        var ids = Set(state.enabledModuleIDs)
        if enabled { ids.insert(id) } else { ids.remove(id) }
        state.enabledModuleIDs = ModuleRegistry.all.map(\.id).filter { ids.contains($0) }
        schedulePersistence()
    }

    var autoRelockSeconds: Int { state.autoRelockSeconds }

    func setAutoRelockSeconds(_ seconds: Int) {
        state.autoRelockSeconds = min(60, max(10, seconds))
        schedulePersistence()
    }

    // MARK: 水电 / 一卡通

    var electricityKWh: Double { state.electricityKWh }
    var waterBalance: Double { state.waterBalance }
    var cardBalance: Double { state.cardBalance }
    var electricityUsage: [ElectricityUsagePoint] { state.electricityUsage }

    var averageElectricity: Double {
        guard !state.electricityUsage.isEmpty else { return 0 }
        return state.electricityUsage.reduce(0) { $0 + $1.kwh } / Double(state.electricityUsage.count)
    }

    var estimatedElectricityDays: Int {
        let average = averageElectricity
        guard average > 0 else { return 0 }
        return Int((state.electricityKWh / average).rounded())
    }

    // MARK: SWAE 实时水电

    var boundRooms: [SWAERoomSummary] { state.boundRooms ?? [] }

    var selectedRoomVerify: String? { state.selectedRoomVerify }
    var selectedRoomName: String? { state.selectedRoomName }
    var roomDetail: SWAERoomDetail? { state.roomDetail }
    var lastUtilitySyncDate: Date? { state.lastUtilitySyncDate }
    var utilityConfig: SWAEConfig? { state.utilityConfig }
    var utilityConfigUpdatedAt: Date? { state.utilityConfigUpdatedAt }
    var hasLiveUtilities: Bool { state.roomDetail != nil }

    var selectedRoomSummary: SWAERoomSummary? {
        guard let verify = state.selectedRoomVerify else { return nil }
        return boundRooms.first { $0.roomVerify == verify }
    }

    var utilityRoomName: String {
        state.selectedRoomName
            ?? state.roomDetail?.roomFullName
            ?? (isDemoMode ? "3栋 412" : "未选择宿舍")
    }

    var lastUtilitySyncText: String {
        syncText(state.lastUtilitySyncDate)
    }

    var oneCardSnapshot: OneCardSnapshot? { state.oneCardSnapshot }
    var selectedCardId: String? { state.selectedCardId }
    var lastOneCardSyncText: String { syncText(state.oneCardSnapshot?.updatedAt) }

    private func syncText(_ date: Date?) -> String {
        guard let date else { return "暂未更新" }
        let formatter = Calendar.current.isDateInToday(date)
            ? DormFormatters.hourMinute
            : DormFormatters.monthDayTime
        return "更新于 \(formatter.string(from: date))"
    }

    /// 缓存 getbindroom 结果；保留用户手动选择的房间，不被自动绑定列表覆盖。
    func applyBoundRooms(_ rooms: [SWAERoomSummary]) {
        var merged = rooms
        if let verify = state.selectedRoomVerify,
           !merged.contains(where: { $0.roomVerify == verify }),
           let name = state.selectedRoomName,
           !name.isEmpty {
            let meters = state.roomDetail?.roomVerify == verify
                ? (state.roomDetail?.meters ?? [])
                : []
            merged.append(
                SWAERoomSummary(
                    roomFullName: name,
                    roomVerify: verify,
                    accountNum: nil,
                    meterDetails: meters
                )
            )
        }
        state.boundRooms = merged
        if state.selectedRoomVerify == nil, let first = rooms.first {
            state.selectedRoomVerify = first.roomVerify
            state.selectedRoomName = first.roomFullName
        }
        if rooms.isEmpty, state.selectedRoomVerify == nil {
            state.roomDetail = nil
        }
        schedulePersistence()
    }

    func selectUtilityRoom(_ room: SWAERoomSummary) {
        state.selectedRoomVerify = room.roomVerify
        state.selectedRoomName = room.roomFullName
        state.roomDetail = nil
        state.boundRooms = state.boundRooms?.isEmpty == false ? state.boundRooms : [room]
        if let rooms = state.boundRooms, !rooms.contains(where: { $0.roomVerify == room.roomVerify }) {
            state.boundRooms = rooms + [room]
        }
        schedulePersistence()
    }

    func selectUtilityRoom(roomVerify: String, name: String) {
        state.selectedRoomVerify = roomVerify
        state.selectedRoomName = name
        state.roomDetail = nil
        schedulePersistence()
    }

    func applyRoomDetail(_ detail: SWAERoomDetail) {
        state.roomDetail = detail
        if !detail.roomVerify.isEmpty {
            state.selectedRoomVerify = detail.roomVerify
        }
        if !detail.roomFullName.isEmpty {
            state.selectedRoomName = detail.roomFullName
        }
        state.lastUtilitySyncDate = detail.updatedAt
        schedulePersistence()
    }

    func applyUtilityConfig(_ config: SWAEConfig, at date: Date = Date()) {
        state.utilityConfig = config
        state.utilityConfigUpdatedAt = date
        schedulePersistence()
    }

    func markUtilitySynced(at date: Date = Date()) {
        state.lastUtilitySyncDate = date
        schedulePersistence()
    }

    func clearUtilityData() {
        state.boundRooms = []
        state.selectedRoomVerify = nil
        state.selectedRoomName = nil
        state.roomDetail = nil
        state.lastUtilitySyncDate = nil
        state.utilityConfig = nil
        state.utilityConfigUpdatedAt = nil
        schedulePersistence()
    }

    // MARK: 登录状态

    func applyLogin(_ result: WMXYLoginResult, preserveExistingDevices: Bool = false) {
        if state.phone != result.phone {
            state.oneCardSnapshot = nil
            state.selectedCardId = nil
        }
        state.sessionId = result.sessionId
        state.sessionTimestamp = result.loginDate
        state.outid = result.outid
        state.userName = result.userName
        state.phone = result.phone
        state.isLoggedIn = true
        state.demoModeEnabled = false
        if !(preserveExistingDevices && result.devices.isEmpty) {
            state.devices = result.devices
        }
        state.history.removeAll { $0.isDemo }
        if let token = result.loginToken, !token.isEmpty,
           let userId = result.userId, !userId.isEmpty {
            CredentialVault.saveToken(phone: result.phone, userId: userId, token: token)
        }
        rebuildVisibleHistory()
        refreshCredentialFlags()
        schedulePersistence(immediate: true)
    }

    func setDemoMode(_ enabled: Bool) {
        guard !state.isLoggedIn else {
            state.demoModeEnabled = false
            state.history.removeAll { $0.isDemo }
            rebuildVisibleHistory()
            schedulePersistence()
            return
        }
        state.demoModeEnabled = enabled
        if !enabled {
            state.history.removeAll { $0.isDemo }
        }
        rebuildVisibleHistory()
        schedulePersistence()
    }

    func clearDemoHistory() {
        state.history.removeAll { $0.isDemo }
        rebuildVisibleHistory()
        schedulePersistence()
    }

    func updateDevices(_ devices: [DoorDevice]) {
        guard isLoggedIn else { return }
        state.devices = devices
        schedulePersistence()
    }

    func setRememberCredentials(_ enabled: Bool) {
        state.rememberCredentials = enabled
        if !enabled {
            CredentialVault.clear()
        }
        refreshCredentialFlags()
        schedulePersistence()
    }

    @discardableResult
    func saveAutoReloginPassword(_ password: String) -> Bool {
        guard let phone = state.phone, !phone.isEmpty, !password.isEmpty else {
            return false
        }
        CredentialVault.save(phone: phone, password: password)
        state.rememberCredentials = true
        refreshCredentialFlags()
        schedulePersistence(immediate: true)
        return true
    }

    func applyOneCardSnapshot(_ snapshot: OneCardSnapshot, cardId: String?) {
        var updated = state
        updated.oneCardSnapshot = snapshot
        updated.selectedCardId = cardId
        state = updated
        schedulePersistence()
    }

    func signOut() {
        state.isLoggedIn = false
        state.demoModeEnabled = false
        state.sessionId = nil
        state.sessionTimestamp = nil
        state.outid = nil
        state.userName = nil
        state.phone = nil
        state.devices = []
        state.boundRooms = []
        state.selectedRoomVerify = nil
        state.selectedRoomName = nil
        state.roomDetail = nil
        state.lastUtilitySyncDate = nil
        state.utilityConfig = nil
        state.utilityConfigUpdatedAt = nil
        state.oneCardSnapshot = nil
        state.selectedCardId = nil
        state.history.removeAll { $0.isDemo }
        CredentialVault.clear()
        CredentialVault.clearToken()
        rebuildVisibleHistory()
        refreshCredentialFlags()
        schedulePersistence(immediate: true)
    }

    // MARK: 历史记录

    func record(_ record: UnlockRecord) {
        if let first = state.history.first, record.date < first.date {
            state.history.append(record)
            state.history.sort { $0.date > $1.date }
        } else {
            state.history.insert(record, at: 0)
        }
        if state.history.count > 120 {
            state.history = Array(state.history.prefix(120))
        }
        rebuildVisibleHistory()
        schedulePersistence()
    }

    func clearHistory() {
        state.history.removeAll()
        rebuildVisibleHistory()
        schedulePersistence(immediate: true)
    }

    func deleteHistory(_ record: UnlockRecord) {
        state.history.removeAll { $0.id == record.id }
        rebuildVisibleHistory()
        schedulePersistence()
    }

    private func rebuildVisibleHistory() {
        visibleHistory = isDemoMode ? state.history : state.history.filter { !$0.isDemo }
    }

    private static func isDescendingByDate(_ records: [UnlockRecord]) -> Bool {
        guard records.count > 1 else { return true }
        for index in 1..<records.count where records[index - 1].date < records[index].date {
            return false
        }
        return true
    }

    // MARK: 后台队列防抖异步持久化

    private func schedulePersistence(immediate: Bool = false) {
        persistWorkItem?.cancel()
        let snapshot = state
        let defaults = self.defaults
        let key = self.stateKey
        let encoder = self.persistEncoder

        let workItem = DispatchWorkItem {
            guard let data = try? encoder.encode(snapshot) else { return }
            defaults.set(data, forKey: key)
        }
        persistWorkItem = workItem

        if immediate {
            persistQueue.async(execute: workItem)
        } else {
            persistQueue.asyncAfter(deadline: .now() + 0.25, execute: workItem)
        }
    }
}
