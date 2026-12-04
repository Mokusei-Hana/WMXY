//
//  MainTabView.swift
//  DormHome
//
//  3 Tab 原生悬浮液态玻璃导航 + 全局 Toast + 登录 Sheet。
//

import SwiftUI

enum AppTab: Hashable {
    case home
    case life
    case settings
}

struct MainTabView: View {
    @Environment(DormStore.self) private var store
    @Environment(DormAppModel.self) private var model
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        @Bindable var bindableModel = model

        ZStack {
            AmbientBackgroundView(state: model.doorState)

            TabView(selection: $bindableModel.selectedTab) {
                Tab("首页", systemImage: "house.fill", value: AppTab.home) {
                    HomeView()
                }

                Tab("生活", systemImage: "square.grid.2x2.fill", value: AppTab.life) {
                    LifeView()
                }

                Tab("设置", systemImage: "gearshape.fill", value: AppTab.settings) {
                    SettingsView()
                }
            }
            .tint(AppTheme.actionBlue)
            .fontDesign(.rounded)
            .overlay(alignment: .top) {
                toastOverlay
            }
            .sheet(isPresented: $bindableModel.showLogin) {
                LoginSheetView()
            }
        }
    }

    // MARK: - Toast

    private var toastOverlay: some View {
        VStack {
            if let toast = model.toast {
                HStack(spacing: 8) {
                    Image(systemName: toast.style.symbol)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(toast.style.tint)
                    Text(toast.message)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(2)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 11)
                .glassEffect(.regular, in: Capsule(style: .continuous))
                .overlay {
                    Capsule(style: .continuous)
                        .strokeBorder(AppTheme.glassStroke(scheme: scheme), lineWidth: 0.8)
                }
                .shadow(color: AppTheme.cardShadow(scheme: scheme), radius: 16, y: 6)
                .id(toast.id)
                .transition(.move(edge: .top).combined(with: .opacity))
                .padding(.top, 4)
            }
            Spacer(minLength: 0)
        }
        .animation(.spring(response: 0.4, dampingFraction: 0.82), value: model.toast)
        .padding(.horizontal, AppTheme.screenPadding)
        .allowsHitTesting(false)
    }
}

#Preview {
    MainTabViewPreview()
}

private struct MainTabViewPreview: View {
    @State private var store: DormStore
    @State private var model: DormAppModel

    init() {
        let store = DormStore()
        _store = State(initialValue: store)
        _model = State(initialValue: DormAppModel(store: store))
    }

    var body: some View {
        MainTabView()
            .environment(store)
            .environment(model)
    }
}
