import Foundation

struct StructuredTrackMetadata {
    let trackTitle: String
    let primaryArtist: String
    let featuredArtists: [String]
    let fullArtistDisplay: String
    let albumTitle: String
    let releaseType: String
    let collectionId: String
    let trackNumber: Int
    let trackCount: Int
    let durationMs: Int
    let artworkUrl: String
    let releaseYear: String
    let genre: String
}

final class MusicMetadataEngine {
    static let shared = MusicMetadataEngine()

    private var trackCache: [String: StructuredTrackMetadata] = [:]
    private var releaseCache: [String: AlbumItem] = [:]
    private var discographyCache: [String: [AlbumItem]] = [:]
    private let lock = NSLock()

    private init() {}

    private static let featPattern = #"(?i)[\(\[](?:feat\.?|ft\.?|featuring|with)\s+([^)\]]+)[\)\]]"#
    private static let inlineFeatPattern = #"(?i)\s+(?:feat\.?|ft\.?|featuring)\s+(.+)$"#
    private static let epSuffixPattern = #"(?i)\s*[-–—]\s*EP$|\s*\(EP\)$|\s*\[EP\]$"#
    private static let singleSuffixPattern = #"(?i)\s*[-–—]\s*Single$|\s*\(Single\)$|\s*\[Single\]$"#

