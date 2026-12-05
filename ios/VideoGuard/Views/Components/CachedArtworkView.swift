import SwiftUI
import UIKit

final class ArtworkMemoryCache {
    static let shared = ArtworkMemoryCache()

    private let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.countLimit = 400
        c.totalCostLimit = 96 * 1024 * 1024
        return c
    }()

    private let urlSession: URLSession = {
        let config = URLSessionConfiguration.default
        config.urlCache = URLCache(memoryCapacity: 32 * 1024 * 1024, diskCapacity: 160 * 1024 * 1024, diskPath: "auralix_artwork_cache")
        config.requestCachePolicy = .returnCacheDataElseLoad
        config.timeoutIntervalForRequest = 10
        return URLSession(configuration: config)
    }()

    private init() {}

    func image(for key: String) -> UIImage? {
        cache.object(forKey: key as NSString)
    }

    func store(_ image: UIImage, for key: String) {
        let cost = Int(image.size.width * image.size.height * image.scale * 4)
        cache.setObject(image, forKey: key as NSString, cost: max(cost, 1))
    }

    func fetchImage(urlString: String, videoId: String = "") async -> UIImage? {
        let primary = ArtworkUrlHelper.getHighResArtworkUrl(urlString, videoId: videoId)
        guard !primary.isEmpty else { return nil }
        if let hit = image(for: primary) { return hit }

        var candidates = [primary]
        if primary.contains("w800-h800") {
            candidates.append(primary.replacingOccurrences(of: "w800-h800", with: "w544-h544"))
        }
        if primary.contains("mzstatic.com") && primary.contains("/800x800bb") {
            candidates.append(primary.replacingOccurrences(of: "/800x800bb", with: "/600x600bb"))
        }
        if !urlString.isEmpty && urlString != primary {
            candidates.append(urlString)
        }
        if videoId.count == 11 {
            candidates.append("https://i.ytimg.com/vi/\(videoId)/hqdefault.jpg")
        }

        for cand in candidates {
            guard let url = URL(string: cand) else { continue }
            do {
                let (data, resp) = try await urlSession.data(from: url)
                if let http = resp as? HTTPURLResponse, !(200...299).contains(http.statusCode) { continue }
                if let img = UIImage(data: data) {
                    store(img, for: primary)
                    return img
                }
            } catch {
                continue
            }
        }
        return nil
    }
}

struct CachedArtworkView: View {
    let url: String
    var videoId: String = ""
    var cornerRadius: CGFloat = 8
    var contentMode: ContentMode = .fill

    @State private var loadedImage: UIImage? = nil
    @State private var currentUrlKey: String = ""

    var body: some View {
        let resolvedUrl = ArtworkUrlHelper.getHighResArtworkUrl(url, videoId: videoId)
        Group {
            if let img = loadedImage ?? ArtworkMemoryCache.shared.image(for: resolvedUrl) {
                Image(uiImage: img)
                    .resizable()
                    .aspectRatio(contentMode: contentMode)
            } else {
                ZStack {
                    Rectangle().fill(Color(hex: 0x22232E))
                    Image(systemName: "music.note")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundColor(.white.opacity(0.25))
                }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        .task(id: resolvedUrl) {
            if resolvedUrl != currentUrlKey {
                currentUrlKey = resolvedUrl
                if let cached = ArtworkMemoryCache.shared.image(for: resolvedUrl) {
                    loadedImage = cached
                } else {
                    loadedImage = nil
                    let img = await ArtworkMemoryCache.shared.fetchImage(urlString: url, videoId: videoId)
                    if !Task.isCancelled, resolvedUrl == currentUrlKey {
                        loadedImage = img
                    }
                }
            }
        }
    }
}

/// Reusable double-tap-to-like overlay with animated heart burst.
/// Keeps single tap isolated from double-tap so playback is never triggered twice.
struct DoubleTapLikeArtwork<Content: View>: View {
    let track: VideoItem
    let onSingleTap: (() -> Void)?
    let content: () -> Content

    @ObservedObject private var userData = UserDataRepository.shared
    @State private var showHeartBurst = false
    @State private var burstLikedState = true
    @State private var burstScale: CGFloat = 0.45

    init(
        track: VideoItem,
        onSingleTap: (() -> Void)? = nil,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.track = track
        self.onSingleTap = onSingleTap
        self.content = content
    }

    var body: some View {
        ZStack {
            content()

            if showHeartBurst {
                Image(systemName: burstLikedState ? "heart.fill" : "heart.slash.fill")
                    .font(.system(size: 32, weight: .bold))
                    .foregroundColor(burstLikedState ? Color(hex: 0x3EA6FF) : Color.white.opacity(0.85))
                    .shadow(color: .black.opacity(0.55), radius: 8, x: 0, y: 2)
                    .scaleEffect(burstScale)
                    .transition(.opacity)
                    .allowsHitTesting(false)
            }
        }
        .contentShape(Rectangle())
        .highPriorityGesture(
            TapGesture(count: 2).onEnded {
                let wasLiked = userData.isLiked(track.id)
                userData.toggleLike(track)
                let impact = UIImpactFeedbackGenerator(style: .medium)
                impact.impactOccurred()

                burstLikedState = !wasLiked
                burstScale = 0.45
                withAnimation(.spring(response: 0.28, dampingFraction: 0.55)) {
                    showHeartBurst = true
                    burstScale = 1.15
                }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.65) {
                    withAnimation(.easeOut(duration: 0.2)) {
                        showHeartBurst = false
                    }
                }
            }
        )
        .onTapGesture(count: 1) {
            onSingleTap?()
        }
    }
}
