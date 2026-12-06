import SwiftUI
import UIKit

struct VisualEffectBlurView: UIViewRepresentable {
    var style: UIBlurEffect.Style = .systemUltraThinMaterialDark

    func makeUIView(context: Context) -> UIVisualEffectView {
        return UIVisualEffectView(effect: UIBlurEffect(style: style))
    }

    func updateUIView(_ uiView: UIVisualEffectView, context: Context) {
        uiView.effect = UIBlurEffect(style: style)
    }
}

struct LiquidBottomNavBar: View {
    let isHomeSelected: Bool
    let isSearchSelected: Bool
    let isJamSelected: Bool
    let isLibrarySelected: Bool
    let isAccountSelected: Bool
    let isSupportSelected: Bool
    let onHomeClick: () -> Void
    let onSearchClick: () -> Void
    let onJamClick: () -> Void
    let onLibraryClick: () -> Void
    let onAccountClick: () -> Void
    let onSupportClick: () -> Void

    @ObservedObject var accountRepo = AccountRepository.shared
    @ObservedObject var jamEngine = ListenTogetherEngine.shared

    private let activeColor = Color.white
    private let inactiveColor = Color(hex: 0x8E8E93)
    private let charcoalBg = Color(hex: 0x181818)
    private let liveCyan = Color(hex: 0x06B6D4)

    var body: some View {
        VStack(spacing: 0) {
            Rectangle()
                .fill(Color.white.opacity(0.08))
                .frame(height: 0.5)

            HStack(spacing: 0) {
                // 1. Home
                Button(action: onHomeClick) {
                    VStack(spacing: 3) {
                        Image(systemName: "house")
                            .font(.system(size: 19, weight: isHomeSelected ? .medium : .regular))
                        Text("Home")
                            .font(.system(size: 10, weight: isHomeSelected ? .semibold : .regular))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                    }
                    .foregroundColor(isHomeSelected ? activeColor : inactiveColor)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .animation(.easeInOut(duration: 0.18), value: isHomeSelected)
                }
                .buttonStyle(.plain)

                // 2. Search
                Button(action: onSearchClick) {
                    VStack(spacing: 3) {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 19, weight: isSearchSelected ? .semibold : .regular))
                        Text("Search")
                            .font(.system(size: 10, weight: isSearchSelected ? .semibold : .regular))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                    }
                    .foregroundColor(isSearchSelected ? activeColor : inactiveColor)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .animation(.easeInOut(duration: 0.18), value: isSearchSelected)
                }
                .buttonStyle(.plain)

                // 3. Jam
                Button(action: onJamClick) {
                    VStack(spacing: 3) {
                        ZStack(alignment: .topTrailing) {
                            Image(systemName: "dot.radiowaves.left.and.right")
                                .font(.system(size: 18, weight: isJamSelected ? .medium : .regular))

                            if jamEngine.isInRoom {
                                Circle()
                                    .fill(liveCyan)
                                    .frame(width: 7, height: 7)
                                    .offset(x: 5, y: -2)
                            }
                        }
                        HStack(spacing: 3) {
                            Text("Jam")
                                .font(.system(size: 10, weight: isJamSelected ? .semibold : .regular))
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)

                            if jamEngine.isInRoom {
                                Text("LIVE")
                                    .font(.system(size: 6, weight: .black))
                                    .foregroundColor(liveCyan)
                                    .padding(.horizontal, 2)
                                    .padding(.vertical, 0.5)
                                    .background(liveCyan.opacity(0.2))
                                    .cornerRadius(2)
                            }
                        }
                    }
                    .foregroundColor(isJamSelected ? activeColor : (jamEngine.isInRoom ? liveCyan : inactiveColor))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .animation(.easeInOut(duration: 0.18), value: isJamSelected)
                }
                .buttonStyle(.plain)

                // 4. Library
                Button(action: onLibraryClick) {
                    VStack(spacing: 3) {
                        Image(systemName: "play.square.stack")
                            .font(.system(size: 19, weight: isLibrarySelected ? .medium : .regular))
                        Text("Library")
                            .font(.system(size: 10, weight: isLibrarySelected ? .semibold : .regular))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                    }
                    .foregroundColor(isLibrarySelected ? activeColor : inactiveColor)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .animation(.easeInOut(duration: 0.18), value: isLibrarySelected)
                }
                .buttonStyle(.plain)

                // 5. Account
                Button(action: onAccountClick) {
                    VStack(spacing: 3) {
                        accountAvatarView
                            .frame(width: 21, height: 21)
                        Text("Account")
                            .font(.system(size: 10, weight: isAccountSelected ? .semibold : .regular))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                    }
                    .foregroundColor(isAccountSelected ? activeColor : inactiveColor)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .animation(.easeInOut(duration: 0.18), value: isAccountSelected)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 4)
            .frame(height: 54)
        }
        .background(charcoalBg.ignoresSafeArea(edges: .bottom))
    }

    @ViewBuilder
    private var accountAvatarView: some View {
        if accountRepo.isIncognito {
            Image(systemName: "eye.slash")
                .font(.system(size: 17))
                .foregroundColor(isAccountSelected ? activeColor : inactiveColor)
        } else if let acc = accountRepo.currentAccount {
            if let urlStr = acc.avatarUrl, let url = URL(string: urlStr) {
                AsyncImage(url: url) { img in
                    img.resizable().aspectRatio(contentMode: .fill)
                } placeholder: {
                    Circle().fill(Color(argbHex: acc.avatarBgColorHex))
                }
                .frame(width: 21, height: 21)
                .clipShape(Circle())
                .overlay(Circle().strokeBorder(Color.white.opacity(isAccountSelected ? 1.0 : 0.28), lineWidth: isAccountSelected ? 1.5 : 1))
            } else {
                Text(acc.initial)
                    .font(.system(size: 10, weight: .bold))
                    .foregroundColor(.white)
                    .frame(width: 21, height: 21)
                    .background(Color(argbHex: acc.avatarBgColorHex))
                    .clipShape(Circle())
                    .overlay(Circle().strokeBorder(Color.white.opacity(isAccountSelected ? 1.0 : 0.28), lineWidth: isAccountSelected ? 1.5 : 1))
            }
        } else {
            Image(systemName: "person.crop.circle")
                .font(.system(size: 19, weight: isAccountSelected ? .medium : .regular))
                .foregroundColor(isAccountSelected ? activeColor : inactiveColor)
        }
    }
}