    func parsePrimaryAndFeaturedArtists(
        rawArtist: String,
        rawTitle: String = "",
        channelName: String = ""
    ) -> (primary: String, featured: [String]) {
        var tokens: [String] = []

        func addToken(_ raw: String) {
            let cleaned = SongMetadataExtractor.cleanArtistString(raw)
                .replacingOccurrences(of: #"(?i)\b(official|music|records|topic|vevo)\b"#, with: "", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if cleaned.count >= 2 &&
                !SongMetadataExtractor.isLabelOrChannel(cleaned) &&
                !tokens.contains(where: { $0.caseInsensitiveCompare(cleaned) == .orderedSame }) {
                tokens.append(cleaned)
            }
        }

        let delimRegex = try? NSRegularExpression(pattern: #"(?i)\s*(?:,|•|\band\b|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|\s&\s|\sx\s)\s*"#)
        func splitArtistsList(_ str: String) -> [String] {
            guard let regex = delimRegex else { return [str] }
            let range = NSRange(str.startIndex..., in: str)
            return regex.stringByReplacingMatches(in: str, options: [], range: range, withTemplate: "|||")
                .components(separatedBy: "|||")
        }

        if !rawArtist.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
            !SongMetadataExtractor.isLabelOrChannel(rawArtist) {
            for p in splitArtistsList(rawArtist) { addToken(p) }
        }

        if let fRegex = try? NSRegularExpression(pattern: Self.featPattern) {
            let ns = rawTitle as NSString
            let matches = fRegex.matches(in: rawTitle, range: NSRange(location: 0, length: ns.length))
            for m in matches where m.numberOfRanges > 1 {
                let inner = ns.substring(with: m.range(at: 1))
                for p in splitArtistsList(inner) { addToken(p) }
            }
        }

        if let inRegex = try? NSRegularExpression(pattern: Self.inlineFeatPattern) {
            let ns = rawTitle as NSString
            if let m = inRegex.firstMatch(in: rawTitle, range: NSRange(location: 0, length: ns.length)), m.numberOfRanges > 1 {
                let inner = ns.substring(with: m.range(at: 1))
                for p in splitArtistsList(inner) { addToken(p) }
            }
        }

        if tokens.isEmpty && rawTitle.contains(" - ") {
            let extracted = SongMetadataExtractor.extract(title: rawTitle, rawArtist: rawArtist, channelName: channelName)
            if !extracted.primaryArtist.isEmpty { addToken(extracted.primaryArtist) }
            for fa in extracted.featuredArtists { addToken(fa) }
        }

        if tokens.isEmpty && !channelName.isEmpty && !SongMetadataExtractor.isLabelOrChannel(channelName) {
            for p in splitArtistsList(channelName) { addToken(p) }
        }

        let primary = tokens.first ?? (SongMetadataExtractor.cleanArtistString(rawArtist).isEmpty ? "Artist" : SongMetadataExtractor.cleanArtistString(rawArtist))
        let featured = Array(tokens.dropFirst())
        return (primary, featured)
    }

    func formatArtistDisplay(primary: String, featured: [String]) -> String {
        let p = primary.trimmingCharacters(in: .whitespacesAndNewlines)
        if featured.isEmpty { return p }
        return p.isEmpty ? featured.joined(separator: ", ") : "\(p) (feat. \(featured.joined(separator: ", ")))"
    }

    func normalizeReleaseTitle(_ rawCollectionName: String) -> (title: String, suffixType: String?) {
        let raw = rawCollectionName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !raw.isEmpty else { return ("", nil) }
        if raw.range(of: Self.epSuffixPattern, options: .regularExpression) != nil {
            return (raw.replacingOccurrences(of: Self.epSuffixPattern, with: "", options: .regularExpression).trimmingCharacters(in: .whitespacesAndNewlines), "EP")
        }
        if raw.range(of: Self.singleSuffixPattern, options: .regularExpression) != nil {
            return (raw.replacingOccurrences(of: Self.singleSuffixPattern, with: "", options: .regularExpression).trimmingCharacters(in: .whitespacesAndNewlines), "Single")
        }
        return (raw, nil)
    }

    func classifyReleaseType(
        collectionName: String,
        artistName: String = "",
        trackCount: Int = 0,
        hintedType: String = ""
    ) -> String {
        let (_, suffixType) = normalizeReleaseTitle(collectionName)
        if let st = suffixType { return st }

        let lowerCol = collectionName.lowercased()
        let lowerArt = artistName.lowercased()

        if lowerCol.contains("soundtrack") || lowerCol.contains("motion picture") || lowerCol.contains(" ost") {
            return "Soundtrack"
        }
        if lowerCol.contains("mixtape") || hintedType.caseInsensitiveCompare("Mixtape") == .orderedSame {
            return "Mixtape"
        }
        if lowerArt.contains("various artists") || lowerCol.contains("greatest hits") || lowerCol.contains("anthology") || lowerCol.contains("best of") || lowerCol.contains("compilation") {
            return "Compilation"
        }
        if hintedType.caseInsensitiveCompare("EP") == .orderedSame || ((2...6).contains(trackCount) && hintedType.caseInsensitiveCompare("Album") != .orderedSame) {
            return "EP"
        }
        if trackCount == 1 { return "Single" }
        return hintedType.isEmpty ? "Album" : hintedType
    }

    func normalizeMatchKey(_ text: String) -> String {
        let noFeat = SongTitleNormalizer.removeEmojis(text)
            .replacingOccurrences(of: Self.featPattern, with: " ", options: .regularExpression)
            .replacingOccurrences(of: Self.inlineFeatPattern, with: " ", options: .regularExpression)
            .replacingOccurrences(of: Self.epSuffixPattern, with: "", options: .regularExpression)
            .replacingOccurrences(of: Self.singleSuffixPattern, with: "", options: .regularExpression)
        let cleaned = SongTitleNormalizer.cleanPunctuation(noFeat).lowercased()
        return cleaned.replacingOccurrences(of: #"[^a-z0-9\u0900-\u097f]"#, with: "", options: .regularExpression)
    }

    private func bigramSimilarity(_ a: String, _ b: String) -> Double {
        if a.isEmpty || b.isEmpty { return 0 }
        if a == b { return 1.0 }
        let charsA = Array(a), charsB = Array(b)
        if charsA.count < 2 || charsB.count < 2 { return 0 }
        var bigramsB: [String] = (0..<(charsB.count - 1)).map { String([charsB[$0], charsB[$0 + 1]]) }
        var matches = 0
        for i in 0..<(charsA.count - 1) {
            let bg = String([charsA[i], charsA[i + 1]])
            if let idx = bigramsB.firstIndex(of: bg) {
                matches += 1
                bigramsB.remove(at: idx)
            }
        }
        return Double(2 * matches) / Double((charsA.count - 1) + (charsB.count - 1))
    }

    private func parseDurationSec(_ duration: String) -> Int {
        let parts = duration.split(separator: ":").compactMap { Int($0.trimmingCharacters(in: .whitespaces)) }
        if parts.count == 2 { return parts[0] * 60 + parts[1] }
        if parts.count == 3 { return parts[0] * 3600 + parts[1] * 60 + parts[2] }
        return 0
    }

    private func httpGetJSON(_ urlString: String) async -> [String: Any]? {
        guard let url = URL(string: urlString) else { return nil }
        var req = URLRequest(url: url, timeoutInterval: 5.5)
        req.setValue("Mozilla/5.0 (compatible; AuralixMusic/1.0)", forHTTPHeaderField: "User-Agent")
        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode) else { return nil }
            return try JSONSerialization.jsonObject(with: data) as? [String: Any]
        } catch {
            return nil
        }
    }

    func resolveStructuredMetadata(for track: VideoItem) async -> StructuredTrackMetadata? {
        let extracted = SongMetadataExtractor.extract(
            title: track.originalTitle.isEmpty ? track.title : track.originalTitle,
            rawArtist: track.originalArtist.isEmpty ? track.artist : track.originalArtist,
            description: track.description,
            album: track.album,
            channelName: track.channelName
        )
        let cleanTitle = extracted.songTitle.isEmpty
            ? track.title.replacingOccurrences(of: Self.featPattern, with: "", options: .regularExpression)
                .replacingOccurrences(of: Self.inlineFeatPattern, with: "", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            : extracted.songTitle

        let parsed = parsePrimaryAndFeaturedArtists(
            rawArtist: extracted.primaryArtist.isEmpty ? track.artist : extracted.primaryArtist,
            rawTitle: track.title,
            channelName: track.channelName
        )
        let artistQuery = (SongMetadataExtractor.isLabelOrChannel(parsed.primary) || parsed.primary == "Artist" || parsed.primary == "YouTube Music")
            ? "" : parsed.primary
        let cacheKey = "\(normalizeMatchKey(cleanTitle)):::\(normalizeMatchKey(artistQuery))"

        lock.lock()
        if let hit = trackCache[cacheKey] {
            lock.unlock()
            return hit
        }
        lock.unlock()

        let targetTitleKey = normalizeMatchKey(cleanTitle)
        guard !targetTitleKey.isEmpty else { return nil }
        let targetDurationSec = parseDurationSec(track.duration)
        let expectedArtists = ([artistQuery] + parsed.featured + extracted.featuredArtists)
            .map { normalizeMatchKey($0) }
            .filter { $0.count >= 2 }

        var queries: [String] = []
        let primaryQ = [cleanTitle, artistQuery].filter { !$0.isEmpty }.joined(separator: " ")
        if !primaryQ.isEmpty { queries.append(primaryQ) }
        if cleanTitle != primaryQ && !cleanTitle.isEmpty { queries.append(cleanTitle) }

        var candidates: [(Double, StructuredTrackMetadata)] = []
        for q in queries {
            guard let enc = q.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
                  let json = await httpGetJSON("https://itunes.apple.com/search?term=\(enc)&media=music&entity=song&limit=10"),
                  let results = json["results"] as? [[String: Any]] else { continue }

            for obj in results {
                let tName = (obj["trackName"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                let aName = (obj["artistName"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                let rawCol = (obj["collectionName"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                let colId = obj["collectionId"] as? Int ?? 0
                guard !tName.isEmpty, colId != 0 else { continue }

                let candTitleKey = normalizeMatchKey(tName)
                let titleSim = bigramSimilarity(targetTitleKey, candTitleKey)
                let titleHit = candTitleKey == targetTitleKey ||
                    (targetTitleKey.count >= 4 && (candTitleKey.contains(targetTitleKey) || targetTitleKey.contains(candTitleKey))) ||
                    titleSim >= 0.65
                guard titleHit else { continue }

                var score = candTitleKey == targetTitleKey ? 100.0 : titleSim * 85.0
                let candArtistKey = normalizeMatchKey(aName)
                if !expectedArtists.isEmpty {
                    let primaryExp = normalizeMatchKey(artistQuery)
                    let overlap = expectedArtists.filter { candArtistKey.contains($0) || $0.contains(candArtistKey) }.count
                    let primaryMatched = primaryExp.isEmpty || candArtistKey.contains(primaryExp) || primaryExp.contains(candArtistKey)
                    if overlap > 0 && primaryMatched {
                        score += 45.0 * Double(overlap)
                    } else if overlap > 0 {
                        score += 18.0
                    } else if !artistQuery.isEmpty && primaryExp.count >= 3 {
                        continue
                    }
                }

                let trackMs = obj["trackTimeMillis"] as? Int ?? 0
                if targetDurationSec > 10 && trackMs > 0 {
                    let diff = abs((trackMs / 1000) - targetDurationSec)
                    if diff > 40 && artistQuery.isEmpty { continue }
                    if diff <= 4 { score += 28.0 }
                    else if diff <= 15 { score += 16.0 }
                    else if diff > 35 { score -= 35.0 }
                }

                let trackCount = obj["trackCount"] as? Int ?? 0
                let trackNum = obj["trackNumber"] as? Int ?? 1
                let (cleanAlbumTitle, _) = normalizeReleaseTitle(rawCol)
                let releaseType = classifyReleaseType(collectionName: rawCol, artistName: aName, trackCount: trackCount)

                switch releaseType {
                case "EP": score += trackCount > 1 ? 34.0 : 18.0
                case "Album", "Soundtrack": score += trackCount > 1 ? 32.0 : 15.0
                case "Compilation": score += 10.0
                case "Single": score -= 8.0
                default: break
                }

                if !track.album.isEmpty && track.album.caseInsensitiveCompare("Single") != .orderedSame {
                    if bigramSimilarity(normalizeMatchKey(track.album), normalizeMatchKey(cleanAlbumTitle)) >= 0.7 {
                        score += 20.0
                    }
                }

                let artParsed = parsePrimaryAndFeaturedArtists(rawArtist: aName, rawTitle: tName)
                let artHd = ArtworkUrlHelper.getHighResArtworkUrl(obj["artworkUrl100"] as? String)
                let year = String((obj["releaseDate"] as? String ?? "2024").prefix(4))

                let meta = StructuredTrackMetadata(
                    trackTitle: tName,
                    primaryArtist: artParsed.primary,
                    featuredArtists: artParsed.featured,
                    fullArtistDisplay: formatArtistDisplay(primary: artParsed.primary, featured: artParsed.featured),
                    albumTitle: cleanAlbumTitle.isEmpty ? tName : cleanAlbumTitle,
                    releaseType: releaseType,
                    collectionId: "itunes_\(colId)",
                    trackNumber: trackNum,
                    trackCount: trackCount,
                    durationMs: trackMs,
                    artworkUrl: artHd,
                    releaseYear: year.isEmpty ? "2024" : year,
                    genre: obj["primaryGenreName"] as? String ?? "Music"
                )
                candidates.append((score, meta))
            }
            if candidates.contains(where: { $0.0 >= 120.0 }) { break }
        }

        if let best = candidates.max(by: { $0.0 < $1.0 }), best.0 >= 65.0 {
            lock.lock()
            trackCache[cacheKey] = best.1
            lock.unlock()
            return best.1
        }
        return nil
    }

    func enrichTrack(_ track: VideoItem) async -> VideoItem {
        guard let meta = await resolveStructuredMetadata(for: track) else {
            let p = parsePrimaryAndFeaturedArtists(rawArtist: track.artist, rawTitle: track.title, channelName: track.channelName)
            var out = track
            if out.featuredArtists.isEmpty { out.featuredArtists = p.featured.joined(separator: ", ") }
            if out.originalArtist.isEmpty { out.originalArtist = formatArtistDisplay(primary: p.primary, featured: p.featured) }
            if out.releaseType.isEmpty { out.releaseType = classifyReleaseType(collectionName: track.album, artistName: p.primary) }
            return out
        }

        var out = track
        out.artist = meta.primaryArtist
        out.featuredArtists = meta.featuredArtists.joined(separator: ", ")
        out.album = meta.albumTitle
        out.albumId = meta.collectionId
        out.releaseType = meta.releaseType
        out.releaseYear = meta.releaseYear
        if out.originalTitle.isEmpty { out.originalTitle = meta.trackTitle }
        out.originalArtist = meta.fullArtistDisplay
        if out.originalArtworkUrl.isEmpty { out.originalArtworkUrl = meta.artworkUrl }
        if meta.artworkUrl.contains("mzstatic.com") || meta.artworkUrl.contains("scdn.co") || meta.artworkUrl.contains("googleusercontent.com") {
            out.thumbnailUrl = meta.artworkUrl
        }
        return out
    }

    func fetchReleaseByCollectionId(_ collectionId: String, existingTracks: [VideoItem] = []) async -> AlbumItem? {
        let numericString = collectionId.replacingOccurrences(of: "itunes_", with: "")
        guard let numericId = Int(numericString) else { return nil }
        let cacheKey = "itunes_\(numericId)"

        lock.lock()
        if let cached = releaseCache[cacheKey], !cached.tracks.isEmpty && existingTracks.isEmpty {
            lock.unlock()
            return cached
        }
        lock.unlock()

        guard let json = await httpGetJSON("https://itunes.apple.com/lookup?id=\(numericId)&entity=song&limit=60"),
              let results = json["results"] as? [[String: Any]], !results.isEmpty else {
            return nil
        }

        let headerObj = results.first(where: { ($0["wrapperType"] as? String) == "collection" })
        let trackObjs = results.filter { ($0["wrapperType"] as? String) == "track" }
        guard !trackObjs.isEmpty else { return nil }

        let rawColName = (headerObj?["collectionName"] as? String ?? "").isEmpty
            ? (trackObjs[0]["collectionName"] as? String ?? "") : (headerObj?["collectionName"] as? String ?? "")
        let rawColArtist = (headerObj?["artistName"] as? String ?? "").isEmpty
            ? (trackObjs[0]["artistName"] as? String ?? "") : (headerObj?["artistName"] as? String ?? "")
        let (cleanColTitle, _) = normalizeReleaseTitle(rawColName)
        let totalCount = (headerObj?["trackCount"] as? Int) ?? trackObjs.count
        let releaseType = classifyReleaseType(collectionName: rawColName, artistName: rawColArtist, trackCount: totalCount)
        let rawArt = (headerObj?["artworkUrl100"] as? String ?? "").isEmpty
            ? (trackObjs[0]["artworkUrl100"] as? String ?? "") : (headerObj?["artworkUrl100"] as? String ?? "")
        let hdCover = ArtworkUrlHelper.getHighResArtworkUrl(rawArt)
        let year = String((headerObj?["releaseDate"] as? String ?? "2024").prefix(4))
        let hParsed = parsePrimaryAndFeaturedArtists(rawArtist: rawColArtist)
        let headerArtistDisplay = formatArtistDisplay(primary: hParsed.primary, featured: hParsed.featured)

        var ytByKey: [String: VideoItem] = [:]
        for yt in existingTracks where yt.id.count == 11 {
            ytByKey[normalizeMatchKey(yt.title)] = yt
        }

        let sortedObjs = trackObjs.sorted {
            let d0 = $0["discNumber"] as? Int ?? 1
            let d1 = $1["discNumber"] as? Int ?? 1
            if d0 != d1 { return d0 < d1 }
            return ($0["trackNumber"] as? Int ?? 0) < ($1["trackNumber"] as? Int ?? 0)
        }

        let mappedTracks: [VideoItem] = sortedObjs.map { obj in
            let tName = (obj["trackName"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let aName = (obj["artistName"] as? String ?? rawColArtist).trimmingCharacters(in: .whitespacesAndNewlines)
            let iId = obj["trackId"] as? Int ?? 0
            let durMs = obj["trackTimeMillis"] as? Int ?? 0
            let durSec = max(1, durMs / 1000)
            let durText = durMs > 0 ? String(format: "%d:%02d", durSec / 60, durSec % 60) : "3:30"
            let pArts = parsePrimaryAndFeaturedArtists(rawArtist: aName, rawTitle: tName)
            let matchYt = ytByKey[normalizeMatchKey(tName)]
            let tArtRaw = obj["artworkUrl100"] as? String ?? ""
            let resolvedArt = ArtworkUrlHelper.getHighResArtworkUrl(tArtRaw.isEmpty ? hdCover : tArtRaw)

            return VideoItem(
                id: matchYt?.id ?? "itunes_\(numericId)_\(iId)",
                title: tName,
                channelName: pArts.primary,
                channelAvatarUrl: resolvedArt,
                subscriberCount: releaseType,
                thumbnailUrl: resolvedArt,
                views: "Song",
                uploadTime: year,
                duration: durText,
                description: "\(tName) — \(formatArtistDisplay(primary: pArts.primary, featured: pArts.featured)) • \(cleanColTitle)",
                isMusicTrack: true,
                artist: pArts.primary,
                album: cleanColTitle,
                category: "Music",
                originalTitle: tName,
                originalArtist: formatArtistDisplay(primary: pArts.primary, featured: pArts.featured),
                originalArtworkUrl: resolvedArt,
                matchedYouTubeId: matchYt?.id ?? "",
                matchedYouTubeTitle: matchYt?.title ?? "",
                featuredArtists: pArts.featured.joined(separator: ", "),
                releaseType: releaseType,
                albumId: cacheKey,
                releaseYear: year
            )
        }

        let item = AlbumItem(
            id: cacheKey,
            title: cleanColTitle.isEmpty ? rawColName : cleanColTitle,
            artist: headerArtistDisplay,
            coverUrl: hdCover,
            year: year.isEmpty ? "2024" : year,
            trackCount: mappedTracks.count,
            releaseType: releaseType,
            tracks: mappedTracks
        )
        lock.lock()
        releaseCache[cacheKey] = item
        lock.unlock()
        AlbumArtworkResolver.shared.cacheAlbumArtwork(albumId: cacheKey, title: item.title, artist: item.artist, artworkUrl: hdCover)
        return item
    }

    func fetchArtistDiscography(artistName: String) async -> [AlbumItem] {
        let cleanArtist = SongMetadataExtractor.cleanArtistString(artistName)
        guard !cleanArtist.isEmpty, !SongMetadataExtractor.isLabelOrChannel(cleanArtist) else { return [] }
        let cacheKey = normalizeMatchKey(cleanArtist)

        lock.lock()
        if let hit = discographyCache[cacheKey] {
            lock.unlock()
            return hit
        }
        lock.unlock()

        guard let enc = cleanArtist.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let json = await httpGetJSON("https://itunes.apple.com/search?term=\(enc)&media=music&entity=album&limit=25"),
              let results = json["results"] as? [[String: Any]] else {
            return []
        }

        var out: [AlbumItem] = []
        var seenKeys = Set<String>()
        let targetArtKey = normalizeMatchKey(cleanArtist)

        for obj in results {
            let colId = obj["collectionId"] as? Int ?? 0
            let rawTitle = (obj["collectionName"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let aName = (obj["artistName"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            guard colId != 0, !rawTitle.isEmpty else { continue }

            let candArtKey = normalizeMatchKey(aName)
            if !targetArtKey.isEmpty && !candArtKey.contains(targetArtKey) && !targetArtKey.contains(candArtKey) {
                continue
            }

            let (cleanTitle, _) = normalizeReleaseTitle(rawTitle)
            let trackCount = obj["trackCount"] as? Int ?? 0
            let releaseType = classifyReleaseType(collectionName: rawTitle, artistName: aName, trackCount: trackCount)
            let key = normalizeMatchKey(cleanTitle)
            guard !key.isEmpty, seenKeys.insert(key).inserted else { continue }

            let coverHd = ArtworkUrlHelper.getHighResArtworkUrl(obj["artworkUrl100"] as? String)
            let year = String((obj["releaseDate"] as? String ?? "2024").prefix(4))
            out.append(AlbumItem(
                id: "itunes_\(colId)",
                title: cleanTitle.isEmpty ? rawTitle : cleanTitle,
                artist: aName,
                coverUrl: coverHd,
                year: year.isEmpty ? "2024" : year,
                trackCount: trackCount,
                releaseType: releaseType
            ))
        }

        let order: [String: Int] = ["Album": 0, "EP": 1, "Mixtape": 2, "Soundtrack": 3, "Compilation": 4]
        let sorted = out.sorted {
            let p0 = order[$0.releaseType] ?? 5
            let p1 = order[$1.releaseType] ?? 5
            if p0 != p1 { return p0 < p1 }
            return $0.year > $1.year
        }
        if !sorted.isEmpty {
            lock.lock()
            discographyCache[cacheKey] = sorted
            lock.unlock()
        }
        return sorted
    }
}
