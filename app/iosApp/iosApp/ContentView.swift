import SwiftUI
import SharedUi

/// アプリの画面。Debug/Releaseとも本体UI（Compose Multiplatform）が画面全体を占める。
struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea()
    }
}

/// :ui の ComposeUIViewController（MainViewController）を埋め込む UIViewControllerRepresentable。
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(windowControlsMeter: WindowControlsRegionMeter())
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

/// iPadのウィンドウ表示では、左上の操作ボタンを避ける分がsafe areaとは別枠で報告される。
/// ボタンが重ならない表示（全画面・iPhone）では縦の増分がなく、どちらも0になる。
private final class WindowControlsRegionMeter: WindowControlsMeter {
    func width(view: UIView) -> Double {
        guard #available(iOS 26.0, *), height(view: view) > 0 else { return 0 }
        let beside = view.edgeInsets(for: .safeArea(cornerAdaptation: .horizontal)).left
        return max(0, beside - view.safeAreaInsets.left)
    }

    func height(view: UIView) -> Double {
        guard #available(iOS 26.0, *), view.traitCollection.userInterfaceIdiom == .pad else { return 0 }
        let below = view.edgeInsets(for: .safeArea(cornerAdaptation: .vertical)).top
        return max(0, below - view.safeAreaInsets.top)
    }
}

#Preview {
    ContentView()
}
