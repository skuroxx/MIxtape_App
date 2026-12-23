package com.example.data.playlist

/**
 * Decides when two playlists are the same one, so importing or restoring it again updates the existing playlist
 * instead of adding a copy, and two different playlists that merely share a title are never merged.
 */
internal object PlaylistIdentity {
    /**
     * Is the playlist being imported the one already saved?
     *  - Same service and the same id on both sides: yes, whatever the titles say (the owner may have renamed it).
     *  - Same service, ids known on both sides but different: no, even with identical titles.
     *  - Otherwise (a copy saved before ids were kept, or a source with no id): same service and same title.
     */
    fun isSameImport(
        existingSource: String,
        existingSourceId: String,
        existingTitle: String,
        newSource: String,
        newSourceId: String,
        newTitle: String
    ): Boolean {
        if (!existingSource.equals(newSource, ignoreCase = true)) return false
        if (existingSourceId.isNotBlank() && newSourceId.isNotBlank()) return existingSourceId == newSourceId
        return existingTitle.trim().equals(newTitle.trim(), ignoreCase = true)
    }

    /** Is [candidate] already in the library: the same id, or the same title holding exactly the same songs? */
    fun isAlreadyPresent(
        existingId: String,
        existingTitle: String,
        existingVideoIds: Set<String>,
        candidateId: String,
        candidateTitle: String,
        candidateVideoIds: Set<String>
    ): Boolean =
        existingId == candidateId ||
            (existingTitle.trim().equals(candidateTitle.trim(), ignoreCase = true) && existingVideoIds == candidateVideoIds)
}
