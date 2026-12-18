package dev.puremusic.android.domain

import dev.puremusic.android.data.TrackEntity

/** Only local app-accessible audio can be decoded for on-device analysis. */
fun isAutoAnalyzable(track: TrackEntity): Boolean =
    track.uri.startsWith("content://") || track.uri.startsWith("file://")

/**
 * Picks the next local track that has no stored analysis yet, preserving library order.
 * Already analysed tracks and remote streaming URLs are skipped.
 */
fun nextUnanalyzedTrack(tracks: List<TrackEntity>, analyzedUris: Set<String>): TrackEntity? =
    tracks.firstOrNull { track -> isAutoAnalyzable(track) && track.uri !in analyzedUris }
