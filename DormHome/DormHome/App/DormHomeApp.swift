//
//  DormHomeApp.swift
//  DormHome
//
//  宿享 · 智能宿舍生活
//

import SwiftUI

@main
struct DormHomeApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store: DormStore
    @State private var model: DormAppModel

    init() {
        let store = DormStore()
        _store = State(initialValue: store)
        _model = State(initialValue: DormAppModel(store: store))
    }

    var body: some Scene {
        WindowGroup {
            MainTabView()
                .environment(store)
                .environment(model)
                .preferredColorScheme(store.themeMode.colorScheme)
                .tint(AppTheme.actionBlue)
                .onChange(of: scenePhase) { _, newPhase in
                    if newPhase == .active {
                        model.handleSceneDidBecomeActive()
                    }
                }
        }
    }
}
