import Foundation

struct VideoItem: Identifiable, Hashable, Codable {
    var id: String
    var title: String
    var channelName: String
    var channelAvatarUrl: String = ""
    var subscriberCount: String = "5.2M subscribers"
    var thumbnailUrl: String
    var views: String
    var uploadTime: String = ""
    var duration: String
    var description: String = ""
    var likes: String = "45K"
    var isMusicTrack: Bool = false
    var artist: String = ""
    var album: String = ""
    var lyrics: String = ""
    var category: String = "All"
    var mood: String = "Energize"
    var channelId: String = ""
    var originalTitle: String = ""
    var originalArtist: String = ""
    var originalArtworkUrl: String = ""
    var spotifyTrackId: String = ""
    var matchedYouTubeId: String = ""
    var matchedYouTubeTitle: String = ""
    var featuredArtists: String = ""
    var releaseType: String = ""
    var musicVideoType: String = ""
    var isrc: String = ""
    var albumId: String = ""
    var releaseYear: String = ""

    init(
        id: String,
        title: String,
        channelName: String,
        channelAvatarUrl: String = "",
        subscriberCount: String = "5.2M subscribers",
        thumbnailUrl: String,
        views: String,
        uploadTime: String = "",
        duration: String,
        description: String = "",
        likes: String = "45K",
        isMusicTrack: Bool = false,
        artist: String = "",
        album: String = "",
        lyrics: String = "",
        category: String = "All",
        mood: String = "Energize",
        channelId: String = "",
        originalTitle: String = "",
        originalArtist: String = "",
        originalArtworkUrl: String = "",
        spotifyTrackId: String = "",
        matchedYouTubeId: String = "",
        matchedYouTubeTitle: String = "",
        featuredArtists: String = "",
        releaseType: String = "",
        musicVideoType: String = "",
        isrc: String = "",
        albumId: String = "",
        releaseYear: String = ""
    ) {
        self.id = id
        self.title = title
        self.channelName = channelName
        self.channelAvatarUrl = channelAvatarUrl
        self.subscriberCount = subscriberCount
        self.thumbnailUrl = thumbnailUrl
        self.views = views
        self.uploadTime = uploadTime
        self.duration = duration
        self.description = description
        self.likes = likes
        self.isMusicTrack = isMusicTrack
        self.artist = artist
        self.album = album
        self.lyrics = lyrics
        self.category = category
        self.mood = mood
        self.channelId = channelId
        self.originalTitle = originalTitle
        self.originalArtist = originalArtist
        self.originalArtworkUrl = originalArtworkUrl
        self.spotifyTrackId = spotifyTrackId
        self.matchedYouTubeId = matchedYouTubeId
        self.matchedYouTubeTitle = matchedYouTubeTitle
        self.featuredArtists = featuredArtists
        self.releaseType = releaseType
        self.musicVideoType = musicVideoType
        self.isrc = isrc
        self.albumId = albumId
        self.releaseYear = releaseYear
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decode(String.self, forKey: .id)
        self.title = try c.decode(String.self, forKey: .title)
        self.channelName = try c.decodeIfPresent(String.self, forKey: .channelName) ?? ""
        self.channelAvatarUrl = try c.decodeIfPresent(String.self, forKey: .channelAvatarUrl) ?? ""
        self.subscriberCount = try c.decodeIfPresent(String.self, forKey: .subscriberCount) ?? "5.2M subscribers"
        self.thumbnailUrl = try c.decodeIfPresent(String.self, forKey: .thumbnailUrl) ?? ""
        self.views = try c.decodeIfPresent(String.self, forKey: .views) ?? ""
        self.uploadTime = try c.decodeIfPresent(String.self, forKey: .uploadTime) ?? ""
        self.duration = try c.decodeIfPresent(String.self, forKey: .duration) ?? ""
        self.description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        self.likes = try c.decodeIfPresent(String.self, forKey: .likes) ?? "45K"
        self.isMusicTrack = try c.decodeIfPresent(Bool.self, forKey: .isMusicTrack) ?? false
        self.artist = try c.decodeIfPresent(String.self, forKey: .artist) ?? ""
        self.album = try c.decodeIfPresent(String.self, forKey: .album) ?? ""
        self.lyrics = try c.decodeIfPresent(String.self, forKey: .lyrics) ?? ""
        self.category = try c.decodeIfPresent(String.self, forKey: .category) ?? "All"
        self.mood = try c.decodeIfPresent(String.self, forKey: .mood) ?? "Energize"
        self.channelId = try c.decodeIfPresent(String.self, forKey: .channelId) ?? ""
        self.originalTitle = try c.decodeIfPresent(String.self, forKey: .originalTitle) ?? ""
        self.originalArtist = try c.decodeIfPresent(String.self, forKey: .originalArtist) ?? ""
        self.originalArtworkUrl = try c.decodeIfPresent(String.self, forKey: .originalArtworkUrl) ?? ""
        self.spotifyTrackId = try c.decodeIfPresent(String.self, forKey: .spotifyTrackId) ?? ""
        self.matchedYouTubeId = try c.decodeIfPresent(String.self, forKey: .matchedYouTubeId) ?? ""
        self.matchedYouTubeTitle = try c.decodeIfPresent(String.self, forKey: .matchedYouTubeTitle) ?? ""
        self.featuredArtists = try c.decodeIfPresent(String.self, forKey: .featuredArtists) ?? ""
        self.releaseType = try c.decodeIfPresent(String.self, forKey: .releaseType) ?? ""
        self.musicVideoType = try c.decodeIfPresent(String.self, forKey: .musicVideoType) ?? ""
        self.isrc = try c.decodeIfPresent(String.self, forKey: .isrc) ?? ""
        self.albumId = try c.decodeIfPresent(String.self, forKey: .albumId) ?? ""
        self.releaseYear = try c.decodeIfPresent(String.self, forKey: .releaseYear) ?? ""
    }
}
