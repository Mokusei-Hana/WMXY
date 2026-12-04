//
//  CampusCardView.swift
//  DormHome
//
//  校园一卡通完整只读页面：Liquid Glass 质感、多卡切换、待领补助、钱包细分与按月消费流水。
//

import SwiftUI

struct CampusCardView: View {
    @Environment(DormStore.self) private var store
    @Environment(DormAppModel.self) private var model
    @Environment(\.colorScheme) private var scheme

    @State private var demoSelectedMonth: OneCardYearMonth = .current
    @State private var isBreakdownExpanded = false

    private var isDemo: Bool { store.isDemoMode }
    private var isLoggedIn: Bool { store.isLoggedIn }

    private var activeMonth: OneCardYearMonth {
        isDemo ? demoSelectedMonth : model.selectedMonth
    }

    private var snapshot: OneCardSnapshot? {
        if isDemo { return .demo }
        return model.cardOverview ?? store.oneCardSnapshot
    }

    private var multiCards: [OneCardAccount] {
        if isDemo { return OneCardSnapshot.demo.multiCards }
        if !model.multiCards.isEmpty { return model.multiCards }
        return snapshot?.multiCards ?? []
    }

    private var trades: [OneCardTradeItem] {
        if isDemo { return OneCardTradeItem.demoList(for: demoSelectedMonth) }
        return model.trades
    }

    private var recentMonths: [OneCardYearMonth] {
        OneCardYearMonth.recentMonths(count: 6)
    }

    private var isRefreshingAny: Bool {
        model.isLoadingCard || model.isLoadingTrades
    }

    private var monthlyExpense: Double {
        trades.filter(\.isExpense).reduce(0) { $0 + $1.amount }
    }

