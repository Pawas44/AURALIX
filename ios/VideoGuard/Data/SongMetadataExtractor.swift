import Foundation

struct ExtractedSongMetadata {
    let songTitle: String
    let primaryArtist: String
    let featuredArtists: [String]
    let albumOrMovie: String
    let version: String
    let isArtistConfident: Bool
}

struct SongMetadataExtractor {

    private static let recordLabelsAndChannels: Set<String> = [
        "t-series", "tseries", "t series", "t-series regional", "t-series bhakti",
        "zee music company", "zee music", "zee cine", "sony music india", "sony music",
        "tips official", "tips music", "tips", "speed records", "white hill music",
        "saregama", "saregama music", "yrf", "yash raj films", "eros now", "eros music",
        "desi melodies", "desi music factory", "geet mp3", "nav haryanvi", "gringo entertainments",
        "single track studios", "jass records", "saga hits", "times music", "bhojpuri wave",
        "goldmines telefilms", "goldmines", "venus", "ultra bollywood", "ultra music", "pen music",
        "dharma productions", "universal music india", "universal music", "warner music india",
        "warner music", "vevo", "topic", "official channel", "records", "music company",
        "aditya music", "lahari music", "think music india", "think music", "anand audio",
        "muzik247", "svf music", "svf", "red chillies entertainment", "shemaroo",
        "wave music", "t-series apna punjab", "speed punjabi", "dm - desi melodies",
        "lofi vibes", "chill beats", "vibe music", "romantic playlist", "best bollywood songs",
        "bollywood classics", "melody records", "audio junction", "bass boosted", "trap nation",
        "music hub", "top hits", "soundtrack records", "all bollywood", "lofi songs",
        "lofi music", "midnight vibes", "soulful melodies", "bollywood songs", "hindi songs"
    ]

    static func isLabelOrChannel(_ name: String) -> Bool {
        let lower = name.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        if lower.isEmpty || lower.count <= 1 { return true }
        return recordLabelsAndChannels.contains { lower.contains($0) || $0.contains(lower) }
    }

    static func cleanArtistString(_ raw: String) -> String {
        var s = raw
            .replacingOccurrences(of: "(?i)\\s*-\\s*topic$", with: "", options: .regularExpression)
            .replacingOccurrences(of: "(?i)\\s*vevo$", with: "", options: .regularExpression)
            .replacingOccurrences(of: "(?i)\\s*official$", with: "", options: .regularExpression)
            .replacingOccurrences(of: "(?i)\\[.*?\\]|\\(.*?\\)", with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)

        if s.hasPrefix("\"") && s.hasSuffix("\"") && s.count > 1 {
            s = String(s.dropFirst().dropLast())
        }
        if s.hasPrefix("'") && s.hasSuffix("'") && s.count > 1 {
            s = String(s.dropFirst().dropLast())
        }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static func splitArtists(_ raw: String) -> [String] {
        let cleaned = cleanArtistString(raw)
        let pattern = "(?i)[,&/|•]|\\band\\b|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bwith\\b|\\bx\\b"
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return [cleaned] }
        let range = NSRange(cleaned.startIndex..., in: cleaned)
        let parts = regex.stringByReplacingMatches(in: cleaned, options: [], range: range, withTemplate: ":::").components(separatedBy: ":::")

        return parts
            .map { cleanArtistString($0) }
            .filter { !$0.isEmpty && !isLabelOrChannel($0) && $0.count >= 2 && $0.count <= 50 }
    }

    private static let versionPatterns: [(pattern: String, label: String)] = [
        ("(?i)\\b(slowed\\s*[+&]\\s*reverb)\\b", "Slowed + Reverb"),
        ("(?i)\\b(slowed\\s+down|slowed)\\b", "Slowed"),
        ("(?i)\\b(sped\\s*up|speed\\s*up|nightcore)\\b", "Sped Up"),
        ("(?i)\\b(lo-?fi\\s*(?:mix|remake|edit|version)?)\\b", "Lofi"),
        ("(?i)\\b(acoustic\\s*(?:version|mix)?|unplugged|stripped)\\b", "Acoustic"),
        ("(?i)\\b(remix|club\\s*mix|dj\\s*remix|dance\\s*mix)\\b", "Remix"),
        ("(?i)\\b(live\\s*(?:in\\s*concert|version|performance)?)\\b", "Live"),
        ("(?i)\\b(instrumental|karaoke)\\b", "Instrumental"),
        ("(?i)\\b(cover\\s*(?:song|version)?)\\b", "Cover")
    ]

    private static func isLikelyArtist(_ part: String) -> Bool {
        let p = part.trimmingCharacters(in: .whitespacesAndNewlines)
        if p.count < 2 || p.count > 45 { return false }
        if isLabelOrChannel(p) { return false }
        let words = p.split(separator: " ")
        let hasVideoWord = p.range(of: "(?i)\\b(full|official|video|audio|movie|lyrics)\\b", options: .regularExpression) != nil
        return words.count >= 1 && words.count <= 4 && !hasVideoWord
    }

