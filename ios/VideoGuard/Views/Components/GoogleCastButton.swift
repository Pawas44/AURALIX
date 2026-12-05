import AVKit
import SwiftUI

struct GoogleCastButton: View {
    var tint: Color = .white

    var body: some View {
        ZStack {
            AirPlayRoutePickerRepresentable(tintColor: UIColor(tint))
                .frame(width: 28, height: 28)
        }
    }
}

struct AirPlayRoutePickerRepresentable: UIViewRepresentable {
    var tintColor: UIColor = .white

    func makeUIView(context: Context) -> AVRoutePickerView {
        let picker = AVRoutePickerView()
        picker.tintColor = tintColor
        picker.activeTintColor = UIColor(red: 56/255, green: 189/255, blue: 248/255, alpha: 1.0)
        picker.prioritizesVideoDevices = false
        return picker
    }

    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {
        uiView.tintColor = tintColor
    }
}
