import Foundation
import Combine
import AVFoundation
import MediaPlayer
import UIKit

enum RepeatMode {
    case off, one, all
}

struct PlaybackState {
    var currentTrack: VideoItem? = nil
    var isPlaying: Bool = false
    var currentPosition: Int64 = 0 // ms
    var duration: Int64 = 0 // ms
    var queue: [VideoItem] = []
    var currentIndex: Int = -1
    var isShuffled: Bool = false
    var repeatMode: RepeatMode = .off
}

class MediaPlaybackService: ObservableObject {
    static let shared = MediaPlaybackService()

    @Published var currentTrack: VideoItem? = nil
    @Published var isPlaying: Bool = false
    @Published var isBackgroundPlayEnabled: Bool = true
    @Published var playbackQueue: [VideoItem] = []
    @Published var currentTimeSeconds: Double = 0
    @Published var durationSeconds: Double = 0
    @Published var playbackSpeed: Float = 1.0
    @Published var playbackQuality: String = "Auto (1080p)"
    @Published var isLoopEnabled: Bool = false
    @Published var isAutoplayEnabled: Bool = true
    @Published var isCaptionsEnabled: Bool = false
    @Published var sleepTimerMinutes: Int? = nil
    @Published var isShuffled: Bool = false
    @Published var repeatMode: RepeatMode = .off

    var playbackState: PlaybackState {
        let idx = currentTrack.flatMap { track in playbackQueue.firstIndex(where: { $0.id == track.id }) } ?? -1
        return PlaybackState(
            currentTrack: currentTrack,
            isPlaying: isPlaying,
            currentPosition: Int64(currentTimeSeconds * 1000),
            duration: Int64(durationSeconds * 1000),
            queue: playbackQueue,
            currentIndex: idx,
            isShuffled: isShuffled,
            repeatMode: repeatMode
        )
    }

    private var commandListener: ((String) -> Void)?
    private var sleepTimerWorkItem: DispatchWorkItem?
    private var lastTrackChangeTime: Date = .distantPast
    private var pendingSeekTarget: Double? = nil
    private var lastSeekTimestamp: Date = .distantPast
    private var cachedArtworkImage: UIImage?
    private var cachedArtworkVideoId: String?
    private var silentAudioPlayer: AVAudioPlayer?
    private var lastNowPlayingUpdate: Date = .distantPast

    // Offline native playback support
    private var offlineTimer: Timer? = nil
    private var offlineAudioPlayer: AVAudioPlayer? = nil
    @Published var isOfflineModeActive: Bool = false

    // Personalized Radio & Continuous Up Next trackers
    @Published var isLoadingUpNext: Bool = false
    private var isPersonalizedRadioMode: Bool = false
    private var isQueueClearedByUser: Bool = false
    private var recentPlayedTrackIds: [String] = []
    private var sessionBlockedIds: Set<String> = []
    private var sessionBlockedKeys: Set<String> = []

    private init() {
        activateAudioSessionIfNeeded()
        setupRemoteCommands()
        setupInterruptionObserver()
        prepareSilentAudioAnchor()
    }