    static func extract(
        title: String,
        rawArtist: String = "",
        description: String = "",
        album: String = "",
        channelName: String = ""
    ) -> ExtractedSongMetadata {
        let emojiCleanTitle = SongTitleNormalizer.removeEmojis(title)

        // 1. Detect Version
        var detectedVersion = ""
        for entry in versionPatterns {
            if emojiCleanTitle.range(of: entry.pattern, options: .regularExpression) != nil {
                detectedVersion = entry.label
                break
            }
        }

        // 2. Description artists (e.g. "Provided to YouTube by ... Track · Artist")
        var descriptionArtists: [String] = []
        if !description.isEmpty {
            if let regex = try? NSRegularExpression(pattern: "(?i)Provided to YouTube by [^\\n\\r]+\\n\\n([^\\n\\r·]+)·\\s*([^\\n\\r·]+)"),
               let match = regex.firstMatch(in: description, range: NSRange(description.startIndex..., in: description)),
               match.numberOfRanges > 2,
               let r2 = Range(match.range(at: 2), in: description) {
                let art = cleanArtistString(String(description[r2]))
                if !art.isEmpty && !isLabelOrChannel(art) {
                    descriptionArtists.append(contentsOf: splitArtists(art))
                }
            }
            let creditPatterns = [
                "(?i)(?:Singer|Singers|Vocals|Artist|Artists|Vocalist)\\s*[:\\-–|]\\s*([^\\n\\r;|\"]+)",
                "(?i)(?:Music|Music Director|Composer|Music by)\\s*[:\\-–|]\\s*([^\\n\\r;|\"]+)"
            ]
            for pat in creditPatterns {
                if let regex = try? NSRegularExpression(pattern: pat) {
                    let matches = regex.matches(in: description, range: NSRange(description.startIndex..., in: description))
                    for m in matches.prefix(3) where m.numberOfRanges > 1 {
                        if let r = Range(m.range(at: 1), in: description) {
                            descriptionArtists.append(contentsOf: splitArtists(String(description[r])))
                        }
                    }
                }
            }
        }

        // 3. Valid provided artist
        var validProvidedArtists: [String] = []
        if !rawArtist.isEmpty && !isLabelOrChannel(rawArtist) {
            let cleanProv = cleanArtistString(rawArtist)
            if !cleanProv.isEmpty {
                validProvidedArtists.append(contentsOf: splitArtists(cleanProv))
            }
        }

        // 4. Deconstruct title segments on "|" and " - "
        let segments = emojiCleanTitle.components(separatedBy: "|")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        var candidateTitle = emojiCleanTitle
        var titleArtists: [String] = []

        if segments.count > 1 {
            let firstSeg = segments[0]
            if firstSeg.contains(" - ") {
                let parts = firstSeg.components(separatedBy: " - ")
                let p0 = parts[0].trimmingCharacters(in: .whitespacesAndNewlines)
                let p1 = parts[1].trimmingCharacters(in: .whitespacesAndNewlines)
                if isLikelyArtist(p0) {
                    titleArtists.append(contentsOf: splitArtists(p0))
                    candidateTitle = p1
                } else if isLikelyArtist(p1) {
                    titleArtists.append(contentsOf: splitArtists(p1))
                    candidateTitle = p0
                } else {
                    candidateTitle = p0
                }
            } else {
                candidateTitle = firstSeg
            }
            for seg in segments.dropFirst() where !isLabelOrChannel(seg) {
                titleArtists.append(contentsOf: splitArtists(seg))
            }
        } else {
            let single = segments.first ?? emojiCleanTitle
            if single.contains(" - ") {
                let parts = single.components(separatedBy: " - ")
                let p0 = parts[0].trimmingCharacters(in: .whitespacesAndNewlines)
                let p1 = parts[1].trimmingCharacters(in: .whitespacesAndNewlines)
                if isLikelyArtist(p0) {
                    titleArtists.append(contentsOf: splitArtists(p0))
                    candidateTitle = p1
                } else if isLikelyArtist(p1) {
                    titleArtists.append(contentsOf: splitArtists(p1))
                    candidateTitle = p0
                } else {
                    candidateTitle = p0
                }
            } else {
                candidateTitle = single
            }
        }

        // Extract feat./ft. artists in brackets
        if let featRegex = try? NSRegularExpression(pattern: "(?i)[(\\[](?:feat\\.?|ft\\.?|with)\\s+([^)\\]]+)[)\\]]") {
            let matches = featRegex.matches(in: candidateTitle, range: NSRange(candidateTitle.startIndex..., in: candidateTitle))
            for m in matches where m.numberOfRanges > 1 {
                if let r = Range(m.range(at: 1), in: candidateTitle) {
                    titleArtists.append(contentsOf: splitArtists(String(candidateTitle[r])))
                }
            }
        }

        var cleanTitle = SongTitleNormalizer.removeVideoFluff(candidateTitle)
            .replacingOccurrences(of: "(?i)\\[.*?\\]|\\(.*?\\)", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "(?i)\\b(ft\\.?|feat\\.?|featuring)\\s+[^|\\-]+", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: CharacterSet(charactersIn: "\"' \t\n"))
        if cleanTitle.isEmpty {
            cleanTitle = SongTitleNormalizer.cleanPunctuation(title)
        }

        var channelArtists: [String] = []
        if !channelName.isEmpty && !isLabelOrChannel(channelName) {
            channelArtists = splitArtists(channelName)
        }

        var seenLower = Set<String>()
        var allArtists: [String] = []
        for raw in (descriptionArtists + validProvidedArtists + titleArtists + channelArtists) {
            let c = cleanArtistString(raw)
            let key = c.lowercased()
            if !c.isEmpty && !isLabelOrChannel(c) && c.count >= 2 && c.count <= 50 && !seenLower.contains(key) {
                seenLower.insert(key)
                allArtists.append(c)
            }
        }

        let primaryArtist = allArtists.first ?? ""
        let featured = allArtists.count > 1 ? Array(allArtists.dropFirst()) : []

        return ExtractedSongMetadata(
            songTitle: cleanTitle,
            primaryArtist: primaryArtist,
            featuredArtists: featured,
            albumOrMovie: album,
            version: detectedVersion,
            isArtistConfident: !primaryArtist.isEmpty && !isLabelOrChannel(primaryArtist)
        )
    }
}
