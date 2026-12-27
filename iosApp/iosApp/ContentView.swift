import SwiftUI

struct ContentView: View {
    var body: some View {
        VStack(spacing: 12) {
            Text("M-Music")
                .font(.largeTitle.bold())
            Text("Versi iOS — modul shared: lagu, artis, playlist, dan lirik sudah berjalan di atas Kotlin Multiplatform.")
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
                .padding(.horizontal, 24)
        }
    }
}
