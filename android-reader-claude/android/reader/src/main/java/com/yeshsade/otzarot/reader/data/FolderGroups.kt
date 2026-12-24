// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.data

/**
 * The list seen as folders (owner, 2026-12-22): WhatsApp's folder always first, the others by their newest file.
 * Pure logic; unit-tested.
 */
object FolderGroups {
    /** Where a document is. [parent] tells apart two folders of the same name. */
    data class Place(val key: String, val name: String, val whatsApp: Boolean = false, val parent: String? = null)
    data class Group(val place: Place, val docs: List<Doc>)

    /** [docs] in the order chosen for the list; each folder keeps that order inside. A file with no place is in none. */
    fun of(docs: List<Doc>, place: (Doc) -> Place?): List<Group> = docs.groupBy(place)
        .mapNotNull { (p, d) -> p?.let { Group(it, d) } }
        .sortedWith(compareByDescending<Group> { it.place.whatsApp }.thenByDescending { g -> g.docs.maxOf { it.receivedAt } })

    const val WHATSAPP = "whatsapp"

    /** The place of a file by its path. [whatsApp]: WhatsApp's document folders (what is inside them counts too). */
    fun byPath(path: String, root: String, whatsApp: List<String>): Place {
        val dir = path.substringBeforeLast('/', "")
        if (whatsApp.any { dir == it || dir.startsWith("$it/") }) return Place(WHATSAPP, "WhatsApp", whatsApp = true)
        val parent = dir.removePrefix(root).trim('/').split('/').dropLast(1).lastOrNull()?.takeIf { it.isNotBlank() }
        return Place(dir, dir.substringAfterLast('/'), parent = parent)
    }
}

/** The files read last, shown above the list (owner, 2026-12-22: "נקרא לאחרונה"). */
object RecentlyRead {
    const val COUNT = 3
    fun of(docs: List<Doc>): List<Doc> = docs.filter { it.lastOpened > 0 }.sortedByDescending { it.lastOpened }.take(COUNT)
}