    // MARK: - Audio Session, Silent Background Anchor & Lock Screen Controls
    private func activateAudioSessionIfNeeded() {
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(
                .playback,
                mode: .default,
                options: [.defaultToSpeaker, .allowBluetooth, .allowBluetoothA2DP, .allowAirPlay]
            )
            try session.setActive(true)
        } catch {}
    }

    /// Generates an in-memory 1-second silent PCM WAV file so iOS keeps the app
    /// alive in background & Lock Screen and preserves MPNowPlayingInfoCenter ownership.
    private func prepareSilentAudioAnchor() {
        let sampleRate: UInt32 = 8000
        let numSamples: UInt32 = 8000 // 1 second
        let dataSize = numSamples * 2
        let chunkSize = 36 + dataSize

        var wav = Data()
        func appendLE<T: FixedWidthInteger>(_ val: T) {
            var v = val.littleEndian
            withUnsafeBytes(of: &v) { wav.append(contentsOf: $0) }
        }

        wav.append(contentsOf: "RIFF".utf8)
        appendLE(chunkSize)
        wav.append(contentsOf: "WAVE".utf8)
        wav.append(contentsOf: "fmt ".utf8)
        appendLE(UInt32(16))
        appendLE(UInt16(1)) // PCM
        appendLE(UInt16(1)) // Mono
        appendLE(sampleRate)
        appendLE(sampleRate * 2)
        appendLE(UInt16(2))
        appendLE(UInt16(16))
        wav.append(contentsOf: "data".utf8)
        appendLE(dataSize)
        wav.append(Data(count: Int(dataSize)))

        do {
            let player = try AVAudioPlayer(data: wav)
            player.numberOfLoops = -1
            player.volume = 0.001
            player.prepareToPlay()
            self.silentAudioPlayer = player
        } catch {}
    }

    private func updateSilentAnchor() {
        if isPlaying && isBackgroundPlayEnabled {
            activateAudioSessionIfNeeded()
            if silentAudioPlayer?.isPlaying == false {
                silentAudioPlayer?.play()
            }
        } else {
            if silentAudioPlayer?.isPlaying == true {
                silentAudioPlayer?.pause()
            }
        }
    }

    private func setupInterruptionObserver() {
        NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: AVAudioSession.sharedInstance(),
            queue: .main
        ) { [weak self] notification in
            guard let self = self,
                  let info = notification.userInfo,
                  let typeVal = info[AVAudioSessionInterruptionTypeKey] as? UInt,
                  let type = AVAudioSession.InterruptionType(rawValue: typeVal) else { return }

            if type == .began {
                // Incoming phone call, FaceTime, or system audio interruption -> auto pause
                self.pause()
            } else if type == .ended {
                let optionsVal = info[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
                let options = AVAudioSession.InterruptionOptions(rawValue: optionsVal)
                if options.contains(.shouldResume) && self.currentTrack != nil {
                    self.play()
                }
            }
        }
    }

    private func setupRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.isEnabled = true
        center.playCommand.addTarget { [weak self] _ in
            self?.play()
            return .success
        }
        center.pauseCommand.isEnabled = true
        center.pauseCommand.addTarget { [weak self] _ in
            self?.pause()
            return .success
        }
        center.togglePlayPauseCommand.isEnabled = true
        center.togglePlayPauseCommand.addTarget { [weak self] _ in
            self?.togglePlayPause()
            return .success
        }
        center.nextTrackCommand.isEnabled = true
        center.nextTrackCommand.addTarget { [weak self] _ in
            self?.nextTrack()
            return .success
        }
        center.previousTrackCommand.isEnabled = true
        center.previousTrackCommand.addTarget { [weak self] _ in
            self?.prevTrack()
            return .success
        }
        center.changePlaybackPositionCommand.isEnabled = true
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            if let posEvent = event as? MPChangePlaybackPositionCommandEvent {
                self?.seekTo(seconds: posEvent.positionTime)
                return .success
            }
            return .commandFailed
        }
    }

    private func updateNowPlayingInfo(force: Bool = false) {
        guard let track = currentTrack else {
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            return
        }

        if !force && Date().timeIntervalSince(lastNowPlayingUpdate) < 0.8 {
            return
        }
        lastNowPlayingUpdate = Date()

        let dur = durationSeconds > 0 ? durationSeconds : Double(parseDuration(track.duration)) / 1000.0
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyArtist: track.artist.isEmpty ? track.channelName : track.artist,
            MPMediaItemPropertyAlbumTitle: "AURALIX",
            MPMediaItemPropertyPlaybackDuration: dur,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: currentTimeSeconds,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? Double(playbackSpeed) : 0.0
        ]

        if cachedArtworkVideoId == track.id, let img = cachedArtworkImage {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
        } else if let url = URL(string: track.thumbnailUrl) {
            let vid = track.id
            URLSession.shared.dataTask(with: url) { [weak self] data, _, _ in
                guard let self = self, let data = data, let img = UIImage(data: data) else { return }
                DispatchQueue.main.async {
                    self.cachedArtworkVideoId = vid
                    self.cachedArtworkImage = img
                    if self.currentTrack?.id == vid {
                        var currentInfo = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
                        currentInfo[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
                        MPNowPlayingInfoCenter.default().nowPlayingInfo = currentInfo
                    }
                }
            }.resume()
        }

        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    // MARK: - WebView JS Command Listener
    func setCommandListener(_ listener: ((String) -> Void)?) {
        self.commandListener = listener
    }

    private func sendCommand(_ command: String) {
        DispatchQueue.main.async {
            self.commandListener?(command)
        }
    }

    // MARK: - Playback API
    func play(track: VideoItem, queue: [VideoItem] = []) {
        playTrack(track, queue: queue)
    }

    func stopAllAudioSources() {
        sendCommand("stopVideo()")
        sendCommand("setPlaybackState(false)")
        stopOfflinePlayback()
    }

    func playTrack(_ track: VideoItem, queue: [VideoItem] = [], preserveQueueMode: Bool = false) {
        DispatchQueue.main.async {
            if let prev = self.currentTrack, prev.id != track.id {
                let dur = self.durationSeconds
                let pos = self.currentTimeSeconds
                if dur > 10.0 && (pos / dur >= 0.85 || (dur - pos) <= 4.0) {
                    UserTasteProfile.shared.recordTrackCompleted(prev)
                } else if pos > 1.0 {
                    UserTasteProfile.shared.recordTrackSkipped(prev, listenedSec: pos, totalSec: dur)
                }
            }

            let isDownloaded = UserDataRepository.shared.isDownloaded(id: track.id)

            // Resolve synthetic itunes_ / spotify_ tracks to a playable 11-char YouTube Music ID
            if !isDownloaded && track.id.count != 11 {
                if track.matchedYouTubeId.count == 11 {
                    var playable = track
                    playable.id = track.matchedYouTubeId
                    let updatedQueue = queue.map { $0.id == track.id ? playable : $0 }
                    self.playTrack(playable, queue: updatedQueue, preserveQueueMode: preserveQueueMode)
                    return
                }
                self.currentTrack = track
                self.isPlaying = true
                Task {
                    let query = [track.originalTitle.isEmpty ? track.title : track.originalTitle,
                                 track.artist.isEmpty ? track.channelName : track.artist]
                        .filter { !$0.isEmpty }.joined(separator: " ")
                    let results = await YouTubeSearchEngine.searchYouTubeMusicSongs(query: query)
                    if let first = results.first(where: { $0.id.count == 11 }) {
                        var playable = track
                        playable.id = first.id
                        playable.matchedYouTubeId = first.id
                        playable.matchedYouTubeTitle = first.title
                        if playable.thumbnailUrl.isEmpty { playable.thumbnailUrl = first.thumbnailUrl }
                        let updatedQueue = queue.map { $0.id == track.id ? playable : $0 }
                        await MainActor.run {
                            self.playTrack(playable, queue: updatedQueue, preserveQueueMode: preserveQueueMode)
                        }
                    }
                }
                return
            }

            // Trigger playback immediately before bookkeeping so online->online switches start with 0ms tear-down lag
            if isDownloaded {
                self.stopAllAudioSources()
            } else {
                self.stopOfflinePlayback()
                self.sendCommand("loadVideo('\(track.id)')")
                self.sendCommand("setPlaybackState(true)")
            }

            self.lastTrackChangeTime = Date()
            self.pendingSeekTarget = nil
            self.lastSeekTimestamp = .distantPast
            self.currentTrack = track
            self.isPlaying = true
            self.currentTimeSeconds = 0
            self.durationSeconds = Double(self.parseDuration(track.duration)) / 1000.0

            if !self.recentPlayedTrackIds.contains(track.id) {
                self.recentPlayedTrackIds.append(track.id)
                if self.recentPlayedTrackIds.count > 40 {
                    self.recentPlayedTrackIds.removeFirst()
                }
            }

            UserDataRepository.shared.addToHistory(track)
            UserTasteProfile.shared.recordTrackStarted(track)

            if !isDownloaded {
                if !queue.isEmpty {
                    self.isQueueClearedByUser = false
                    if !preserveQueueMode {
                        // Single-track queues represent standalone plays (build personalized taste queue);
                        // multi-track queues represent explicit Playlists, Albums, or Mixtapes.
                        self.isPersonalizedRadioMode = (queue.count <= 1)
                    }
                    self.playbackQueue = queue
                    self.replenishQueueIfNeeded(for: track)
                } else if !self.playbackQueue.contains(where: { $0.id == track.id }) {
                    self.isQueueClearedByUser = false
                    if !preserveQueueMode {
                        self.isPersonalizedRadioMode = true
                    }
                    self.playbackQueue = [track]
                    self.replenishQueueIfNeeded(for: track)
                } else {
                    self.replenishQueueIfNeeded(for: track)
                }
            } else {
                if !queue.isEmpty {
                    self.isQueueClearedByUser = false
                    if !preserveQueueMode {
                        self.isPersonalizedRadioMode = (queue.count <= 1)
                    }
                    self.playbackQueue = queue
                } else if !self.playbackQueue.contains(where: { $0.id == track.id }) {
                    self.playbackQueue = [track]
                }
            }

            self.updateSilentAnchor()

            if isDownloaded {
                self.startOfflinePlayback(for: track)
            }
            self.updateNowPlayingInfo(force: true)
            ListenTogetherEngine.shared.onHostTrackChanged(track)
        }
    }

    private func startOfflinePlayback(for track: VideoItem) {
        stopOfflinePlayback()
        // Double guarantee online player is silenced
        sendCommand("stopVideo()")
        sendCommand("setPlaybackState(false)")

        isOfflineModeActive = true
        let dur = durationSeconds > 0 ? durationSeconds : Double(parseDuration(track.duration)) / 1000.0
        durationSeconds = dur > 0 ? dur : 180.0
        currentTimeSeconds = 0.0

        if let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first {
            let fileUrl = docs.appendingPathComponent("downloads/\(track.id).m4a")
            if FileManager.default.fileExists(atPath: fileUrl.path) {
                do {
                    activateAudioSessionIfNeeded()
                    let player = try AVAudioPlayer(contentsOf: fileUrl)
                    player.numberOfLoops = isLoopEnabled ? -1 : 0
                    player.prepareToPlay()
                    player.play()
                    self.offlineAudioPlayer = player
                } catch {
                    print("Offline player error: \(error)")
                }
            }
        }
        resumeOfflineTimer()
    }

    private func resumeOfflineTimer() {
        offlineTimer?.invalidate()
        offlineTimer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            guard let self = self, self.isPlaying else { return }
            if let player = self.offlineAudioPlayer, player.isPlaying {
                self.currentTimeSeconds = player.currentTime
                if player.duration > 0 {
                    self.durationSeconds = max(self.durationSeconds, player.duration)
                }
            } else {
                let next = min(self.currentTimeSeconds + 0.5, self.durationSeconds)
                self.currentTimeSeconds = next
                if next >= self.durationSeconds && self.durationSeconds > 0 {
                    if self.isLoopEnabled {
                        self.seekTo(seconds: 0)
                    } else if self.isAutoplayEnabled && !self.isQueueClearedByUser {
                        self.nextTrack()
                    } else {
                        self.pause()
                    }
                    return
                }
            }
            self.updateNowPlayingInfo(force: false)
        }
    }

    func stopOfflinePlayback() {
        isOfflineModeActive = false
        offlineTimer?.invalidate()
        offlineTimer = nil
        offlineAudioPlayer?.stop()
        offlineAudioPlayer = nil
    }

    func setQueue(_ queue: [VideoItem]) {
        guard !queue.isEmpty else { return }
        DispatchQueue.main.async {
            if queue.count > 1 {
                self.isQueueClearedByUser = false
            }
            self.playbackQueue = queue
        }
    }

    func removeFromQueue(id trackId: String) {
        DispatchQueue.main.async {
            let activeId = self.currentTrack?.id
            if trackId == activeId, let firstIdx = self.playbackQueue.firstIndex(where: { $0.id == activeId }) {
                var filtered: [VideoItem] = []
                for (i, item) in self.playbackQueue.enumerated() {
                    if item.id != trackId || i == firstIdx {
                        filtered.append(item)
                    }
                }
                self.playbackQueue = filtered
            } else {
                self.playbackQueue.removeAll { $0.id == trackId }
            }
        }
    }

    func moveQueueItem(fromIndex: Int, toIndex: Int) {
        DispatchQueue.main.async {
            guard self.playbackQueue.indices.contains(fromIndex),
                  self.playbackQueue.indices.contains(toIndex),
                  fromIndex != toIndex else { return }
            let item = self.playbackQueue.remove(at: fromIndex)
            self.playbackQueue.insert(item, at: toIndex)
        }
    }

    func clearUpcomingQueue() {
        DispatchQueue.main.async {
            self.isQueueClearedByUser = true
            self.isPersonalizedRadioMode = false
            if let current = self.currentTrack {
                self.playbackQueue = [current]
            } else {
                self.playbackQueue = []
            }
        }
    }

    func playNext(_ track: VideoItem) {
        DispatchQueue.main.async {
            self.isQueueClearedByUser = false
            guard let current = self.currentTrack, !self.playbackQueue.isEmpty else {
                self.playTrack(track, queue: [track])
                return
            }
            let curIdx = self.playbackQueue.firstIndex(where: { $0.id == current.id }) ?? 0
            var idx = self.playbackQueue.count - 1
            while idx > curIdx {
                if self.playbackQueue[idx].id == track.id {
                    self.playbackQueue.remove(at: idx)
                }
                idx -= 1
            }
            let insertIdx = min(self.playbackQueue.count, curIdx + 1)
            self.playbackQueue.insert(track, at: insertIdx)
        }
    }

    func addToQueue(_ track: VideoItem) {
        DispatchQueue.main.async {
            self.isQueueClearedByUser = false
            guard self.currentTrack != nil, !self.playbackQueue.isEmpty else {
                self.playTrack(track, queue: [track])
                return
            }
            if !self.playbackQueue.contains(where: { $0.id == track.id }) {
                self.playbackQueue.append(track)
            }
        }
    }

    func playSimilarMusic(_ seedTrack: VideoItem) {
        DispatchQueue.main.async {
            self.isQueueClearedByUser = false
            self.isPersonalizedRadioMode = true
        }
        playTrack(seedTrack, queue: [seedTrack])
    }

    func isSongFinished() -> Bool {
        let cur = currentTimeSeconds
        let dur = durationSeconds
        let elapsed = Date().timeIntervalSince(lastTrackChangeTime)
        if dur > 10.0 {
            return cur >= (dur - 4.0) || (elapsed > 15.0 && cur >= (dur - 6.0))
        }
        if dur > 2.0 {
            return cur >= (dur - 1.0)
        }
        return false
    }

    func setPlayingState(_ playing: Bool) {
        if !playing && Date().timeIntervalSince(lastTrackChangeTime) < 2.5 {
            return
        }
        DispatchQueue.main.async {
            if self.isPlaying != playing {
                self.isPlaying = playing
                self.updateSilentAnchor()
                self.updateNowPlayingInfo(force: true)
            }
        }
    }

    func play() {
        DispatchQueue.main.async {
            self.isPlaying = true
            self.updateSilentAnchor()
            if self.isOfflineModeActive {
                self.offlineAudioPlayer?.play()
                self.resumeOfflineTimer()
            } else {
                self.sendCommand("setPlaybackState(true)")
            }
            self.updateNowPlayingInfo(force: true)
            ListenTogetherEngine.shared.onHostPlayStateChanged(isPlaying: true, positionMs: Int64(self.currentTimeSeconds * 1000))
        }
    }

    func pause() {
        DispatchQueue.main.async {
            self.lastTrackChangeTime = .distantPast
            self.isPlaying = false
            self.updateSilentAnchor()
            if self.isOfflineModeActive {
                self.offlineAudioPlayer?.pause()
                self.offlineTimer?.invalidate()
            } else {
                self.sendCommand("setPlaybackState(false)")
            }
            self.updateNowPlayingInfo(force: true)
            ListenTogetherEngine.shared.onHostPlayStateChanged(isPlaying: false, positionMs: Int64(self.currentTimeSeconds * 1000))
        }
    }

    func togglePlayPause() {
        if isPlaying { pause() } else { play() }
    }

    func updateProgress(current: Double, duration: Double) {
        if isOfflineModeActive { return } // Managed by offline timer
        DispatchQueue.main.async {
            // Debounce stale progress updates during seeking
            if let pending = self.pendingSeekTarget {
                let elapsed = Date().timeIntervalSince(self.lastSeekTimestamp)
                if elapsed < 1.8 {
                    if abs(current - pending) > 2.0 {
                        return
                    }
                    self.pendingSeekTarget = nil
                } else {
                    self.pendingSeekTarget = nil
                }
            }

            // Debounce stale progress immediately after track change
            let elapsedTrack = Date().timeIntervalSince(self.lastTrackChangeTime)
            if elapsedTrack < 1.8 && current > 4.0 {
                return
            }

            self.currentTimeSeconds = current
            if duration > 0 {
                self.durationSeconds = duration
            }
            self.updateNowPlayingInfo(force: false)
        }
    }

    func seekTo(seconds: Double) {
        DispatchQueue.main.async {
            let dur = self.durationSeconds
            let maxSafe = dur > 2.0 ? (dur - 1.0) : dur
            let target = dur > 0 ? min(max(0, seconds), maxSafe) : max(0, seconds)
            self.pendingSeekTarget = target
            self.lastSeekTimestamp = Date()
            self.currentTimeSeconds = target
            if self.isOfflineModeActive {
                self.offlineAudioPlayer?.currentTime = target
            } else {
                self.sendCommand("seekTo(\(target))")
            }
            self.updateNowPlayingInfo(force: true)
            ListenTogetherEngine.shared.onHostSeek(positionMs: Int64(target * 1000))
        }
    }

    func seekTo(position: Int64) {
        seekTo(seconds: Double(position) / 1000.0)
    }

    func seekBy(seconds: Int) {
        let dur = self.durationSeconds
        let maxSafe = dur > 2.0 ? (dur - 1.0) : dur
        let rawNew = currentTimeSeconds + Double(seconds)
        let newTime = dur > 0 ? min(max(0, rawNew), maxSafe) : max(0, rawNew)
        DispatchQueue.main.async {
            self.currentTimeSeconds = newTime
            if self.isOfflineModeActive {
                self.offlineAudioPlayer?.currentTime = newTime
            } else {
                self.sendCommand("seekBy(\(seconds))")
            }
            self.updateNowPlayingInfo(force: true)
        }
    }

    func next() { nextTrack() }
    func previous() { prevTrack() }

    private var isFetchingSimilar = false

    private func cleanSongTitle(_ raw: String) -> String {
        let lower = raw.lowercased()
            .replacingOccurrences(of: #"\([^)]*\)"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"\[[^\]]*\]"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"(?i)\b(official|video|audio|lyrics?|remix|hd|4k|song|full video|dance|dj|status|ringtone|slowed|reverb)\b"#, with: " ", options: .regularExpression)
        return SongTitleNormalizer.cleanPunctuation(lower)
    }

    private func normalizeSongKey(_ title: String, _ artist: String) -> String {
        let cleanTitle = cleanSongTitle(title).replacingOccurrences(of: " ", with: "")
        let cleanArtist = SongTitleNormalizer.cleanPunctuation(artist.lowercased()).replacingOccurrences(of: " ", with: "")
        return "\(cleanTitle)|\(cleanArtist)"
    }

    func dontPlayTrack(_ track: VideoItem) {
        DispatchQueue.main.async {
            self.sessionBlockedIds.insert(track.id)
            UserTasteProfile.shared.hideTrack(track.id)
            let key = self.normalizeSongKey(track.title, track.artist)
            if !key.isEmpty {
                self.sessionBlockedKeys.insert(key)
            }
            self.playbackQueue.removeAll { item in
                item.id == track.id || (!key.isEmpty && self.normalizeSongKey(item.title, item.artist) == key)
            }
            if self.currentTrack?.id == track.id {
                self.nextTrack()
            } else if let cur = self.currentTrack {
                self.replenishQueueIfNeeded(for: cur)
            }
        }
    }

    func replenishQueueIfNeeded(for track: VideoItem) {
        guard !isQueueClearedByUser, isAutoplayEnabled, !isFetchingSimilar, !isOfflineModeActive else { return }
        let queue = playbackQueue
        guard let idx = queue.firstIndex(where: { $0.id == track.id }) else { return }
        let shouldReplenish: Bool
        if isPersonalizedRadioMode {
            shouldReplenish = idx >= max(0, queue.count - 3)
        } else {
            // Playlist / Album / Mixtape Integrity Rule: only replenish at the very end
            shouldReplenish = (idx == queue.count - 1)
        }
        if shouldReplenish {
            checkAndFetchSimilarTracks(for: track)
        }
    }

    func checkAndFetchSimilarTracks(for track: VideoItem, onComplete: (([VideoItem]) -> Void)? = nil) {
        guard isAutoplayEnabled, !isFetchingSimilar, !isOfflineModeActive else {
            onComplete?(playbackQueue)
            return
        }
        isFetchingSimilar = true
        DispatchQueue.main.async {
            self.isLoadingUpNext = true
        }

        Task {
            let currentQueue = await MainActor.run { self.playbackQueue }
            let effectiveSeed = currentQueue.last ?? track
            let profile = UserTasteProfile.shared

            let (userHistory, userPlaylists, smartFeed, syncFeed, blockedSnapshot, blockedKeySnapshot, recentSnapshot, shuffledSnapshot) = await MainActor.run {
                (
                    UserDataRepository.shared.watchHistory,
                    UserDataRepository.shared.playlists,
                    RecommendationEngine.shared.feedState,
                    YouTubeSyncEngine.shared.musicFeed,
                    self.sessionBlockedIds,
                    self.sessionBlockedKeys,
                    self.recentPlayedTrackIds,
                    self.isShuffled
                )
            }

            let likedTracks = userPlaylists.first(where: { $0.id == "liked_videos" })?.videos ?? []
            let topUserArtists = profile.getTopArtists(limit: 3)
                .map { $0.artistName }
                .filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty && !profile.isArtistHidden($0) }
            let topUserGenres = profile.getTopGenres(limit: 2)
                .map { $0.genre }
                .filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }

            // Fetch Song Radio + User Taste Artist/Genre Discovery concurrently
            async let radioTask = YouTubeSearchEngine.getSongRadio(videoId: effectiveSeed.id)
            async let tasteSearchTask: [VideoItem] = {
                var list: [VideoItem] = []
                let seedArtistClean = profile.extractArtist(effectiveSeed)
                let prefArtist = topUserArtists.first(where: { $0.caseInsensitiveCompare(seedArtistClean) != .orderedSame }) ?? topUserArtists.first
                if let art = prefArtist, !art.isEmpty {
                    let res = await YouTubeSearchEngine.searchVideos(query: "\(art) songs", isMusicOnly: true, page: 0)
                    list.append(contentsOf: res.prefix(12))
                }
                if let genre = topUserGenres.first, !genre.isEmpty, list.count < 10 {
                    let gRes = await YouTubeSearchEngine.searchVideos(query: "\(genre) top songs", isMusicOnly: true, page: 0)
                    list.append(contentsOf: gRes.prefix(10))
                }
                return list
            }()

            let radioTracks = await radioTask
            var radioRankMap: [String: Int] = [:]
            for (idx, item) in radioTracks.enumerated() where radioRankMap[item.id] == nil {
                radioRankMap[item.id] = idx
            }

            var rawCandidates: [VideoItem] = []
            rawCandidates.append(contentsOf: radioTracks)
            let isGoogleSignedIn = await MainActor.run { AccountRepository.shared.isSignedIn || YouTubeSyncEngine.shared.hasAuthCookies() }
            let spotifyTracks = await MainActor.run {
                userPlaylists.filter { $0.id.hasPrefix("spotify_") || $0.iconType == "spotify" }.flatMap { $0.videos }
            }
            let isSpotifyConnected = SpotifyImportEngine.shared.isConnected || !spotifyTracks.isEmpty

            if isGoogleSignedIn && !isSpotifyConnected {
                // Google-signed-in only: strictly YouTube Music tracks
                var ytCombined: [VideoItem] = []
                ytCombined.append(contentsOf: smartFeed.recommendedForYou)
                ytCombined.append(contentsOf: smartFeed.madeForYou)
                ytCombined.append(contentsOf: smartFeed.discoverWeekly)
                ytCombined.append(contentsOf: smartFeed.trendingInFavouriteGenres)
                ytCombined.append(contentsOf: smartFeed.hiddenGems)
                if let becauseTracks = smartFeed.becauseYouListenedTo?.tracks {
                    ytCombined.append(contentsOf: becauseTracks)
                }
                for mix in smartFeed.dailyMixes {
                    ytCombined.append(contentsOf: mix.tracks)
                }
                ytCombined.append(contentsOf: syncFeed.quickPicks)
                ytCombined.append(contentsOf: syncFeed.listenAgain)
                let ytPool = ytCombined.filter {
                    $0.album.caseInsensitiveCompare("Spotify") != .orderedSame &&
                    $0.views.caseInsensitiveCompare("Spotify") != .orderedSame
                }
                rawCandidates.append(contentsOf: ytPool)
            } else if isSpotifyConnected && !isGoogleSignedIn {
                rawCandidates.append(contentsOf: spotifyTracks)
                rawCandidates.append(contentsOf: smartFeed.recommendedForYou)
                rawCandidates.append(contentsOf: smartFeed.madeForYou)
            } else {
                rawCandidates.append(contentsOf: spotifyTracks)
                rawCandidates.append(contentsOf: smartFeed.recommendedForYou)
                rawCandidates.append(contentsOf: smartFeed.madeForYou)
                rawCandidates.append(contentsOf: smartFeed.discoverWeekly)
                rawCandidates.append(contentsOf: smartFeed.trendingInFavouriteGenres)
                rawCandidates.append(contentsOf: smartFeed.hiddenGems)
                if let because = smartFeed.becauseYouListenedTo {
                    rawCandidates.append(contentsOf: because.tracks)
                }
                for mix in smartFeed.dailyMixes {
                    rawCandidates.append(contentsOf: mix.tracks)
                }
                rawCandidates.append(contentsOf: syncFeed.quickPicks)
                rawCandidates.append(contentsOf: syncFeed.listenAgain)
            }
            rawCandidates.append(contentsOf: await tasteSearchTask)

            if rawCandidates.count < 10 {
                let relatedFallback = await YouTubeSearchEngine.getRelatedVideos(video: effectiveSeed, isMusicOnly: true)
                rawCandidates.append(contentsOf: relatedFallback)
            }
            if rawCandidates.count < 6 {
                rawCandidates.append(contentsOf: VideoRepository.getMusicTracks())
            }

            // Build User Taste Centroid
            var weightedUserTracks: [(VideoItem, Double)] = likedTracks.prefix(25).map { ($0, 3.0) }
            for (idx, trk) in userHistory.prefix(20).enumerated() {
                let w = max(0.5, 2.0 * (1.0 - Double(idx) * 0.04))
                weightedUserTracks.append((trk, w))
            }
            let hasTasteHistory = !weightedUserTracks.isEmpty || !profile.artistAffinities.isEmpty
            let userCentroid = hasTasteHistory ? SongSimilarityEngine.computeProfileCentroid(weightedUserTracks) : []

            var existingIds = Set(currentQueue.map { $0.id })
            existingIds.formUnion(blockedSnapshot)
            existingIds.insert(effectiveSeed.id)

            var existingTitles = Set(currentQueue.map { cleanSongTitle($0.title) }.filter { $0.count >= 3 })
            let seedTitleClean = cleanSongTitle(effectiveSeed.title)
            if seedTitleClean.count >= 3 { existingTitles.insert(seedTitleClean) }

            var seenCand = Set<String>()
            let filteredCandidates = rawCandidates.filter { cand in
                guard seenCand.insert(cand.id).inserted else { return false }
                guard !existingIds.contains(cand.id) else { return false }
                let art = profile.extractArtist(cand)
                if profile.isTrackHidden(cand.id) || profile.isArtistHidden(art) { return false }
                let k = normalizeSongKey(cand.title, cand.artist)
                if !k.isEmpty && blockedKeySnapshot.contains(k) { return false }
                let tl = cand.title.lowercased()
                if tl.contains("reaction") || tl.contains("interview") || tl.contains("podcast") { return false }
                return true
            }

            let recentSet = Set(recentSnapshot)
            let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
            let fourHoursMs: Int64 = 4 * 60 * 60 * 1000

            let scored = filteredCandidates.map { cand -> (VideoItem, Double) in
                let candArtist = profile.extractArtist(cand)
                let candGenre = profile.extractGenre(cand)

                let seedSim = SongSimilarityEngine.computeSimilarity(effectiveSeed, cand)
                let radioScore = radioRankMap[cand.id].map { max(0.35, 1.0 - Double($0) * 0.03) } ?? 0.0
                let vibeScore = (seedSim * 0.65) + (radioScore * 0.35)

                let baseScore: Double
                if hasTasteHistory {
                    let artistScore = min(1.0, max(0.0, profile.getArtistAffinity(candArtist) / 20.0))
                    let genreScore = min(1.0, max(0.0, profile.getGenreAffinity(candGenre) / 15.0))
                    let moodScore = min(1.0, max(0.0, (profile.moodAffinities[cand.mood] ?? 0.0) / 8.0))
                    let vec = SongSimilarityEngine.extractFeatureVector(cand)
                    let centroidSim = SongSimilarityEngine.cosineSimilarity(vec, userCentroid)
                    let tasteScore = (artistScore * 0.35) + (genreScore * 0.25) + (moodScore * 0.10) + (centroidSim * 0.30)
                    baseScore = (tasteScore * 0.52) + (vibeScore * 0.48)
                } else {
                    baseScore = vibeScore
                }

                let lastPlayed = profile.trackAffinities[cand.id]?.lastPlayedMs ?? 0
                let isRecent = recentSet.contains(cand.id) || (lastPlayed > 0 && (nowMs - lastPlayed) < fourHoursMs)
                let musicBoost = cand.isMusicTrack ? 1.0 : 0.65
                let recencyPenalty = isRecent ? 0.25 : 1.0

                return (cand, baseScore * musicBoost * recencyPenalty)
            }.sorted { $0.1 > $1.1 }.map { $0.0 }

            let seedArtist = (effectiveSeed.artist.isEmpty ? effectiveSeed.channelName : effectiveSeed.artist).lowercased().trimmingCharacters(in: .whitespaces)
            var artistCounts: [String: Int] = [:]
            var accepted: [VideoItem] = []

            let ordered = shuffledSnapshot ? Array(scored.prefix(24)).shuffled() : scored
            for cand in ordered {
                let cTitle = cleanSongTitle(cand.title)
                if cTitle.count >= 3 {
                    let isDup = existingTitles.contains { ex in
                        ex == cTitle || (cTitle.count >= 5 && ex.contains(cTitle)) || (ex.count >= 5 && cTitle.contains(ex))
                    }
                    if isDup { continue }
                }

                let candArt = (cand.artist.isEmpty ? cand.channelName : cand.artist).lowercased().trimmingCharacters(in: .whitespaces)
                let isFav = (!seedArtist.isEmpty && (candArt.contains(seedArtist) || seedArtist.contains(candArt))) ||
                    topUserArtists.contains { candArt.contains($0.lowercased()) }
                let maxCap = isFav ? 3 : 2
                let count = artistCounts[candArt, default: 0]
                if count < maxCap {
                    artistCounts[candArt] = count + 1
                    accepted.append(cand)
                    if cTitle.count >= 3 { existingTitles.insert(cTitle) }
                    if accepted.count >= 12 { break }
                }
            }

            let diversified = SongDeduplicationEngine.ensureNoConsecutiveDuplicates(accepted)
            await MainActor.run {
                if !diversified.isEmpty {
                    let liveExisting = Set(self.playbackQueue.map { $0.id })
                    let finalAdd = diversified.filter { !liveExisting.contains($0.id) }
                    self.playbackQueue.append(contentsOf: finalAdd)
                }
                self.isFetchingSimilar = false
                self.isLoadingUpNext = false
                onComplete?(self.playbackQueue)
            }
        }
    }

    func nextTrack() {
        guard let current = currentTrack else { return }

        if isSongFinished() {
            UserTasteProfile.shared.recordTrackCompleted(current)
        } else {
            UserTasteProfile.shared.recordTrackSkipped(current, listenedSec: currentTimeSeconds, totalSec: durationSeconds)
        }

        if isOfflineModeActive {
            let offlineList = UserDataRepository.shared.offlineTracks
            if !offlineList.isEmpty {
                let idx = offlineList.firstIndex(where: { $0.id == current.id }) ?? -1
                let nextIdx = (idx >= 0 && idx < offlineList.count - 1) ? idx + 1 : 0
                playTrack(offlineList[nextIdx], queue: offlineList, preserveQueueMode: true)
            } else {
                seekTo(seconds: 0)
            }
            return
        }

        let queue = playbackQueue.isEmpty ? (isQueueClearedByUser ? [] : VideoRepository.sampleVideos) : playbackQueue
        guard !queue.isEmpty else {
            pause()
            return
        }
        if isShuffled && queue.count > 1 {
            let candidates = queue.filter { $0.id != current.id }
            if let randomTrack = candidates.randomElement() {
                playTrack(randomTrack, queue: queue, preserveQueueMode: true)
                replenishQueueIfNeeded(for: randomTrack)
                return
            }
        }
        let idx = queue.firstIndex(where: { $0.id == current.id }) ?? -1
        if idx >= 0 && idx < queue.count - 1 {
            let nextItem = queue[idx + 1]
            playTrack(nextItem, queue: queue, preserveQueueMode: true)
            replenishQueueIfNeeded(for: nextItem)
        } else {
            // Reached end of playlist / album / radio queue
            if isAutoplayEnabled && !isQueueClearedByUser {
                checkAndFetchSimilarTracks(for: current) { updatedQueue in
                    guard !self.isQueueClearedByUser else { return }
                    let newIdx = updatedQueue.firstIndex(where: { $0.id == current.id }) ?? -1
                    if newIdx >= 0 && newIdx < updatedQueue.count - 1 {
                        self.playTrack(updatedQueue[newIdx + 1], queue: updatedQueue, preserveQueueMode: true)
                    } else if let fallback = updatedQueue.first(where: { $0.id != current.id }) ?? updatedQueue.first {
                        self.playTrack(fallback, queue: updatedQueue, preserveQueueMode: true)
                    }
                }
            } else {
                pause()
            }
        }
    }

    func prevTrack() {
        guard let current = currentTrack else { return }

        if isOfflineModeActive {
            if currentTimeSeconds > 3.0 {
                seekTo(seconds: 0)
                return
            }
            let offlineList = UserDataRepository.shared.offlineTracks
            if !offlineList.isEmpty {
                let idx = offlineList.firstIndex(where: { $0.id == current.id }) ?? 0
                let prevIdx = idx > 0 ? idx - 1 : offlineList.count - 1
                playTrack(offlineList[prevIdx], queue: offlineList, preserveQueueMode: true)
            } else {
                seekTo(seconds: 0)
            }
            return
        }

        if currentTimeSeconds > 3.0 {
            seekTo(seconds: 0)
            return
        }
        let queue = playbackQueue.isEmpty ? VideoRepository.sampleVideos : playbackQueue
        guard !queue.isEmpty else { return }
        let idx = queue.firstIndex(where: { $0.id == current.id }) ?? 0
        let prevIdx = idx > 0 ? idx - 1 : queue.count - 1
        playTrack(queue[prevIdx], queue: queue, preserveQueueMode: true)
    }

    func stop() {
        DispatchQueue.main.async {
            self.isPlaying = false
            self.currentTrack = nil
            self.currentTimeSeconds = 0
            self.durationSeconds = 0
            self.updateSilentAnchor()
            self.sendCommand("setPlaybackState(false)")
            self.updateNowPlayingInfo(force: true)
        }
    }

    func toggleBackgroundPlay() {
        DispatchQueue.main.async {
            self.isBackgroundPlayEnabled.toggle()
            self.updateSilentAnchor()
        }
    }

    func toggleShuffle() {
        DispatchQueue.main.async {
            self.isShuffled.toggle()
        }
    }

    func toggleRepeat() {
        DispatchQueue.main.async {
            switch self.repeatMode {
            case .off:
                self.repeatMode = .all
                self.isLoopEnabled = false
            case .all:
                self.repeatMode = .one
                self.isLoopEnabled = true
            case .one:
                self.repeatMode = .off
                self.isLoopEnabled = false
            }
        }
    }

    func toggleLoop() {
        DispatchQueue.main.async {
            self.isLoopEnabled.toggle()
            self.repeatMode = self.isLoopEnabled ? .one : .off
        }
    }

    func toggleAutoplay() {
        DispatchQueue.main.async {
            self.isAutoplayEnabled.toggle()
        }
    }

    func toggleCaptions() {
        DispatchQueue.main.async {
            self.isCaptionsEnabled.toggle()
            self.sendCommand("setCaptions(\(self.isCaptionsEnabled))")
        }
    }

    func setPlaybackSpeed(_ speed: Float) {
        DispatchQueue.main.async {
            self.playbackSpeed = speed
            self.sendCommand("setPlaybackRate(\(speed))")
            self.updateNowPlayingInfo(force: true)
        }
    }

    func setPlaybackQuality(_ quality: String) {
        DispatchQueue.main.async {
            self.playbackQuality = quality
            let ytQuality: String
            if quality.contains("1080") { ytQuality = "hd1080" }
            else if quality.contains("720") { ytQuality = "hd720" }
            else if quality.contains("480") { ytQuality = "large" }
            else if quality.contains("360") { ytQuality = "medium" }
            else { ytQuality = "default" }
            self.sendCommand("setPlaybackQuality('\(ytQuality)')")
        }
    }

    func setSleepTimer(minutes: Int?) {
        sleepTimerWorkItem?.cancel()
        DispatchQueue.main.async {
            self.sleepTimerMinutes = minutes
            guard let mins = minutes, mins > 0 else { return }
            let item = DispatchWorkItem { [weak self] in
                self?.pause()
                DispatchQueue.main.async {
                    self?.sleepTimerMinutes = nil
                }
            }
            self.sleepTimerWorkItem = item
            DispatchQueue.main.asyncAfter(deadline: .now() + Double(mins) * 60.0, execute: item)
        }
    }

    private func parseDuration(_ duration: String) -> Int64 {
        let parts = duration.split(separator: ":").compactMap { Int64($0) }
        switch parts.count {
        case 2: return (parts[0] * 60 + parts[1]) * 1000
        case 3: return (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
        default: return 0
        }
    }
}