    private var monthlyIncome: Double {
        trades.filter { !$0.isExpense }.reduce(0) { $0 + $1.amount }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: AppTheme.moduleSpacing) {
                cardHero

                if !isLoggedIn && !isDemo {
                    unauthenticatedPrompt
                } else {
                    if !isDemo, let error = model.cardError {
                        errorBanner(message: error)
                    }

                    if let breakdown = snapshot?.walletBreakdown, breakdown.hasAnyValue {
                        walletBreakdownCard(breakdown)
                    }

                    monthlyOverviewSection
                    tradesSection
                }
            }
            .padding(.horizontal, AppTheme.screenPadding)
            .padding(.top, 10)
            .padding(.bottom, 56)
        }
        .scrollIndicators(.hidden)
        .scrollEdgeEffectStyle(.soft, for: .top)
        .containerBackground(.clear, for: .navigation)
        .navigationTitle("校园一卡通")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .fontDesign(.rounded)
        .toolbar {
            if isLoggedIn {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        Haptics.impact(.light)
                        Task { await model.refreshOneCard(silent: false) }
                    } label: {
                        if isRefreshingAny {
                            ProgressView()
                                .controlSize(.small)
                        } else {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 14, weight: .semibold))
                        }
                    }
                    .disabled(isRefreshingAny)
                    .accessibilityLabel("刷新校园一卡通")
                }
            }
        }
        .refreshable {
            guard isLoggedIn else { return }
            await model.refreshOneCard(silent: false)
        }
        .task(id: isLoggedIn) {
            guard isLoggedIn else { return }
            if model.cardOverview == nil && !model.isLoadingCard {
                await model.refreshOneCard(silent: true)
            } else if model.trades.isEmpty && !model.isLoadingTrades && model.tradesError == nil {
                await model.loadOneCardTrades(month: model.selectedMonth, reset: true)
            }
        }
    }

    // MARK: - 1. 校园卡主视觉卡片

    private var cardHero: some View {
        let info = snapshot?.info
        let schoolTitle = (info?.schoolName.isEmpty == false) ? info!.schoolName : "校园一卡通"
        let balanceLabel = (info?.customerCode == "2888") ? "主钱包余额" : "卡内余额"
        let balanceText: String = {
            if let info { return formatMoney(info.totalBalance) }
            if model.isLoadingCard { return "…" }
            return "—"
        }()

        let statusDotColor: Color = {
            if isDemo { return AppTheme.warningAmber }
            guard let status = info?.status else { return .white.opacity(0.65) }
            switch status {
            case .normal: return AppTheme.onlineGreen
            case .lost, .disabled: return AppTheme.dangerRed
            case .frozen, .gray: return AppTheme.warningAmber
            default: return .white.opacity(0.75)
            }
        }()

        let statusLabel: String = {
            if isDemo { return "演示数据" }
            if !isLoggedIn { return "未登录" }
            if let status = info?.status { return status.label }
            if model.isLoadingCard { return "同步中" }
            return "待刷新"
        }()

        return VStack(alignment: .leading, spacing: 16) {
            // 顶部：学校名 + 多卡切换 Menu + 状态胶囊
            HStack(spacing: 8) {
                if multiCards.count > 1 {
                    Menu {
                        ForEach(multiCards) { card in
                            let selectedID = model.selectedCardId ?? store.selectedCardId
                            let isSelected = card.id == selectedID || (selectedID == nil && card.isDefault)
                            Button {
                                guard !isDemo else { return }
                                Haptics.impact(.light)
                                Task { await model.switchOneCard(cardId: card.id) }
                            } label: {
                                if isSelected {
                                    Label(card.cardName.isEmpty ? "校园卡 \(card.id)" : card.cardName, systemImage: "checkmark")
                                } else {
                                    Text(card.cardName.isEmpty ? "校园卡 \(card.id)" : card.cardName)
                                }
                            }
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "graduationcap.fill")
                                .font(.system(size: 12, weight: .semibold))
                            Text(schoolTitle)
                                .font(.system(size: 13, weight: .semibold, design: .rounded))
                                .lineLimit(1)
                            Image(systemName: "chevron.up.chevron.down")
                                .font(.system(size: 10, weight: .bold))
                                .foregroundStyle(.white.opacity(0.85))
                        }
                        .foregroundStyle(.white.opacity(0.95))
                    }
                } else {
                    HStack(spacing: 6) {
                        Image(systemName: "graduationcap.fill")
                            .font(.system(size: 12, weight: .semibold))
                        Text(schoolTitle)
                            .font(.system(size: 13, weight: .semibold, design: .rounded))
                            .lineLimit(1)
                    }
                    .foregroundStyle(.white.opacity(0.95))
                }

                Spacer(minLength: 4)

                HStack(spacing: 5) {
                    Circle()
                        .fill(statusDotColor)
                        .frame(width: 6, height: 6)
                    Text(statusLabel)
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(.white)
                }
                .padding(.horizontal, 9)
                .padding(.vertical, 4)
                .background(Capsule(style: .continuous).fill(.white.opacity(0.18)))
                .overlay {
                    Capsule(style: .continuous)
                        .strokeBorder(.white.opacity(0.24), lineWidth: 0.6)
                }
            }

            // 中部：余额 + 补助 / 待领款胶囊
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text(balanceLabel)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(.white.opacity(0.78))
                    Spacer()
                    if isLoggedIn || isDemo {
                        Text(isDemo ? "演示数据" : store.lastOneCardSyncText)
                            .font(.system(size: 11))
                            .foregroundStyle(.white.opacity(0.68))
                    }
                }

                HStack(alignment: .firstTextBaseline, spacing: 4) {
                    Text("¥")
                        .font(.system(size: 20, weight: .semibold, design: .rounded))
                    Text(balanceText)
                        .font(.system(size: 40, weight: .bold, design: .rounded))
                        .monospacedDigit()
                        .contentTransition(.numericText())
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                }
                .foregroundStyle(.white)

                let hasSubsidy = (info?.subsidyFare ?? 0) > 0.004
                let unclaimed = snapshot?.unclaimed
                let hasUnclaimed = (unclaimed?.count ?? 0) > 0 && (unclaimed?.totalAmount ?? 0) > 0.004

                if hasSubsidy || hasUnclaimed {
                    HStack(spacing: 8) {
                        if hasSubsidy, let info {
                            let prefix = info.customerCode == "2888" ? "补助" : "含补助"
                            Text("\(prefix) ¥\(formatMoney(info.subsidyFare))")
                                .font(.system(size: 11, weight: .medium, design: .rounded))
                                .monospacedDigit()
                                .foregroundStyle(.white.opacity(0.95))
                                .padding(.horizontal, 9)
                                .padding(.vertical, 3)
                                .background(Capsule(style: .continuous).fill(.white.opacity(0.16)))
                        }

                        if hasUnclaimed, let unclaimed {
                            Text("待领 ¥\(formatMoney(unclaimed.totalAmount)) · \(unclaimed.count)笔")
                                .font(.system(size: 11, weight: .semibold, design: .rounded))
                                .monospacedDigit()
                                .foregroundStyle(Color(hex: 0xFEF3C7))
                                .padding(.horizontal, 9)
                                .padding(.vertical, 3)
                                .background(Capsule(style: .continuous).fill(Color(hex: 0xFBBF24).opacity(0.28)))
                                .overlay {
                                    Capsule(style: .continuous)
                                        .strokeBorder(Color(hex: 0xFDE68A).opacity(0.55), lineWidth: 0.6)
                                }
                        }
                    }
                    .padding(.top, 2)
                }
            }

            // 底部：持卡人 · 卡号 + 有效期 + NFC 图标
            HStack(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 2) {
                    let displayName = (info?.holderName.isEmpty == false ? info?.holderName : nil)
                        ?? store.userName
                        ?? (isLoggedIn ? "已登录" : "未登录")
                    let holderLine: String = {
                        if let outid = info?.outid, !outid.isEmpty {
                            return "\(displayName) · \(outid)"
                        }
                        return displayName
                    }()

                    Text(holderLine)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(.white)
                        .lineLimit(1)

                    if let expiry = info?.expiryDate, !expiry.isEmpty {
                        Text("有效期至 \(expiry)")
                            .font(.system(size: 11))
                            .foregroundStyle(.white.opacity(0.72))
                            .lineLimit(1)
                    }
                }

                Spacer()

                Image(systemName: "wave.3.right")
                    .font(.system(size: 18, weight: .medium))
                    .foregroundStyle(.white.opacity(0.88))
            }
        }
        .padding(22)
        .background {
            ZStack {
                RoundedRectangle(cornerRadius: AppTheme.heroCorner, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [Color(hex: 0x6D28D9), Color(hex: 0x9333EA), Color(hex: 0x4F46E5)],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
                RadialGradient(
                    colors: [.white.opacity(0.22), .clear],
                    center: .topTrailing,
                    startRadius: 8,
                    endRadius: 210
                )
                .clipShape(RoundedRectangle(cornerRadius: AppTheme.heroCorner, style: .continuous))
            }
        }
        .overlay {
            RoundedRectangle(cornerRadius: AppTheme.heroCorner, style: .continuous)
                .strokeBorder(.white.opacity(0.24), lineWidth: 0.8)
        }
        .shadow(color: AppTheme.campusPurple.opacity(scheme == .dark ? 0.34 : 0.24), radius: 22, y: 10)
    }

    // MARK: - 2. 未登录引导卡片

    private var unauthenticatedPrompt: some View {
        VStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill(AppTheme.campusPurple.opacity(0.16))
                    .frame(width: 44, height: 44)
                Image(systemName: "creditcard.fill")
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundStyle(AppTheme.campusPurple)
            }

            Text("登录后查看校园一卡通")
                .font(.system(size: 16, weight: .semibold, design: .rounded))

            Text("复用完美校园登录态，实时查询余额、待领补助与月度消费流水")
                .font(.system(size: 12))
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)

            Button {
                Haptics.impact(.light)
                model.openLogin()
            } label: {
                Text("登录完美校园账号")
                    .font(.system(size: 14, weight: .semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
            }
            .buttonStyle(.glassProminent)
            .tint(AppTheme.campusPurple)
            .padding(.top, 4)
        }
        .padding(20)
        .frame(maxWidth: .infinity)
        .dormGlassCard(corner: AppTheme.tileCorner)
    }

    // MARK: - 3. 概览错误横幅

    private func errorBanner(message: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(AppTheme.dangerRed)

            Text(message)
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(.primary)
                .lineLimit(2)

            Spacer(minLength: 4)

            Button {
                Haptics.impact(.light)
                Task { await model.refreshOneCard(silent: false) }
            } label: {
                Text("重试")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AppTheme.campusPurple)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Capsule(style: .continuous).fill(AppTheme.campusPurple.opacity(0.15)))
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .dormGlassCard(corner: 20, shadow: false)
    }

    // MARK: - 4. 钱包资产细分（可折叠）

    private func walletBreakdownCard(_ breakdown: OneCardWalletBreakdown) -> some View {
        let items: [(String, Double)] = {
            var list: [(String, Double)] = []
            if let v = breakdown.cardMainFare { list.append(("卡主钱包", v)) }
            if let v = breakdown.onlineMainFare { list.append(("线上主钱包", v)) }
            if let v = breakdown.cardSubsidyFare { list.append(("卡补助", v)) }
            if let v = breakdown.onlineSubsidyFare { list.append(("线上补助", v)) }
            if let v = breakdown.frozenFare { list.append(("冻结金额", v)) }
            if list.isEmpty, let v = breakdown.balance { list.append(("账户余额", v)) }
            return list
        }()

        return VStack(alignment: .leading, spacing: 0) {
            Button {
                withAnimation(AppTheme.stateSpring) {
                    isBreakdownExpanded.toggle()
                }
                Haptics.impact(.light)
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "wallet.bifold.fill")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AppTheme.campusPurple)
                    Text("钱包资产细分")
                        .font(.system(size: 14, weight: .semibold, design: .rounded))
                        .foregroundStyle(.primary)
                    Spacer()
                    HStack(spacing: 3) {
                        Text(isBreakdownExpanded ? "收起" : "展开")
                        Image(systemName: isBreakdownExpanded ? "chevron.up" : "chevron.down")
                            .font(.system(size: 10, weight: .bold))
                    }
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(.secondary)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 14)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if isBreakdownExpanded {
                VStack(alignment: .leading, spacing: 12) {
                    Divider()

                    LazyVGrid(
                        columns: [
                            GridItem(.flexible(), spacing: 12),
                            GridItem(.flexible(), spacing: 12)
                        ],
                        alignment: .leading,
                        spacing: 12
                    ) {
                        ForEach(Array(items.enumerated()), id: \.offset) { _, pair in
                            VStack(alignment: .leading, spacing: 2) {
                                Text(pair.0)
                                    .font(.system(size: 11))
                                    .foregroundStyle(.secondary)
                                Text("¥\(formatMoney(pair.1))")
                                    .font(.system(size: 15, weight: .semibold, design: .rounded))
                                    .monospacedDigit()
                            }
                        }
                    }

                    if let syncDate = breakdown.lastFareDate, !syncDate.isEmpty {
                        Text("最后同步：\(syncDate)")
                            .font(.system(size: 11))
                            .foregroundStyle(.tertiary)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 14)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .dormGlassCard(corner: 22, shadow: false)
    }

    // MARK: - 5. 月份切换与月度收支统计

    private var monthlyOverviewSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("消费流水")
                .font(.system(size: 17, weight: .semibold, design: .rounded))
                .padding(.horizontal, 4)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(recentMonths) { month in
                        let selected = month == activeMonth
                        Button {
                            Haptics.impact(.light)
                            if isDemo {
                                withAnimation(AppTheme.stateSpring) {
                                    demoSelectedMonth = month
                                }
                            } else if month != model.selectedMonth {
                                Task { await model.loadOneCardTrades(month: month, reset: true) }
                            }
                        } label: {
                            Text(month.shortTitle)
                                .font(.system(size: 12, weight: .semibold, design: .rounded))
                                .foregroundStyle(selected ? AppTheme.campusPurple : Color.secondary)
                                .padding(.horizontal, 14)
                                .padding(.vertical, 7)
                                .background {
                                    Capsule(style: .continuous)
                                        .fill(selected ? AppTheme.campusPurple.opacity(0.16) : Color.primary.opacity(0.05))
                                }
                                .overlay {
                                    Capsule(style: .continuous)
                                        .strokeBorder(
                                            selected ? AppTheme.campusPurple.opacity(0.45) : .clear,
                                            lineWidth: 1
                                        )
                                }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            HStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("当月支出")
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                    Text("¥\(formatMoney(monthlyExpense))")
                        .font(.system(size: 20, weight: .bold, design: .rounded))
                        .monospacedDigit()
                        .contentTransition(.numericText())
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Divider()
                    .frame(height: 30)
                    .padding(.horizontal, 14)

                VStack(alignment: .leading, spacing: 2) {
                    Text("当月收入")
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                    Text("¥\(formatMoney(monthlyIncome))")
                        .font(.system(size: 20, weight: .bold, design: .rounded))
                        .monospacedDigit()
                        .foregroundStyle(AppTheme.onlineGreen)
                        .contentTransition(.numericText())
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Text("\(trades.count) 笔")
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(.tertiary)
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 14)
            .dormGlassCard(corner: 22, shadow: false)
        }
    }

    // MARK: - 6. 消费流水列表

    @ViewBuilder
    private var tradesSection: some View {
        if !isDemo && model.isLoadingTrades && trades.isEmpty {
            VStack(spacing: 10) {
                ProgressView()
                Text("正在加载消费流水…")
                    .font(.system(size: 12))
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 32)
            .dormGlassCard(corner: AppTheme.tileCorner, shadow: false)
        } else if !isDemo, let error = model.tradesError, trades.isEmpty {
            VStack(spacing: 10) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.system(size: 22))
                    .foregroundStyle(AppTheme.dangerRed)
                Text(error)
                    .font(.system(size: 13, weight: .medium))
                    .multilineTextAlignment(.center)
                Button {
                    Haptics.impact(.light)
                    Task { await model.loadOneCardTrades(month: activeMonth, reset: true) }
                } label: {
                    Text("重新加载")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AppTheme.campusPurple)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background(Capsule(style: .continuous).fill(AppTheme.campusPurple.opacity(0.16)))
                }
                .buttonStyle(.plain)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 26)
            .padding(.horizontal, 16)
            .dormGlassCard(corner: AppTheme.tileCorner, shadow: false)
        } else if trades.isEmpty {
            VStack(spacing: 6) {
                Image(systemName: "clock.arrow.circlepath")
                    .font(.system(size: 24, weight: .light))
                    .foregroundStyle(.tertiary)
                Text("本月暂无消费记录")
                    .font(.system(size: 14, weight: .semibold))
                Text("可切换其他月份查看历史流水")
                    .font(.system(size: 12))
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 32)
            .dormGlassCard(corner: AppTheme.tileCorner, shadow: false)
        } else {
            VStack(spacing: 12) {
                VStack(spacing: 0) {
                    ForEach(Array(trades.enumerated()), id: \.element.id) { index, item in
                        tradeRow(item)
                        if index < trades.count - 1 {
                            Divider()
                                .padding(.horizontal, 16)
                        }
                    }
                }
                .dormGlassCard(corner: AppTheme.tileCorner, shadow: false)

                if !isDemo && model.hasMoreTrades {
                    Button {
                        Haptics.impact(.light)
                        Task { await model.loadMoreOneCardTrades() }
                    } label: {
                        HStack(spacing: 6) {
                            if model.isLoadingMoreTrades {
                                ProgressView()
                                    .controlSize(.small)
                            } else {
                                Text("加载更多")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(AppTheme.campusPurple)
                            }
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .dormGlassCard(corner: 18, interactive: true, shadow: false)
                    }
                    .buttonStyle(.plain)
                    .disabled(model.isLoadingMoreTrades)
                }
            }
        }
    }

    private func tradeRow(_ item: OneCardTradeItem) -> some View {
        let tint = item.isExpense ? AppTheme.campusPurple : AppTheme.onlineGreen
        let amountText = (item.isExpense ? "-¥" : "+¥") + formatMoney(item.amount)

        return HStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill(tint.opacity(0.14))
                    .frame(width: 36, height: 36)
                Image(systemName: item.isExpense ? "creditcard.fill" : "plus.circle.fill")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(tint)
            }

            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(item.title.isEmpty ? "校园卡交易" : item.title)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(1)

                    if !item.cardTypeLabel.isEmpty {
                        Text(item.cardTypeLabel)
                            .font(.system(size: 10, weight: .medium))
                            .foregroundStyle(.secondary)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Capsule(style: .continuous).fill(Color.primary.opacity(0.055)))
                    }
                }

                if !item.terminalName.isEmpty {
                    Text(item.terminalName)
                        .font(.system(size: 12))
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }

                Text(item.tradeTime.isEmpty ? item.payTime : item.tradeTime)
                    .font(.system(size: 11))
                    .foregroundStyle(.tertiary)
                    .lineLimit(1)
            }

            Spacer(minLength: 6)

            Text(amountText)
                .font(.system(size: 16, weight: .bold, design: .rounded))
                .monospacedDigit()
                .foregroundStyle(item.isExpense ? Color.primary : AppTheme.onlineGreen)
                .lineLimit(1)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 13)
    }

    private func formatMoney(_ value: Double) -> String {
        String(format: "%.2f", value)
    }
}
