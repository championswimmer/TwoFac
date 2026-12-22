import UIKit
import SwiftUI
import TwoFacUIKit

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
    }
}

struct ContentView: View {
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        ComposeView()
            .ignoresSafeArea(.keyboard) // Compose has own keyboard handler
            .onAppear {
                MainViewControllerKt.onIosApplicationStart()
            }
            .onChange(of: scenePhase) { phase in
                if phase == .active {
                    MainViewControllerKt.onIosApplicationForeground()
                }
            }
            .onReceive(
                NotificationCenter.default.publisher(
                    for: UIApplication.didBecomeActiveNotification
                )
            ) { _ in
                MainViewControllerKt.onIosApplicationForeground()
            }
    }
}
