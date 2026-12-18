package dev.puremusic.android.domain

import dev.puremusic.android.data.TrackEntity

/** Состояние выделения треков в списках библиотеки (для массовых операций). */
object TrackSelection {
    /** Переключить трек: отметить/снять отметку. */
    fun toggle(selected: Set<String>, uri: String): Set<String> =
        if (uri in selected) selected - uri else selected + uri

    /** «Выбрать все»: если уже выбраны все показанные — снять выделение. */
    fun toggleAll(selected: Set<String>, shownUris: List<String>): Set<String> {
        val allSelected = shownUris.isNotEmpty() && shownUris.all { it in selected }
        return if (allSelected) emptySet() else shownUris.toSet()
    }

    /** Убрать из выделения треки, которых больше нет в списке (после удаления/смены фильтра). */
    fun retainPresent(selected: Set<String>, shownUris: Collection<String>): Set<String> =
        selected intersect shownUris.toSet()

    /** Все ли выделенные треки уже в избранном (для подписи кнопки). */
    fun allLiked(tracks: List<TrackEntity>, selected: Set<String>): Boolean {
        val picked = tracks.filter { it.uri in selected }
        return picked.isNotEmpty() && picked.all { it.liked }
    }
}
