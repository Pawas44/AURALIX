import Foundation

/// Dedicated multi-signal classifier and filter layer that strictly separates
/// YouTube Music / official music-video items and music playlists from general
/// YouTube content (lectures, coding tutorials, gaming, courses, exams, podcasts, vlogs).
final class MusicContentClassifier {
    static let shared = MusicContentClassifier()

    private init() {}

    private let nonMusicCategories: Set<String> = [
        "gaming", "science & technology", "howto & style", "education",
        "news & politics", "sports", "pets & animals", "autos & vehicles",
        "comedy", "people & blogs", "travel & events", "nonprofits & activism"
    ]

    private let musicCategories: Set<String> = [
        "music", "music video", "energize", "relax", "workout", "focus",
        "commute", "party", "sad", "sleep", "romance", "feel good", "chill"
    ]

    private let officialRecordLabels: Set<String> = [
        "sonotek", "t-series", "tseries", "sony music", "zee music", "tips official",
        "tips music", "saregama", "yrf", "yash raj", "eros now", "universal music",
        "interscope", "republic records", "warner music", "warner records",
        "atlantic records", "believe music", "speed records", "white hill music",
        "geet mp3", "jass records", "times music", "aditya music", "lahari music",
        "think music", "anand audio", "muzik247", "shemaroo", "venus", "pen music",
        "desi melodies", "desi music factory", "play dmf", "coke studio", "def jam",
        "columbia records", "rca records", "capitol records", "empire", "yg entertainment",
        "hybe labels", "smtown", "jyp entertainment", "kaanphod", "kalamkaar"
    ]

    private let nonMusicTitlePatterns: [NSRegularExpression] = [
        // Gaming & esports
        try! NSRegularExpression(pattern: "\\b(valorant|minecraft|fortnite|csgo|cs2|pubg|bgmi|free\\s*fire|gta\\s*v?|elden\\s*ring|overwatch|apex\\s*legends|roblox|cod\\s+warzone|call\\s+of\\s+duty|league\\s+of\\s+legends|dota\\s*2|fifa|fc\\s*2[456])\\b", options: [.caseInsensitive]),
        try! NSRegularExpression(pattern: "\\b(gameplay|walkthrough|playthrough|let'?s\\s+play|speedrun|twitch\\s+vod|stream\\s+highlights?|clutch|montage|ranked\\s+match|boss\\s+fight|patch\\s+notes|esports)\\b", options: [.caseInsensitive]),
        // Academic lectures, exams, CS & college courses
        try! NSRegularExpression(pattern: "\\b(lec(?:ture)?[\\s\\-:#]*\\d+|lect[\\s\\-:#]*\\d+|class\\s+[a-e]\\b|ipsec|subnetting|osi\\s+model|tcp\\s*/\\s*ip|ipv[46]|bgp|ospf|vlan|gate\\s+smashers|computer\\s+networks?|computer\\s+organization|coa\\b|dbms|operating\\s+systems?|compiler\\s+design|data\\s+structures?|algorithms?|discrete\\s+math|digital\\s+logic)\\b", options: [.caseInsensitive]),
        try! NSRegularExpression(pattern: "\\b(bca|mca|b\\.?\\s*tech|jee|neet|upsc|gate\\s+exam|entrance\\s+exam|admissions?|syllabus|complete\\s+course|full\\s+playlist|one\\s+shot|revision\\s+series|previous\\s+year|chapter\\s*\\d+|unit\\s*[-:]?\\s*\\d+)\\b", options: [.caseInsensitive]),
        // Coding, programming & tech
        try! NSRegularExpression(pattern: "(c\\+\\+|c#|imgui|dear\\s+imgui)", options: [.caseInsensitive]),
        try! NSRegularExpression(pattern: "\\b(coding|programming|tutorial|tutorials|crash\\s+course|full\\s+course|for\\s+beginners|learn\\s+(?:python|java|kotlin|swift|javascript|typescript|rust|go|react|flutter|sql)|leetcode|system\\s+design|devlog|code\\s+with\\s+me|web\\s+development|sigma\\s+web|dsa\\b|source\\s+code)\\b", options: [.caseInsensitive]),
        try! NSRegularExpression(pattern: "\\b(swiftui|jetpack\\s+compose|android\\s+studio|vscode|docker|kubernetes|linux|git\\s+tutorial|api\\s+tutorial|how\\s+to\\s+(?:build|make|create|install|fix|setup|code|add|save))\\b", options: [.caseInsensitive]),
        try! NSRegularExpression(pattern: "\\b(unboxing|tech\\s+review|benchmark|teardown|comparison|buying\\s+guide|setup\\s+tour|pc\\s+build|macbook|iphone\\s+\\d+|rtx\\s+\\d+|snapdragon)\\b", options: [.caseInsensitive]),
        // Podcasts, vlogs, commentary & news
        try! NSRegularExpression(pattern: "\\b(podcast|full\\s+episode|episode\\s*#?\\d+|ep\\.?\\s*\\d+|daily\\s+vlog|travel\\s+vlog|q&a|ask\\s+me\\s+anything|interview\\s+with|reaction\\s+to|reacting\\s+to|commentary|explained|documentary|breaking\\s+news|stand[\\s-]?up|prank|challenge)\\b", options: [.caseInsensitive])
    ]

