import SwiftUI

private struct TopRoundedShape: Shape {
    var radius: CGFloat = 10

    func path(in rect: CGRect) -> Path {
        let path = UIBezierPath(
            roundedRect: rect,
            byRoundingCorners: [.topLeft, .topRight],
            cornerRadii: CGSize(width: radius, height: radius)
        )
        return Path(path.cgPath)
    }
}

struct MiniPlayer: View {
    let appMode: AppMode
    var contentAlpha: Double = 1.0
    var thumbAlpha: Double = 1.0
    let onClick: () -> Void

    @ObservedObject var playbackService = MediaPlaybackService.shared

    var body: some View {
        if let track = playbackService.currentTrack {
            let isMusic = appMode == .youtubeMusic
            let progress: Double = playbackService.durationSeconds > 0
                ? min(1.0, max(0.0, playbackService.currentTimeSeconds / playbackService.durationSeconds))
                : 0.0

            VStack(spacing: 0) {
                Rectangle()
                    .fill(Color.white.opacity(0.08))
                    .frame(height: 0.5)

                HStack(spacing: 12) {
                    CachedArtworkView(
                        url: track.thumbnailUrl,
                        videoId: track.id,
                        cornerRadius: 6
                    )
                    .frame(width: isMusic ? 44 : 52, height: isMusic ? 44 : 34)
                    .opacity(thumbAlpha)

                    VStack(alignment: .leading, spacing: 2) {
                        Text(track.title)
                            .font(.system(size: 14, weight: .medium))
                            .foregroundColor(.white)
                            .lineLimit(1)

                        Text(isMusic && !track.artist.isEmpty ? track.artist : track.channelName)
                            .font(.system(size: 12))
                            .foregroundColor(Color(hex: 0xAAAAAA))
                            .lineLimit(1)
                    }
                    .opacity(contentAlpha)

                    Spacer(minLength: 8)

                    // Audio Output / AirPlay / Cast picker
                    GoogleCastButton(tint: .white.opacity(0.88))
                        .frame(width: 36, height: 36)
                        .opacity(contentAlpha)

                    // Large Play / Pause icon on the far right
                    Button(action: { playbackService.togglePlayPause() }) {
                        Image(systemName: playbackService.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 21, weight: .semibold))
                            .foregroundColor(.white)
                            .frame(width: 40, height: 40)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .opacity(contentAlpha)
                }
                .padding(.leading, 16)
                .padding(.trailing, 10)
                .padding(.vertical, 8)
                .contentShape(Rectangle())
                .onTapGesture {
                    onClick()
                }

                // Thin playback progress bar flush along the bottom edge
                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Rectangle()
                            .fill(Color.white.opacity(0.16))
                            .frame(width: geo.size.width, height: 2)
                        Rectangle()
                            .fill(Color.white)
                            .frame(width: geo.size.width * CGFloat(progress), height: 2)
                    }
                }
                .frame(height: 2)
            }
            .background(Color(hex: 0x212121))
            .clipShape(TopRoundedShape(radius: 10))
        }
    }
}
