package dev.puremusic.android.domain

import dev.puremusic.android.playback.QueueItem

/**
 * Returns the URI (or mediaId) of queue items that exist in the local library,
 * preserving queue order and removing duplicates — used when saving the queue
 * as a playlist (remote stream URLs are not part of the library).
 */
fun localQueueUris(queue: List<QueueItem>, localUris: Set<String>): List<String> =
    queue.asSequence()
        .map { item -> item.uri.ifBlank { item.mediaId } }
        .filter { it in localUris }
        .distinct()
        .toList()