    private let nonMusicChannelHints: [String] = [
        "gaming", "games", "esports", "tech", "reviews", "coding", "code",
        "programming", "developer", "academy", "tutorials", "vlog", "vlogs",
        "podcast", "clips", "news", "comedy", "reaction", "reacts",
        "gate smashers", "neso", "jenny", "apna college", "codewithharry",
        "striver", "love babbar", "physics wallah", "unacademy", "khan academy",
        "freecodecamp", "education", "classes", "coaching", "institute", "skyed"
    ]

    private let musicProvenanceDescHints: [String] = [
        "provided to youtube by",
        "auto-generated by youtube",
        "released on:",
        "phonographic copyright",
        "mastering",
        "lyrics:"
    ]

    private let genericAlbumLabels: Set<String> = [
        "", "single", "youtube single", "youtube", "youtube music", "unknown"
    ]

    private let genericChannelNames: Set<String> = [
        "", "youtube", "youtube creator", "youtube music", "various artists"
    ]

    private let musicPlaylistTitleHints: [String] = [
        "music", "song", "songs", "hits", "mixtape", "album", "lofi", "lo-fi",
        "phonk", "hip hop", "hip-hop", "rap", "pop", "rock", "indie", "r&b",
        "bollywood", "punjabi", "desi", "chill", "vibes", "workout", "party",
        "fav", "favourite", "favorite", "soundtrack", "ost", "bangers", "tracks",
        "tune", "beats", "acoustic", "classical", "edm", "jazz", "ghazal", "sufi"
    ]

    private let musicFramingRegex = try! NSRegularExpression(
        pattern: "(\\bofficial\\s+(?:music\\s+video|audio|video|lyric\\s+video|visualizer)\\b|\\blyric(?:s|\\s+video)\\b|\\bunplugged\\b|\\bacoustic\\s+version\\b)",
        options: [.caseInsensitive]
    )

    private let dashTitleRegex = try! NSRegularExpression(
        pattern: "^[^-–—]{2,40}\\s[-–—]\\s[^-–—]{2,}",
        options: []
    )

    private let softExclusionRegex = try! NSRegularExpression(
        pattern: "\\b(review|vlog|gameplay|tutorial|unboxing|podcast|episode|lecture|course)\\b",
        options: [.caseInsensitive]
    )

    private func matches(_ regex: NSRegularExpression, in text: String) -> Bool {
        let range = NSRange(location: 0, length: text.utf16.count)
        return regex.firstMatch(in: text, options: [], range: range) != nil
    }

    func isExplicitNonMusicTitle(_ title: String) -> Bool {
        let clean = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if clean.isEmpty { return false }
        return nonMusicTitlePatterns.contains { matches($0, in: clean) }
    }

    func parseDurationSeconds(_ duration: String) -> Int {
        let clean = duration.trimmingCharacters(in: .whitespacesAndNewlines)
        if clean.isEmpty { return -1 }
        let parts = clean.split(separator: ":").compactMap { Int($0.trimmingCharacters(in: .whitespaces)) }
        if parts.count == 2 { return parts[0] * 60 + parts[1] }
        if parts.count == 3 { return parts[0] * 3600 + parts[1] * 60 + parts[2] }
        return -1
    }

    private func isTopicChannel(_ channelName: String) -> Bool {
        let lower = channelName.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        return lower.hasSuffix("- topic") || lower.hasSuffix(" topic") || lower.contains("auto-generated by youtube")
    }

    private func isOfficialLabel(_ name: String) -> Bool {
        let lower = name.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        if lower.isEmpty { return false }
        return officialRecordLabels.contains { lower.contains($0) || $0.contains(lower) }
    }

    func isMusicContent(_ item: VideoItem) -> Bool {
        let title = item.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let channel = item.channelName.trimmingCharacters(in: .whitespacesAndNewlines)
        let artist = item.artist.trimmingCharacters(in: .whitespacesAndNewlines)
        let album = item.album.trimmingCharacters(in: .whitespacesAndNewlines)
        let category = item.category.trimmingCharacters(in: .whitespacesAndNewlines)
        let desc = item.description.trimmingCharacters(in: .whitespacesAndNewlines)

        if title.isEmpty && artist.isEmpty { return false }
        if category.caseInsensitiveCompare("Channel") == .orderedSame || item.id.hasPrefix("channel_") { return false }
        if item.id.hasPrefix("search_") { return false }

        let mvType = item.musicVideoType.uppercased()
        let hasAtvType = mvType == "MUSIC_VIDEO_TYPE_ATV"
        let hasOmvType = mvType == "MUSIC_VIDEO_TYPE_OMV"
        let hasTopic = isTopicChannel(channel)
        let hasLabel = isOfficialLabel(channel) || (!artist.isEmpty && isOfficialLabel(artist))
        let hasIsrc = !item.isrc.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let hasStructuredAlbum = !item.albumId.isEmpty || !genericAlbumLabels.contains(album.lowercased())
        let hasProvenanceDesc = musicProvenanceDescHints.contains { desc.localizedCaseInsensitiveContains($0) }
        let strongOfficialProvenance = hasAtvType || hasTopic || hasLabel || hasIsrc || hasProvenanceDesc

        if nonMusicCategories.contains(category.lowercased()) && !strongOfficialProvenance {
            return false
        }

        let channelLower = channel.lowercased()
        if !hasAtvType && !hasTopic && !hasIsrc && !hasProvenanceDesc {
            if isExplicitNonMusicTitle(title) { return false }
            if nonMusicChannelHints.contains(where: { channelLower.contains($0) }) { return false }
        }

        let durSec = parseDurationSeconds(item.duration)
        if durSec > 1500 && !strongOfficialProvenance &&
            !title.localizedCaseInsensitiveContains("jukebox") &&
            !title.localizedCaseInsensitiveContains("mix") &&
            !title.localizedCaseInsensitiveContains("mashup") {
            return false
        }
        if durSec > 0 && durSec <= 25 && !strongOfficialProvenance {
            return false
        }

        var score = 0
        if hasAtvType { score += 65 }
        if hasOmvType { score += 50 }
        if mvType == "MUSIC_VIDEO_TYPE_UGC" { score += 15 }

        if hasTopic { score += 60 }
        if hasLabel { score += 50 }
        if hasIsrc { score += 50 }
        if hasProvenanceDesc { score += 45 }
        if hasStructuredAlbum { score += 35 }
        if !item.featuredArtists.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { score += 20 }
        if !item.spotifyTrackId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { score += 45 }

        if item.views.caseInsensitiveCompare("Song") == .orderedSame ||
           item.views.caseInsensitiveCompare("Video") == .orderedSame {
            score += 30
        }

        if musicCategories.contains(category.lowercased()) {
            score += 20
        }

        if channel.localizedCaseInsensitiveContains("vevo") {
            score += 45
        } else if !artist.isEmpty &&
                  !genericChannelNames.contains(channel.lowercased()) &&
                  artist.caseInsensitiveCompare(channel) != .orderedSame &&
                  (channel.localizedCaseInsensitiveContains(artist) || artist.localizedCaseInsensitiveContains(channel)) {
            score += 25
        }

        if item.isMusicTrack && category.caseInsensitiveCompare("YouTube") != .orderedSame {
            score += 15
        }

        if matches(musicFramingRegex, in: title) {
            score += 30
        } else if matches(dashTitleRegex, in: title) && (item.isMusicTrack || (durSec >= 60 && durSec <= 600)) {
            score += 20
        }

        if matches(softExclusionRegex, in: "\(title) \(desc)") {
            score -= 50
        }

        return score >= 40
    }

    func filterMusicOnly(_ items: [VideoItem]) -> [VideoItem] {
        guard !items.isEmpty else { return [] }
        return items.filter { isMusicContent($0) }
    }

    func isMusicPlaylist(_ playlist: UserPlaylist) -> Bool {
        let id = playlist.id.lowercased()
        let title = playlist.title.trimmingCharacters(in: .whitespacesAndNewlines)

        if id == "watch_later" || id == "downloads" || id == "liked_videos" { return false }
        if title.caseInsensitiveCompare("Watch later") == .orderedSame ||
           title.caseInsensitiveCompare("Downloads") == .orderedSame ||
           title.caseInsensitiveCompare("Liked Videos") == .orderedSame ||
           title.caseInsensitiveCompare("Liked Songs") == .orderedSame {
            return false
        }

        if isExplicitNonMusicTitle(title) { return false }

        if id.hasPrefix("playlist_") ||
           id.hasPrefix("spotify_") ||
           id == "favorites" ||
           playlist.iconType == "spotify" ||
           playlist.iconType == "music_playlist" {
            if !playlist.videos.isEmpty && id == "favorites" {
                return !filterMusicOnly(playlist.videos).isEmpty
            }
            return true
        }

        if !playlist.videos.isEmpty {
            let musicCount = filterMusicOnly(playlist.videos).count
            return musicCount > 0 && (musicCount * 2) >= playlist.videos.count
        }

        let lowerTitle = title.lowercased()
        return musicPlaylistTitleHints.contains { lowerTitle.contains($0) }
    }

    func toMusicLikedPlaylist(_ likedPlaylist: UserPlaylist) -> UserPlaylist {
        var copy = likedPlaylist
        copy.title = "Liked Songs"
        copy.videos = filterMusicOnly(likedPlaylist.videos)
        copy.totalVideosCount = nil
        return copy
    }
}
